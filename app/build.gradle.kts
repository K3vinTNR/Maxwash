import groovy.json.JsonSlurper
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val tomTomApiKey = listOf(
    providers.environmentVariable("TOMTOM_API_KEY").orNull,
    localProperties.getProperty("TOMTOM_API_KEY"),
    providers.gradleProperty("TOMTOM_API_KEY").orNull
).firstNotNullOfOrNull { it?.trim()?.removeSurrounding("\"")?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()

// Check packaging, so IDE sync and local unit tests can still run without credentials.
val checkTomTomKey = tasks.register("checkTomTomKey") {
    val configured = tomTomApiKey.isNotBlank() && tomTomApiKey != "API_KEY_ANDA" &&
        tomTomApiKey.none { it.isWhitespace() || it == '"' }
    doLast {
        check(configured) {
            "Peta MAXWASH memerlukan TOMTOM_API_KEY. Isi local.properties atau variabel lingkungan sebelum membuat APK."
        }
    }
}
tasks.matching { it.name in setOf("packageDebug", "packageRelease", "packageDebugBundle", "packageReleaseBundle") }
    .configureEach { dependsOn(checkTomTomKey) }
val supabaseUrl = localProperties.getProperty("SUPABASE_URL", "").trim()
val supabaseKey = localProperties.getProperty("SUPABASE_PUBLISHABLE_KEY", "").trim()
    .ifBlank { localProperties.getProperty("SUPABASE_ANON_KEY", "").trim() }
val supabaseTablePrefix = localProperties.getProperty("SUPABASE_TABLE_PREFIX", "").trim()

fun isAnonKey(value: String): Boolean {
    val parts = value.split('.')
    if (parts.size != 3) return false
    return runCatching {
        val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
        val claims = JsonSlurper().parseText(payload) as? Map<*, *>
        claims?.get("role") == "anon"
    }.getOrDefault(false)
}

require(supabaseKey.isEmpty() || supabaseKey.startsWith("sb_publishable_") || isAnonKey(supabaseKey)) {
    "Gunakan Supabase publishable key atau legacy anon key di local.properties."
}
require(supabaseTablePrefix.isEmpty() || supabaseTablePrefix == "maxwash_v2_") {
    "Gunakan SUPABASE_TABLE_PREFIX=maxwash_v2_ untuk project Supabase yang memakai skema lama."
}

fun buildConfigString(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
    .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""

android {
    namespace = "org.umn.maxwash"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "org.umn.maxwash"
        minSdk = 27
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "org.umn.maxwash.MaxwashTestRunner"
        buildConfigField("String", "TOMTOM_API_KEY", buildConfigString(tomTomApiKey))
        buildConfigField("String", "SUPABASE_URL", buildConfigString(supabaseUrl))
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", buildConfigString(supabaseKey))
        buildConfigField("String", "SUPABASE_TABLE_PREFIX", buildConfigString(supabaseTablePrefix))
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.google.play.services.location)
    implementation(libs.ktor.client.android)
    implementation(libs.kotlinx.serialization.json)
    ksp(libs.androidx.room.compiler)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.mock)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
