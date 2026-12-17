package com.a32b.plant.di.data

import com.a32b.plant.data.datasource.StudyLogRemoteDataSource
import com.a32b.plant.data.datasource.StudyLogRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.auth.AuthRemoteDataSource
import com.a32b.plant.data.source.remote.auth.AuthRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.block.BlockRemoteDataSource
import com.a32b.plant.data.source.remote.block.BlockRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.community.CommunityRemoteDataSource
import com.a32b.plant.data.source.remote.community.CommunityRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.community.CommunityReportRemoteDataSource
import com.a32b.plant.data.source.remote.community.CommunityReportRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.config.AppConfigRemoteDataSource
import com.a32b.plant.data.source.remote.config.AppConfigRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.feedback.FeedbackRemoteDataSource
import com.a32b.plant.data.source.remote.feedback.FeedbackRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.pot.PotRemoteDataSource
import com.a32b.plant.data.source.remote.pot.PotRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.studying.StudyingRemoteDataSource
import com.a32b.plant.data.source.remote.studying.StudyingRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.user.UserRemoteDataSource
import com.a32b.plant.data.source.remote.user.UserRemoteDataSourceImpl
import com.a32b.plant.data.source.local.StudyingLocalDataSource
import com.a32b.plant.data.source.local.StudyingLocalDataSourceImpl
import com.a32b.plant.data.source.local.SettingsLocalDataSource
import com.a32b.plant.data.source.local.SettingsLocalDataSourceImpl
import com.a32b.plant.data.source.local.GalleryLocalDataSource
import com.a32b.plant.data.source.local.GalleryLocalDataSourceImpl
import com.a32b.plant.data.source.remote.item.ItemRemoteDataSourceImpl
import com.a32b.plant.data.source.remote.item.ItemRemoteDataSource
import com.a32b.plant.data.source.remote.shop.ShopRemoteDataSource
import com.a32b.plant.data.source.remote.shop.ShopRemoteDataSourceImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataSourceModule {
    @Binds
    @Singleton
    abstract fun bindAuthRemoteDataSource(impl: AuthRemoteDataSourceImpl) : AuthRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindBlockRemoteDataSource(impl: BlockRemoteDataSourceImpl): BlockRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindCommunityRemoteDataSource(impl: CommunityRemoteDataSourceImpl) : CommunityRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindCommunityReportRemoteDataSource(impl: CommunityReportRemoteDataSourceImpl): CommunityReportRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindAppConfigRemoteDataSource(impl: AppConfigRemoteDataSourceImpl): AppConfigRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindFeedbackRemoteDataSource(impl: FeedbackRemoteDataSourceImpl): FeedbackRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindPotRemoteDataSource(impl: PotRemoteDataSourceImpl) : PotRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindStudyingRemoteDataSource(impl: StudyingRemoteDataSourceImpl) : StudyingRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindUserRemoteDataSource(impl: UserRemoteDataSourceImpl) : UserRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindStudyingLocalDataSource(impl: StudyingLocalDataSourceImpl) : StudyingLocalDataSource

    @Binds
    @Singleton
    abstract fun bindSettingsLocalDataSource(
        impl: SettingsLocalDataSourceImpl
    ): SettingsLocalDataSource

    @Binds
    @Singleton
    abstract fun bindStudyLogRemoteDataSource(
        impl: StudyLogRemoteDataSourceImpl
    ): StudyLogRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindItemDataSource(impl: ItemRemoteDataSourceImpl) : ItemRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindShopDataSource(impl: ShopRemoteDataSourceImpl) : ShopRemoteDataSource

    @Binds
    @Singleton
    abstract fun bindGalleryLocalDataSource(impl: GalleryLocalDataSourceImpl) : GalleryLocalDataSource

}
