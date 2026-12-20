package com.vocable.recorder.di

import javax.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MainDispatcher

/**
 * Process-lifetime scope. Used by singletons that must keep collecting after
 * every screen is gone (billing connection, entitlement derivation, capture).
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope
