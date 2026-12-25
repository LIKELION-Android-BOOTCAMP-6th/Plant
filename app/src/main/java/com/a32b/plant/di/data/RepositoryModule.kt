package com.a32b.plant.di.data

import com.a32b.plant.data.repository.AppConfigRepositoryImpl
import com.a32b.plant.data.repository.AuthRepositoryImpl
import com.a32b.plant.data.repository.BlockRepositoryImpl
import com.a32b.plant.data.repository.CommunityRepositoryImpl
import com.a32b.plant.data.repository.CommunityReportRepositoryImpl
import com.a32b.plant.data.repository.FeedbackRepositoryImpl
import com.a32b.plant.data.repository.GalleryRepositoryImpl
import com.a32b.plant.data.repository.ItemRepositoryImpl
import com.a32b.plant.data.repository.ShopRepositoryImpl
import com.a32b.plant.data.repository.PotRepositoryImpl
import com.a32b.plant.data.repository.ReportRepositoryImpl
import com.a32b.plant.data.repository.StudyLogRepositoryImpl
import com.a32b.plant.data.repository.StudyingRepositoryImpl
import com.a32b.plant.data.repository.UserRepositoryImpl
import com.a32b.plant.domain.repository.AppConfigRepository
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.BlockRepository
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.repository.CommunityReportRepository
import com.a32b.plant.domain.repository.FeedbackRepository
import com.a32b.plant.domain.repository.GalleryRepository
import com.a32b.plant.domain.repository.ItemRepository
import com.a32b.plant.domain.repository.ShopRepository
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.ReportRepository
import com.a32b.plant.domain.repository.StudyLogRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAppConfigRepository(impl: AppConfigRepositoryImpl): AppConfigRepository

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl) : AuthRepository

    @Binds
    @Singleton
    abstract fun bindBlockRepository(impl: BlockRepositoryImpl): BlockRepository

    @Binds
    @Singleton
    abstract fun bindCommunityRepository(impl: CommunityRepositoryImpl) : CommunityRepository

    @Binds
    @Singleton
    abstract fun bindCommunityReportRepository(impl: CommunityReportRepositoryImpl): CommunityReportRepository

    @Binds
    @Singleton
    abstract fun bindFeedbackRepository(impl: FeedbackRepositoryImpl): FeedbackRepository

    @Binds
    @Singleton
    abstract fun bindPotRepository(impl: PotRepositoryImpl) : PotRepository

    @Binds
    @Singleton
    abstract fun bindReportRepository(impl: ReportRepositoryImpl): ReportRepository

    @Binds
    @Singleton
    abstract fun bindStudyingRepository(impl: StudyingRepositoryImpl): StudyingRepository

    @Binds
    @Singleton
    abstract fun bindUserRepository(impl: UserRepositoryImpl) : UserRepository

    @Binds
    @Singleton
    abstract fun bindStudyLogRepository(
        studyLogRepositoryImpl: StudyLogRepositoryImpl
    ): StudyLogRepository

    @Binds
    @Singleton
    abstract fun bindItemRepository(impl: ItemRepositoryImpl) : ItemRepository

    @Binds
    @Singleton
    abstract fun bindShopRepository(impl: ShopRepositoryImpl) : ShopRepository

    @Binds
    @Singleton
    abstract fun bindGalleryRepository(impl: GalleryRepositoryImpl) : GalleryRepository
}
