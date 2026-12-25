plugins {
    id("com.android.application") version "9.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

// Map stable release tags to increasing Android version codes. Each minor/patch
// component occupies three digits. Local development keeps the original defaults.
val releaseVersion = providers.gradleProperty("cryfiVersion").orNull
val releaseCode = releaseVersion?.let { version ->
    require(Regex("""(0|[1-9][0-9]{0,3})[.](0|[1-9][0-9]{0,2})[.](0|[1-9][0-9]{0,2})""").matches(version)) {
        "Expected MAJOR.MINOR.PATCH with minor and patch in 0..999"
    }
    val (major, minor, patch) = version.split('.').map(String::toInt)
    require(major <= 2099 && version != "0.0.0")
    major * 1_000_000 + minor * 1_000 + patch
}

android {
    namespace = "be.localbabymonitor"
    compileSdk = 37
    defaultConfig {
        applicationId = "be.localbabymonitor"
        minSdk = 26
        targetSdk = 37
        versionCode = releaseCode ?: 1
        testInstrumentationRunner = "be.localbabymonitor.LayoutChecks"
        versionName = releaseVersion ?: "0.1.0"
    }
    buildTypes {
        create("provisioning") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".provisioning"
            matchingFallbacks += "debug"
        }
    }
    sourceSets {
        getByName("provisioning").kotlin.srcDir("src/usb/kotlin")
        getByName("test").kotlin.srcDir("src/usb/kotlin")
        getByName("debug").kotlin.srcDir("src/ordinary/java")
        getByName("release").kotlin.srcDir("src/ordinary/java")
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    debugImplementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    testImplementation("junit:junit:4.13.2")
}
