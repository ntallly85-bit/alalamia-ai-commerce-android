plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val backendBaseUrl = providers.gradleProperty("backendBaseUrl").orElse("").get()
val backendExternalUrl = providers.gradleProperty("backendExternalUrl").orElse("").get()
val appVersionCode = providers.gradleProperty("versionCode").orElse("1").get().toInt()
val appVersionName = providers.gradleProperty("versionName").orElse("0.1.0").get()
// A stable signing key keeps ANDROID_ID, device rows and Keystore keys stable across builds.
// CI restores release.keystore from the ANDROID_KEYSTORE_BASE64 secret before building.
val stableKeystore = rootProject.file("release.keystore")
val hasStableKeystore = stableKeystore.exists() && !System.getenv("ANDROID_KEYSTORE_PASSWORD").isNullOrBlank()
val buildingRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (buildingRelease && !backendBaseUrl.startsWith("https://") && !backendExternalUrl.startsWith("https://")) {
    error("Release builds require a configured HTTPS backendBaseUrl or backendExternalUrl; HTTP is allowed only for Debug/LAN builds")
}
if (backendExternalUrl.isNotBlank() && !backendExternalUrl.startsWith("https://")) {
    error("backendExternalUrl must use HTTPS when configured")
}

android {
    namespace = "com.alalamia.aicommerce"
    compileSdk = 35
    buildFeatures { buildConfig = true }

    defaultConfig {
        applicationId = "com.alalamia.aicommerce"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "BACKEND_BASE_URL", "\"${backendBaseUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "BACKEND_EXTERNAL_URL", "\"${backendExternalUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "BACKEND_HEALTH_PATH", "\"/health\"")
    }

    signingConfigs {
        create("stable") {
            if (hasStableKeystore) {
                storeFile = stableKeystore
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "alalamia"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (hasStableKeystore) signingConfig = signingConfigs.getByName("stable")
        }
        release {
            if (hasStableKeystore) signingConfig = signingConfigs.getByName("stable")
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
