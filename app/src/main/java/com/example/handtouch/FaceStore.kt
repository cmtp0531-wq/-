package com.example.handtouch

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/**
 * 기억한 얼굴(최대 4명)을 기기에 저장하고, 새로 본 얼굴이 누구인지 찾는다.
 * 이름과 숫자 묶음만 SharedPreferences(JSON)에 남긴다. 사진은 저장하지 않는다.
 */
class FaceStore(ctx: Context) {

    class Person(val name: String, val geo: FloatArray, val app: FloatArray)

    private val p: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("handtouch", Context.MODE_PRIVATE)

    fun list(): List<Person> {
        val raw = p.getString(KEY, null) ?: return emptyList()
        val out = ArrayList<Person>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val g = floats(o.optJSONArray("g"))
                val a = floats(o.optJSONArray("a"))
                if (g.isNotEmpty()) out.add(Person(o.optString("n"), g, a))
            }
        }.onFailure { Log.w(TAG, "얼굴 명단을 읽지 못했습니다", it) }
        return out.take(Prefs.MAX_FACES)
    }

    fun save(people: List<Person>) {
        val arr = JSONArray()
        people.take(Prefs.MAX_FACES).forEach { person ->
            arr.put(JSONObject().put("n", person.name).put("g", array(person.geo)).put("a", array(person.app)))
        }
        p.edit().putString(KEY, arr.toString()).apply()
    }

    /** 등록. 이미 4명이면 false 를 돌려주고 아무것도 바꾸지 않는다. */
    fun add(name: String, geo: FloatArray, app: FloatArray): Boolean {
        val people = list().toMutableList()
        if (people.size >= Prefs.MAX_FACES) return false
        people.add(Person(name.trim().ifBlank { "이름 없음" }, geo, app))
        save(people)
        return true
    }

    /** 같은 이름이 있으면 그 사람의 특징만 새로 바꾼다. */
    fun upsert(name: String, geo: FloatArray, app: FloatArray): Boolean {
        val people = list().toMutableList()
        val i = people.indexOfFirst { it.name == name.trim() }
        if (i >= 0) { people[i] = Person(name.trim(), geo, app); save(people); return true }
        return add(name, geo, app)
    }

    fun removeAt(index: Int) {
        val people = list().toMutableList()
        if (index in people.indices) { people.removeAt(index); save(people) }
    }

    fun clear() = p.edit().remove(KEY).apply()

    class Match(val name: String, val score: Float, val second: Float)

    /**
     * 가장 비슷한 사람을 찾는다. 점수는 "얼굴 점 거리 + 밝기 차이"라 작을수록 닮았다.
     * 확실하지 않으면(임계값·차이 부족) null.
     */
    fun match(geo: FloatArray, app: FloatArray): Match? {
        val people = list()
        if (people.isEmpty()) return null
        var best = 0
        var bestScore = Float.MAX_VALUE
        var second = Float.MAX_VALUE
        people.forEachIndexed { i, person ->
            val g = FaceId.geoDistance(geo, person.geo)
            val a = FaceId.appearance(app, person.app)
            val score = g + 0.05f * (1f - a)
            if (score < bestScore) { second = bestScore; bestScore = score; best = i }
            else if (score < second) second = score
        }
        if (bestScore > MATCH_SCORE) return null
        if (second < Float.MAX_VALUE && second - bestScore < MARGIN) return null
        return Match(people[best].name, bestScore, second)
    }

    private fun array(f: FloatArray) = JSONArray().apply { for (v in f) put(v.toDouble()) }

    private fun floats(a: JSONArray?): FloatArray {
        if (a == null) return FloatArray(0)
        val out = FloatArray(min(a.length(), 400))
        for (i in out.indices) out[i] = a.optDouble(i, 0.0).toFloat()
        return out
    }

    companion object {
        private const val TAG = "FaceStore"
        const val KEY = "faces"

        /** 이보다 멀면 "모르는 사람"으로 본다. */
        const val MATCH_SCORE = 0.105f

        /** 1등과 2등이 이만큼도 안 벌어지면 헷갈리는 것으로 보고 넘긴다. */
        const val MARGIN = 0.008f
    }
}
