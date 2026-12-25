package com.a32b.plant.di.data

import com.a32b.plant.core.util.DeviceClock
import com.a32b.plant.core.util.SystemDeviceClock
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ClockModule {

    @Binds
    abstract fun bindDeviceClock(impl: SystemDeviceClock): DeviceClock
}
