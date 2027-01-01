plugins {
    id("com.android.application")
    id("jacoco")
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
        versionCode = providers.gradleProperty("versionCode").orElse("2004000").get().toInt()
        versionName = providers.gradleProperty("versionName").orElse("2.4.0").get()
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
    // 真实 org.json 实现：android.jar 里的同名类在桌面 JVM 是抛异常的桩
    testImplementation("org.json:json:20231013")
}

// JVM 单测覆盖率（ARCHITECTURE.md「Testing」）：CI 输出报告，先看清哪块没测到。
// 只统计纯逻辑包，不包含 Android 框架耦合的 UI 类（覆盖率对它们没有意义）。
android {
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.configure<JacocoTaskExtension> {
                isIncludeNoLocationClasses = true
                // JDK 17 内部反射类无法插桩，不排除会让单测直接崩。
                excludes = listOf("jdk.internal.*")
            }
        }
    }
}

tasks.register("jacocoTestReport", JacocoReport::class) {
    dependsOn("testDebugUnitTest")
    reports {
        xml.required = true
        html.required = true
        csv.required = false
    }
    val debugTree = fileTree(layout.buildDirectory.dir("intermediates/javac/debug"))
    classDirectories.setFrom(debugTree.matching {
        // UI/服务类依赖 Android 框架，JVM 覆盖率对它们没有意义，先排除看逻辑层。
        exclude("**/MyImeService*", "**/SettingsActivity*")
    })
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(layout.buildDirectory.file("jacoco/testDebugUnitTest.exec"))
}
