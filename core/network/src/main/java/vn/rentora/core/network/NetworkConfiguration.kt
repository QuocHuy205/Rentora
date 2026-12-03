package vn.rentora.core.network

sealed interface NetworkConfiguration {
    data object Disabled : NetworkConfiguration

    class Supabase(
        internal val endpoint: String,
        internal val publishableKey: String,
    ) : NetworkConfiguration
}
