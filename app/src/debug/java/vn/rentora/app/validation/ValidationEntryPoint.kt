package vn.rentora.app.validation

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import vn.rentora.app.feature.auth.SessionRepository
import vn.rentora.core.network.NetworkConfiguration
import vn.rentora.core.network.SupabaseConnection
import vn.rentora.core.network.SupabaseInteractiveAuth

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ValidationEntryPoint {
    fun connection(): SupabaseConnection
    fun configuration(): NetworkConfiguration
    fun interactiveAuth(): SupabaseInteractiveAuth
    fun sessions(): SessionRepository
}
