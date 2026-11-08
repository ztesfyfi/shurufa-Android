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
        versionCode = 41
        versionName = "1.31"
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
    // 后台定时同步：WorkManager 及其传递依赖
    implementation("androidx.work:work-runtime:2.12.0")

    // 纯 JVM 单元测试：覆盖不依赖 Android Context 的输入算法
    testImplementation("junit:junit:4.13.2")
}
