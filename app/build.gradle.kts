plugins {
    id("com.android.application")
}

android {
    namespace = "com.ztesfyfi.ime"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.ztesfyfi.ime"
        minSdk = 26
        targetSdk = 35
        versionCode = 43
        versionName = "2.0bate2"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // 后台定时同步：只有这一个第三方依赖（WorkManager 及其传递依赖）
    implementation("androidx.work:work-runtime:2.12.0")
}
