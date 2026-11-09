plugins {
    id("com.android.application")
}

// 测试版编号由 GitHub Actions 的工作流运行号生成，确保每次新构建都可覆盖安装。
val betaNumber = (System.getenv("BETA_NUMBER") ?: "1").toInt()

android {
    namespace = "com.ztesfyfi.ime"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.ztesfyfi.ime"
        minSdk = 26
        targetSdk = 35
        versionCode = 20000 + betaNumber
        versionName = "2.0-beta$betaNumber"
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
