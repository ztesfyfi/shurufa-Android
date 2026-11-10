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
        // CI supplies a fresh versionCode/versionName for every workflow run.
        // Local builds retain the checked-in fallback values.
        versionCode = providers.gradleProperty("versionCode").orElse("46").get().toInt()
        versionName = providers.gradleProperty("versionName").orElse("2.0bate5").get()

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.work:work-runtime:2.12.0")
}
