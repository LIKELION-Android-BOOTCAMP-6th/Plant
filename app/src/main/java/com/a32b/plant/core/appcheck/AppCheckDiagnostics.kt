package com.a32b.plant.core.appcheck

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.di.qualifier.ApplicationScope
import com.google.android.gms.common.api.ApiException
import com.google.firebase.appcheck.AppCheckProvider
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.crashlytics.CustomKeysAndValues
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * App Check 제공자를 감싸 발급 시도마다 결과를 [AppCheckTokenMonitor]에 넘긴다 (#920)
 *
 * 발급이 실패해도 SDK는 Firestore 요청에 placeholder 토큰을 붙여 보내고, 오류를 앱에 알리지 않는다.
 * 제공자가 돌려주는 Task를 그대로 SDK에 넘기고 결과만 지켜보므로, 발급 시점과 횟수는 바뀌지 않는다.
 */
class AppCheckTokenObserver @Inject constructor(
    private val monitor: AppCheckTokenMonitor,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun observe(factory: AppCheckProviderFactory): AppCheckProviderFactory =
        AppCheckProviderFactory { firebaseApp ->
            val provider = factory.create(firebaseApp)
            AppCheckProvider {
                provider.token.also { task ->
                    // 리스너에서는 결과만 넘기고, 기록은 앱 scope에서 한다
                    task.addOnCompleteListener(DIRECT_EXECUTOR) { done ->
                        safeRunCatching {
                            if (!done.isCanceled) {
                                val failure = done.exception?.toAppCheckTokenFailure()
                                scope.launch { monitor.onTokenResult(failure) }
                            }
                        }
                    }
                }
            }
        }

    private fun Exception.toAppCheckTokenFailure() = AppCheckTokenFailure(
        exceptionClass = javaClass.name,
        message = message.orEmpty(),
        apiStatusCode = generateSequence<Throwable>(this) { it.cause }
            .take(MAX_CAUSE_DEPTH)
            .filterIsInstance<ApiException>()
            .firstOrNull()?.statusCode,
    )

    private companion object {
        const val MAX_CAUSE_DEPTH = 5
        val DIRECT_EXECUTOR = Executor { it.run() }
    }
}

/** Crashlytics에서 SDK 예외의 스택 대신 이 예외로 남긴다. 사유와 조건은 커스텀 키에 있다 */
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
        // 항목 하나를 못 읽어도 나머지는 남긴다
        fun putSafely(key: String, read: () -> Any?) {
            put(key, safeRunCatching { read()?.toString() ?: AppCheckTokenMonitor.NONE }.getOrDefault(READ_ERROR))
        }

        val activity = context.getSystemService(ActivityManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)

        // ActivityManager.RunningAppProcessInfo.IMPORTANCE_* 값. 100이면 앱이 맨 앞 화면, 125면 포그라운드 서비스 상태
        putSafely("appcheck_importance") {
            ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }.importance
        }
        putSafely("appcheck_screen_on") { power.isInteractive }
        putSafely("appcheck_doze") { power.isDeviceIdleMode }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            putSafely("appcheck_light_doze") { power.isDeviceLightIdleMode }
        }
        putSafely("appcheck_power_save") { power.isPowerSaveMode }
        // 이 앱이 배터리 최적화 대상에서 빠져 있는지
        putSafely("appcheck_battery_unrestricted") { power.isIgnoringBatteryOptimizations(context.packageName) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            putSafely("appcheck_bg_restricted") { activity.isBackgroundRestricted }
        }
        // ConnectivityManager.RESTRICT_BACKGROUND_STATUS_* 값. 1 꺼짐, 2 이 앱은 예외, 3 데이터 절약 모드로 백그라운드 데이터 제한
        putSafely("appcheck_data_saver") { connectivity.restrictBackgroundStatus }

        val networkRead = safeRunCatching {
            connectivity.activeNetwork.let { it to it?.let(connectivity::getNetworkCapabilities) }
        }
        val (network, capabilities) = networkRead.getOrDefault(null to null)
        // 기본 네트워크가 없거나 이 앱에 막혀 있으면 none, 읽지 못했으면 error
        put(
            "appcheck_network",
            when {
                networkRead.isFailure -> READ_ERROR
                capabilities == null -> AppCheckTokenMonitor.NONE
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "validated"
                else -> "not_validated"
            },
        )
        if (capabilities != null) {
            put(
                "appcheck_transport",
                when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    else -> "other"
                },
            )
            put("appcheck_vpn", capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN).toString())
        }
        // 개인 DNS 사용 여부만 남긴다 (서버 이름은 남기지 않음)
        if (network != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            putSafely("appcheck_private_dns") { connectivity.getLinkProperties(network)?.isPrivateDnsActive == true }
        }
    }

    private companion object {
        const val READ_ERROR = "error"
    }
}

class ElapsedRealtimeAppCheckClock @Inject constructor() : AppCheckClock {
    override fun nowMs(): Long = SystemClock.elapsedRealtime()
}
