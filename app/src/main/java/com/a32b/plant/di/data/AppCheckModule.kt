package com.a32b.plant.di.data

import com.a32b.plant.core.appcheck.AndroidAppCheckDeviceStateReader
import com.a32b.plant.core.appcheck.AppCheckClock
import com.a32b.plant.core.appcheck.AppCheckDeviceStateReader
import com.a32b.plant.core.appcheck.AppCheckFailureReporter
import com.a32b.plant.core.appcheck.AppCheckTokenPrefetcher
import com.a32b.plant.core.appcheck.CrashlyticsAppCheckFailureReporter
import com.a32b.plant.core.appcheck.ElapsedRealtimeAppCheckClock
import com.a32b.plant.core.appcheck.FirebaseAppCheckTokenPrefetcher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** App Check 토큰 발급 실패 진단 (#920), 토큰 미리 받기 (#882) */
@Module
@InstallIn(SingletonComponent::class)
abstract class AppCheckModule {

    @Binds
    abstract fun bindAppCheckFailureReporter(impl: CrashlyticsAppCheckFailureReporter): AppCheckFailureReporter

    @Binds
    abstract fun bindAppCheckDeviceStateReader(impl: AndroidAppCheckDeviceStateReader): AppCheckDeviceStateReader

    @Binds
    abstract fun bindAppCheckClock(impl: ElapsedRealtimeAppCheckClock): AppCheckClock

    @Binds
    abstract fun bindAppCheckTokenPrefetcher(impl: FirebaseAppCheckTokenPrefetcher): AppCheckTokenPrefetcher
}
