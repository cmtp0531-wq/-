package com.nexus.tablet

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * v0.2.8: "배경화면 바꿔줘" — 키 없이 무료로 바로 되는 이미지 검색으로 배경화면을 바꾼다.
 *
 *  1순위: Wikimedia Commons API (commons.wikimedia.org/w/api.php) — mime이 image/jpeg·image/png인
 *         이미지의 thumburl(없으면 url)을 받아 BitmapFactory.decodeStream으로 디코딩.
 *  폴백 : loremflickr.com/1920/1200/<keyword> — 리다이렉트를 따라가 이미지를 받는다.
 *
 * 받은 비트맵은 WallpaperManager.getInstance(context).setBitmap(bitmap)으로 바로 설정한다.
 * SET_WALLPAPER는 일반 권한이라 사용자 팝업 없이 자동 허용된다.
 */
object WallpaperHelper {

    const val USER_AGENT = "NEXUS-AI/0.2.8"
    private const val CONNECT_TIMEOUT = 10000
    private const val READ_TIMEOUT = 25000
    private const val THUMB_WIDTH = 1920
    private const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
    private const val DEFAULT_KEYWORD = "nature landscape"

    /** 한국어 키워드 → 간단한 영문 매핑. 두 글자 이상은 문장 안에서도 바꾸고, "산"은 통째로일 때만. */
    private val KEYWORD_MAP = linkedMapOf(
        "귀여운" to "cute",
        "고양이" to "cat",
        "강아지" to "dog",
        "우주" to "space",
        "바다" to "ocean",
        "산" to "mountain",
        "야경" to "night city",
        "벚꽃" to "cherry blossom"
    )

    class Result(val ok: Boolean, val reply: String, val source: String = "")

    /** "귀여운 고양이" → "cute cat", "바다" → "ocean", 모르는 말은 그대로 검색어로 쓴다. */
    fun toSearchKeyword(query: String): String {
        val q = query.trim()
        if (q.isEmpty()) return DEFAULT_KEYWORD
        KEYWORD_MAP[q]?.let { return it }
        var out = q
        for ((ko, en) in KEYWORD_MAP) {
            if (ko.length >= 2 && out.contains(ko)) out = out.replace(ko, en)
        }
        return out.replace(Regex("\\s+"), " ").trim().ifBlank { DEFAULT_KEYWORD }
    }

    /** 검색어로 이미지를 찾아 배경화면으로 설정한다. 네트워크 작업은 IO 스레드에서 돈다. */
    suspend fun setFromQuery(context: Context, query: String): Result = withContext(Dispatchers.IO) {
        val keyword = toSearchKeyword(query)
        val app = context.applicationContext

        var source = "Wikimedia Commons"
        var bitmap = tryWikiCommons(keyword)
        if (bitmap == null) {
            source = "LoremFlickr"
            bitmap = tryLoremFlickr(keyword)
        }
        if (bitmap == null) {
            return@withContext Result(
                false,
                "배경화면 이미지를 찾지 못했어. 다른 키워드로 다시 말해 줘. (예: 고양이, 바다, 우주, 벚꽃)",
                keyword
            )
        }

        try {
            val wm = WallpaperManager.getInstance(app)
            val changed = wm.setBitmap(bitmap)
            if (changed) {
                Result(true, "배경화면을 바꿨어.", keyword)
            } else {
                Result(false, "배경화면을 바꾸지 못했어. 기기 설정에서 배경화면 변경이 막혀 있는지 확인해 줘.", keyword)
            }
        } catch (e: Exception) {
            Result(false, "배경화면을 바꾸지 못했어: ${e.message ?: "알 수 없는 오류"}", keyword)
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    // ------------------------------------------------------------------ Wikimedia Commons

    private fun tryWikiCommons(keyword: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
            val url = URL(
                "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
                    "&gsrsearch=$encoded&gsrnamespace=6&gsrlimit=6&prop=imageinfo" +
                    "&iiprop=url%7Cmime&iiurlwidth=$THUMB_WIDTH&format=json"
            )
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            val raw = connection.inputStream.bufferedReader().use { it.readText() }
            val pages = JSONObject(raw)
                .optJSONObject("query")?.optJSONObject("pages") ?: return null

            val candidates = ArrayList<String>()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.optJSONObject(keys.next()) ?: continue
                val infos = page.optJSONArray("imageinfo") ?: continue
                for (i in 0 until infos.length()) {
                    val info = infos.optJSONObject(i) ?: continue
                    val mime = info.optString("mime").lowercase()
                    if (mime != "image/jpeg" && mime != "image/png") continue
                    val src = info.optString("thumburl").ifBlank { info.optString("url") }
                    if (src.startsWith("https://") && !candidates.contains(src)) candidates.add(src)
                }
            }
            for (src in candidates) {
                downloadBitmap(src)?.let { return it }
            }
            null
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------------ LoremFlickr 폴백

    private fun tryLoremFlickr(keyword: String): Bitmap? {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        return downloadBitmap("https://loremflickr.com/$THUMB_WIDTH/1200/$encoded")
    }

    // ------------------------------------------------------------------ 이미지 다운로드

    /** 리다이렉트를 따라가 이미지 바이트를 받아 비트맵으로 디코딩한다. 실패하면 null. */
    private fun downloadBitmap(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "image/*")
            }
            if (connection.responseCode !in 200..299) return null
            val length = connection.contentLengthLong
            if (length > MAX_IMAGE_BYTES) return null
            connection.inputStream.use { stream ->
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
