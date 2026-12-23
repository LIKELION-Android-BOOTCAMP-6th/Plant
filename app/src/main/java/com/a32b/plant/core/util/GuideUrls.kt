package com.a32b.plant.core.util

/**
 * 앱 이용 가이드 웹 페이지 주소 (#845)
 * - 마이페이지 "앱 이용 가이드"에서 연다 (MyPageViewModel)
 * - 페이지는 hosting/public/guide.html, 스크린샷은 hosting/public/guide 폴더 (배포 절차: docs/LEGAL_HOSTING.md)
 * - 약관([LegalUrls])처럼 debug 빌드에서도 운영 Hosting 주소를 연다
 */
object GuideUrls {
    const val APP_GUIDE = "https://plant-82b09.web.app/guide.html"
}
