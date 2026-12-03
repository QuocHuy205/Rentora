package vn.rentora.app.validation

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import vn.rentora.core.network.NetworkConfiguration
import vn.rentora.core.network.SupabaseConnection

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ValidationEntryPoint {
    fun connection(): SupabaseConnection
    fun configuration(): NetworkConfiguration
}
