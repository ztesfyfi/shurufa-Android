plugins {
    id("com.android.application")
}

val releaseKeystorePath = System.getenv("MYIME_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("MYIME_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("MYIME_KEY_ALIAS")
val releaseKeyPassword = System.getenv("MYIME_KEY_PASSWORD")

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
        versionCode = providers.gradleProperty("versionCode").orElse("2001001").get().toInt()
        versionName = providers.gradleProperty("versionName").orElse("2.1.1").get()
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            // Release builds intentionally have no fallback/debug signing key.
            // CI must inject the private keystore through GitHub Actions Secrets.
            if (!releaseKeystorePath.isNullOrBlank()) {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseStorePassword ?: ""
                keyAlias = releaseKeyAlias ?: ""
                keyPassword = releaseKeyPassword ?: ""
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.work:work-runtime:2.12.0")
    testImplementation("junit:junit:4.13.2")
}
