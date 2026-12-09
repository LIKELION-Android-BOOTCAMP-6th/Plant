package com.a32b.plant.core.util

/**
 * 서비스 이용약관·개인정보처리방침 웹 페이지 주소
 * - 약관 및 정책 화면(TermsAndPoliciesViewModel)과 첫 로그인 닉네임 설정 다이얼로그의 "보기"(SignInViewModel, #661)에서 연다
 * - 두 페이지의 원본은 docs/legal의 privacy.md·terms.md (배포 절차: docs/LEGAL_HOSTING.md)
 */
object LegalUrls {
    const val PRIVACY_POLICY = "https://plant-82b09.web.app/privacy-policy.html"
    const val TERMS_OF_SERVICE = "https://plant-82b09.web.app/terms.html"
}
