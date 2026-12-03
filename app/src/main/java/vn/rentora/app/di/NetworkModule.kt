package vn.rentora.app.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import vn.rentora.app.BuildConfig
import vn.rentora.core.network.NetworkConfiguration

@Module
@InstallIn(SingletonComponent::class)
internal object NetworkModule {
    @Provides
    @Singleton
    fun provideNetworkConfiguration(): NetworkConfiguration =
        if (BuildConfig.RENTORA_ENVIRONMENT == "disabled") {
            NetworkConfiguration.Disabled
        } else {
            NetworkConfiguration.Supabase(
                endpoint = BuildConfig.SUPABASE_URL,
                publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
            )
        }
}
