import com.google.gms.googleservices.GoogleServicesPlugin
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

val environment = providers.gradleProperty("rentora.environment")
    .orElse(providers.environmentVariable("RENTORA_ENVIRONMENT"))
    .orElse("disabled")
    .get()
val supabaseUrl = providers.gradleProperty("rentora.supabaseUrl")
    .orElse(providers.environmentVariable("RENTORA_SUPABASE_URL"))
    .orElse("")
    .get()
val supabaseKey = providers.gradleProperty("rentora.supabasePublishableKey")
    .orElse(providers.environmentVariable("RENTORA_SUPABASE_PUBLISHABLE_KEY"))
    .orElse("")
    .get()

require(environment in setOf("disabled", "local", "dev")) {
    "Rentora environment must be disabled, local, or dev."
}
if (environment != "disabled") {
    require(supabaseKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))) {
        "Supply a Supabase publishable key for the selected environment."
    }
    val endpoint = runCatching { URI(supabaseUrl) }.getOrNull()
    require(endpoint != null && endpoint.rawUserInfo == null &&
        endpoint.rawQuery == null && endpoint.rawFragment == null &&
        endpoint.rawPath in setOf("", "/")
    ) { "Supply a Supabase project URL without credentials, query, or fragments." }
    val host = endpoint.host.orEmpty()
    val validEndpoint = when (environment) {
        "local" -> endpoint.scheme == "http" &&
            host in setOf("10.0.2.2", "127.0.0.1", "localhost") && endpoint.port == 54321
        else -> endpoint.scheme == "https" && endpoint.port in setOf(-1, 443) &&
            host.endsWith(".supabase.co") && host.length > ".supabase.co".length
    }
    require(validEndpoint) { "Supabase URL does not match the selected Rentora environment." }
}

// An absent file is expected in a fresh checkout. A present file must still match its variant ID.
googleServices {
    missingGoogleServicesStrategy = GoogleServicesPlugin.MissingGoogleServicesStrategy.IGNORE
}

android {
    namespace = "vn.rentora.app"
    compileSdk = libs.versions.android.compile.sdk.get().toInt()

    defaultConfig {
        applicationId = "vn.rentora.app"
        minSdk = libs.versions.android.min.sdk.get().toInt()
        targetSdk = libs.versions.android.target.sdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "vn.rentora.app.validation.FoundationValidationRunner"
        buildConfigField("String", "RENTORA_ENVIRONMENT", "\"disabled\"")
        buildConfigField("String", "SUPABASE_URL", "\"\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "RENTORA_ENVIRONMENT", "\"$environment\"")
            if (environment != "disabled") {
                buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
                buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:network"))
    implementation(libs.serialization.json)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)

    debugImplementation(libs.androidx.compose.debugtooling)
    debugImplementation(libs.androidx.compose.preview)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
