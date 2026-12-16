package com.a32b.plant

import android.app.Application
import android.content.Context
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor
import com.a32b.plant.core.appcheck.AppCheckTrigger
import com.a32b.plant.di.qualifier.ApplicationScope
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class PlantApplication : Application(){
    companion object{
        lateinit var appContext: Context
    }

    @Inject lateinit var appCheckTokenMonitor: AppCheckTokenMonitor
    @Inject @ApplicationScope lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        installAppCheckProvider()
        appContext = applicationContext
        discardUnsentCrashReportsIfCollectionDisabled()
        checkAppCheckTokenAtStart()
    }

    // Firestore·Functions·Auth 요청에 App Check 토큰을 붙인다 (#608). 강제 대상은 Functions·Firestore
    // 첫 요청 전에 설치해야 하므로 super.onCreate() 바로 다음에 한다. FirebaseApp은 이보다 먼저 FirebaseInitProvider가 초기화한다
    // 제공자는 빌드 타입별로 다르다 (src/release: Play Integrity, src/debug: 디버그 제공자)
    private fun installAppCheckProvider() {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(appCheckProviderFactory())
    }

    // 토큰 발급이 실패하면 Crashlytics 비치명 오류로 남긴다 (#920). 제공자 설치 뒤에 불러야 한다
    private fun checkAppCheckTokenAtStart() {
        applicationScope.launch { appCheckTokenMonitor.check(AppCheckTrigger.APP_START) }
    }

    // 수집이 꺼진 빌드(debug)에서도 SDK는 크래시를 기기에 보관만 해 둔다.
    // 같은 기기에 release를 설치하면 그 보고서가 함께 전송되므로, 켤 때마다 지운다 (#622)
    private fun discardUnsentCrashReportsIfCollectionDisabled() {
        val crashlytics = FirebaseCrashlytics.getInstance()
        if (!crashlytics.isCrashlyticsCollectionEnabled) crashlytics.deleteUnsentReports()
    }
}