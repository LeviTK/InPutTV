plugins {
    id("com.android.application")
}

android {
    namespace = "example.tvsearch"
    compileSdk = 36
    defaultConfig {
        applicationId = "example.tvsearch"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
