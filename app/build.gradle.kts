plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val backendBaseUrl = providers.gradleProperty("backendBaseUrl").orElse("http://127.0.0.1:4711").get()
val backendExternalUrl = providers.gradleProperty("backendExternalUrl").orElse("").get()
val buildingRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (buildingRelease && !backendBaseUrl.startsWith("https://")) {
    error("Release builds require an HTTPS backendBaseUrl; HTTP is allowed only for Debug/LAN builds")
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
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "BACKEND_BASE_URL", "\"${backendBaseUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "BACKEND_EXTERNAL_URL", "\"${backendExternalUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "BACKEND_HEALTH_PATH", "\"/health\"")
    }

    buildTypes {
        release {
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
