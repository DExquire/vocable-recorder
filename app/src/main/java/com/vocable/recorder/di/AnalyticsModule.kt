package com.vocable.recorder.di

import com.vocable.recorder.data.analytics.LogcatAnalytics
import com.vocable.recorder.domain.analytics.Analytics
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * The single place analytics is bound.
 *
 * To add a vendor: implement [Analytics] in `data/analytics`, and change this
 * binding to a `@Provides` that returns
 * `FanOutAnalytics(listOf(logcat, vendor))`. No screen, ViewModel or repository
 * changes, because none of them import an SDK.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AnalyticsModule {

    @Binds
    abstract fun bindAnalytics(impl: LogcatAnalytics): Analytics
}
