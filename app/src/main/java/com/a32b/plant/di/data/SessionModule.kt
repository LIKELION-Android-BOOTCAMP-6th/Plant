package com.a32b.plant.di.data

import com.a32b.plant.data.session.SessionExpiredEvent
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredObserver
import com.a32b.plant.presentation.studying.service.StudyingTimerLauncherImpl
import com.a32b.plant.presentation.studying.session.StudyingTimerLauncher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {

    @Binds
    @Singleton
    abstract fun bindSessionExpiredNotifier(impl: SessionExpiredEvent) : SessionExpiredNotifier

    @Binds
    @Singleton
    abstract fun bindSessionExpiredObserver(impl: SessionExpiredEvent): SessionExpiredObserver

    @Binds
    @Singleton
    abstract fun bindStudyingTimerLauncher(impl: StudyingTimerLauncherImpl): StudyingTimerLauncher
}
