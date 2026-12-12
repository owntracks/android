package org.owntracks.android.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import org.owntracks.android.ui.welcome.GmsPlayServicesChecker
import org.owntracks.android.ui.welcome.PlayServicesChecker

@InstallIn(SingletonComponent::class)
@Module
abstract class PlayServicesCheckerModule {
  @Binds abstract fun bindPlayServicesChecker(checker: GmsPlayServicesChecker): PlayServicesChecker
}
