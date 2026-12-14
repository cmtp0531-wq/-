package com.example.handtouch

/**
 * 구글 로그인 설정.
 * Google Cloud 콘솔에서 만든 OAuth "웹" 클라이언트 ID 를 아래에 넣으면 실제 구글 로그인(이메일+ID 토큰)이 켜진다.
 * 비어 있으면 이 앱은 구글 계정 선택까지만 시도하고, 안 되면 이름·이메일로 가입하는 길로 안내한다.
 */
object GoogleAuth {
    const val WEB_CLIENT_ID = ""

    val configured: Boolean get() = WEB_CLIENT_ID.isNotBlank()
}
