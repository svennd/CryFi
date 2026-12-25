plugins {
    id("com.android.application") version "9.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

android {
    namespace = "be.localbabymonitor"
    compileSdk = 37
    defaultConfig {
        applicationId = "be.localbabymonitor"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        testInstrumentationRunner = "be.localbabymonitor.LayoutChecks"
        versionName = "0.1.0"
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
