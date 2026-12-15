package com.nexus.tablet

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * v0.1: 사용자가 Android 설정에서 명시적으로 켠 경우에만 활성화됩니다.
 * 현재는 화면의 접근성 노드 텍스트를 읽는 기반 코드만 포함합니다.
 * 자동 클릭/입력은 사용자의 명령 확인 및 안전 정책을 추가한 다음 단계에서 구현합니다.
 */
class NexusAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 이벤트가 발생해도 화면 내용이나 개인정보를 외부로 전송하지 않습니다.
        // 다음 단계에서 사용자가 요청한 경우에만 필요한 UI 정보만 추출합니다.
    }

    override fun onInterrupt() = Unit

    fun readVisibleText(): List<String> {
        val root: AccessibilityNodeInfo = rootInActiveWindow ?: return emptyList()
        val result = mutableListOf<String>()
        collectText(root, result)
        return result
    }

    private fun collectText(node: AccessibilityNodeInfo, output: MutableList<String>) {
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { output.add(it) }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                collectText(child, output)
                child.recycle()
            }
        }
    }
}
