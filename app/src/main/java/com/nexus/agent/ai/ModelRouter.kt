package com.nexus.agent.ai

import com.nexus.agent.NexusApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeout

/** 모델 하나의 현재 상태 (화면 표시와 자동 전환 판단에 쓴다) */
data class ModelStatus(
    val cooldownUntil: Long = 0L,
    val lastError: String = "",
    val lastErrorType: ErrType? = null,
    val lastMs: Long = 0L,
    val ok: Int = 0,
    val fail: Int = 0,
)

data class RouterReply(val text: String, val item: ChainItem, val ms: Long, val skipped: List<String>)

/**
 * 여러 AI 모델을 묶어서 하나처럼 쓰게 해 주는 라우터.
 *
 * - 자동 전환 모드: 체인 순서대로 시도하고, 한도(429)·오류·지연이 생기면 그 모델을 잠시 쉬게 한 뒤 **바로** 다음 모델로 넘어간다.
 * - 단일 모델 모드: 고른 모델 하나만 쓴다.
 * - 한 모델에 줄 시간을 정해 두어, 느린 모델 하나가 30~60초씩 잡아먹지 않는다.
 */
class ModelRouter(private val app: NexusApp) {

    private val _status = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())
    val status: StateFlow<Map<String, ModelStatus>> = _status

    /** 지금 응답을 기다리는 모델 이름 (화면 표시용) */
    private val _active = MutableStateFlow("")
    val active: StateFlow<String> = _active

    private fun update(key: String, f: (ModelStatus) -> ModelStatus) {
        val m = _status.value.toMutableMap()
        m[key] = f(m[key] ?: ModelStatus())
        _status.value = m
    }

    fun resetCooldowns() {
        _status.value = _status.value.mapValues { it.value.copy(cooldownUntil = 0L) }
    }

    /** 지금 설정에서 실제로 시도할 모델 순서 */
    fun candidates(): List<ChainItem> {
        val s = app.settings
        val chain = s.chain
        val usable = chain.filter { item ->
            val p = app.catalog.provider(item.providerId)
            p != null && app.catalog.hasKey(p)
        }
        if (s.routingMode == "single") {
            val one = usable.firstOrNull { it.key == s.singleModelKey }
                ?: chain.firstOrNull { it.key == s.singleModelKey }
                ?: usable.firstOrNull { it.enabled }
            return listOfNotNull(one)
        }
        // 체인에 정한 순서를 그대로 따른다 (사용자가 정한 우선순위).
        return usable.filter { it.enabled }
    }

    private fun cooldownFor(e: LlmException): Long {
        val retry = e.retryAfterSec?.times(1000)
        return when (e.type) {
            ErrType.RATE_LIMIT -> (retry ?: 20_000L).coerceIn(3_000L, 10 * 60_000L)
            ErrType.DAILY_LIMIT -> (retry ?: 60 * 60_000L).coerceAtLeast(10 * 60_000L)
            ErrType.AUTH -> 10 * 60_000L
            ErrType.NOT_FOUND -> 30 * 60_000L
            ErrType.NO_KEY -> 60_000L
            ErrType.BAD_REQUEST -> 60_000L
            ErrType.SERVER -> (retry ?: 10_000L).coerceIn(3_000L, 5 * 60_000L)
            ErrType.NETWORK -> 5_000L
            ErrType.EMPTY -> 5_000L
            ErrType.BLOCKED -> 3_000L
        }
    }

    /**
     * 요청을 보낸다. [build] 는 모델마다 요청을 만든다 (비전 모델에만 화면 이미지를 붙이기 위해).
     * [onSwitch] 는 다른 모델로 넘어갈 때 이유를 알려 준다.
     *
     * 한 모델에 주는 시간([perModelMs])을 넘기면 그 모델은 실패로 보고 즉시 다음 모델로 넘어간다.
     */
    suspend fun complete(
        requireVision: Boolean = false,
        onSwitch: (String) -> Unit = {},
        perModelMs: Long = 22_000L,
        build: suspend (ChainItem) -> LlmRequest,
    ): RouterReply {
        var cands = candidates()
        if (requireVision) cands = cands.filter { it.vision }
        if (cands.isEmpty()) {
            throw LlmException(
                ErrType.NO_KEY,
                if (requireVision) "이미지를 볼 수 있는 모델이 체인에 없어. AI 모델 화면에서 비전 모델을 켜 줘."
                else "쓸 수 있는 모델이 없어. AI 모델 화면에서 API 키를 넣고 모델을 켜 줘."
            )
        }
        // 단일 모델이면 조금 더 기다려 준다 (다른 후보가 없으니 넘어갈 곳이 없다)
        val budget = if (cands.size == 1) maxOf(perModelMs, 38_000L) else perModelMs
        val skipped = mutableListOf<String>()
        var rounds = 0
        while (true) {
            rounds++
            for (item in cands) {
                val now = System.currentTimeMillis()
                val st = _status.value[item.key]
                if (st != null && st.cooldownUntil > now) {
                    val sec = (st.cooldownUntil - now) / 1000
                    skipped += "${item.modelId}: 쉬는 중 ${sec}초 (${st.lastError.take(50)})"
                    continue
                }
                val p = app.catalog.provider(item.providerId) ?: continue
                val label = app.catalog.labelFor(item)
                _active.value = label
                val t0 = System.currentTimeMillis()
                try {
                    val req = build(item)
                    val text = withTimeout(budget) {
                        app.catalog.clientFor(p).complete(p, app.catalog.keyFor(p.id), item.modelId, req)
                    }
                    val ms = System.currentTimeMillis() - t0
                    update(item.key) { it.copy(lastMs = ms, ok = it.ok + 1, cooldownUntil = 0L, lastError = "", lastErrorType = null) }
                    app.settings.addUsage(item.key)
                    _active.value = ""
                    return RouterReply(text, item, ms, skipped)
                } catch (e: TimeoutCancellationException) {
                    val why = "${item.modelId}: ${budget / 1000}초 넘게 응답이 없어 건너뜀"
                    update(item.key) {
                        it.copy(cooldownUntil = System.currentTimeMillis() + 20_000L, lastError = "응답 지연", lastErrorType = ErrType.NETWORK, fail = it.fail + 1)
                    }
                    skipped += why
                    if (cands.size > 1) onSwitch(why)
                } catch (e: CancellationException) {
                    _active.value = ""
                    throw e
                } catch (e: LlmException) {
                    val cd = cooldownFor(e)
                    update(item.key) {
                        it.copy(cooldownUntil = System.currentTimeMillis() + cd, lastError = e.message.orEmpty(), lastErrorType = e.type, fail = it.fail + 1)
                    }
                    val why = "${item.modelId}: ${e.message.orEmpty().take(100)}"
                    skipped += why
                    if (cands.size > 1) onSwitch(why)
                } catch (e: Exception) {
                    update(item.key) {
                        it.copy(cooldownUntil = System.currentTimeMillis() + 5_000L, lastError = e.message.orEmpty(), lastErrorType = ErrType.SERVER, fail = it.fail + 1)
                    }
                    val why = "${item.modelId}: ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}"
                    skipped += why
                    if (cands.size > 1) onSwitch(why)
                }
            }
            _active.value = ""
            // 모두 실패: 곧 풀리는 모델이 2초 안쪽이면 한 번만 짧게 기다렸다가 재시도한다.
            val now = System.currentTimeMillis()
            val soonest = cands.minOf { _status.value[it.key]?.cooldownUntil ?: 0L }
            val wait = soonest - now
            if (rounds < 3 && wait in 0..2_000) {
                delay(wait.coerceAtLeast(300))
                continue
            }
            val summary = skipped.distinct().takeLast(6).joinToString("\n• ", prefix = "• ")
            throw LlmException(ErrType.RATE_LIMIT, "지금 쓸 수 있는 모델이 모두 실패했어.\n$summary")
        }
    }

    /** 연결 테스트: 짧은 요청을 보내 응답 시간과 결과를 돌려준다. */
    suspend fun test(item: ChainItem): String {
        val p = app.catalog.provider(item.providerId) ?: return "제공업체를 찾을 수 없음"
        val t0 = System.currentTimeMillis()
        return try {
            val text = withTimeout(20_000L) {
                app.catalog.clientFor(p).complete(
                    p, app.catalog.keyFor(p.id), item.modelId,
                    LlmRequest(
                        system = "You are a connection test. Reply with JSON only.",
                        user = "Return exactly this JSON: {\"ok\": true, \"lang\": \"ko\", \"msg\": \"안녕하세요\"}",
                        maxTokens = 256,
                    )
                )
            }
            val ms = System.currentTimeMillis() - t0
            update(item.key) { it.copy(lastMs = ms, ok = it.ok + 1, cooldownUntil = 0L, lastError = "", lastErrorType = null) }
            "성공 · ${ms}ms · ${text.take(80)}"
        } catch (e: TimeoutCancellationException) {
            "실패 · 20초 넘게 응답 없음"
        } catch (e: LlmException) {
            update(item.key) { it.copy(lastError = e.message.orEmpty(), lastErrorType = e.type, fail = it.fail + 1) }
            "실패 · ${e.message}"
        } catch (e: Exception) {
            "실패 · ${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
