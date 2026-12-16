package com.a32b.plant.core.appcheck

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.google.android.gms.common.api.ApiException
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.crashlytics.CustomKeysAndValues
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/**
 * 공개 API getAppCheckToken은 발급 실패를 실패한 Task로 돌려준다
 * (Firestore 등이 쓰는 내부 경로는 실패해도 placeholder 토큰을 성공으로 돌려줘서 실패를 알 수 없다)
 * forceRefresh=false라 캐시된 토큰이 유효하면 네트워크 요청이 없다
 */
class FirebaseAppCheckTokenSource @Inject constructor() : AppCheckTokenSource {
    override suspend fun fetchFailure(): AppCheckTokenFailure? =
        try {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppCheckTokenFailure(
                exceptionClass = e.javaClass.name,
                message = e.message.orEmpty(),
                apiStatusCode = generateSequence<Throwable>(e) { it.cause }
                    .take(MAX_CAUSE_DEPTH)
                    .filterIsInstance<ApiException>()
                    .firstOrNull()?.statusCode,
            )
        }

    private companion object {
        const val MAX_CAUSE_DEPTH = 5
    }
}

/** Crashlytics에서 한 이슈로 묶여 보이도록 SDK 예외 대신 이 예외로 남긴다. 사유와 조건은 커스텀 키에 있다 */
class AppCheckTokenFailureException(kind: String) : Exception("App Check token fetch failed: $kind")

class CrashlyticsAppCheckFailureReporter @Inject constructor() : AppCheckFailureReporter {
    override fun report(kind: String, keys: Map<String, String>) {
        val customKeys = CustomKeysAndValues.Builder()
            .apply { keys.forEach { (key, value) -> putString(key, value) } }
            .build()
        FirebaseCrashlytics.getInstance().recordException(AppCheckTokenFailureException(kind), customKeys)
    }
}

class AndroidAppCheckDeviceStateReader @Inject constructor(
    @ApplicationContext private val context: Context,
) : AppCheckDeviceStateReader {
    override fun read(): Map<String, String> = buildMap {
        // 100이면 앱이 화면에 있음, 125면 포그라운드 서비스만 도는 중 (ActivityManager.RunningAppProcessInfo.IMPORTANCE_*)
        val processInfo = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(processInfo)
        put("appcheck_importance", processInfo.importance.toString())

        val power = context.getSystemService(PowerManager::class.java)
        put("appcheck_screen_on", power.isInteractive.toString())
        put("appcheck_doze", power.isDeviceIdleMode.toString())
        put("appcheck_power_save", power.isPowerSaveMode.toString())

        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork
        val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
        // 백그라운드에서 시스템이 네트워크를 막으면 none으로 나온다
        put(
            "appcheck_network",
            when {
                capabilities == null -> AppCheckTokenMonitor.NONE
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "validated"
                else -> "not_validated"
            },
        )
        // 개인 DNS 사용 여부만 남긴다 (서버 이름은 남기지 않음)
        if (network != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            put("appcheck_private_dns", (connectivity.getLinkProperties(network)?.isPrivateDnsActive == true).toString())
        }
    }
}

class ElapsedRealtimeAppCheckClock @Inject constructor() : AppCheckClock {
    override fun nowMs(): Long = SystemClock.elapsedRealtime()
}
