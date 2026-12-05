package com.renteasy.app.di

import com.renteasy.app.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier

/** True only in debug builds. Enables the labelled checkout demo, which never writes paid status. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PaymentDemoEnabled

@Module
@InstallIn(SingletonComponent::class)
object PaymentModule {

    @Provides
    @PaymentDemoEnabled
    fun providePaymentDemoEnabled(): Boolean = BuildConfig.DEBUG
}
