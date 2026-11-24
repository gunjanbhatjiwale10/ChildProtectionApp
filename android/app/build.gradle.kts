/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 P0 — Unified Single-APK Gradle Build Configuration.
 */
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.familyguard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.familyguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "3.0.0-p0"
    }

    signingConfigs {
        create("release") {
            val storePath = System.getenv("FAMILYGUARD_KEYSTORE_PATH")
                ?: keystoreProps.getProperty("storeFile")
                ?: "keystore/familyguard-release.jks"
            storeFile = rootProject.file(storePath)
            storePassword = System.getenv("FAMILYGUARD_KEYSTORE_PASSWORD")
                ?: keystoreProps.getProperty("storePassword")
                ?: ""
            keyAlias = System.getenv("FAMILYGUARD_KEY_ALIAS")
                ?: keystoreProps.getProperty("keyAlias")
                ?: "familyguard_release"
            keyPassword = System.getenv("FAMILYGUARD_KEY_PASSWORD")
                ?: keystoreProps.getProperty("keyPassword")
                ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// FG30-FR-001 Release Build Guard: fail build if any Mock*Repository file or reference exists in production sources.
tasks.register("verifyNoMocksInRelease") {
    group = "verification"
    description = "Enforces FG30-FR-001: verifies zero MockParentRepository/MockChildRepository artifacts in production sources."
    doLast {
        val roots = listOf(
            project.file("src/main"),
            rootProject.file("core-model/src/main")
        )
        val forbiddenPattern = Regex("\\bMock(Parent|Child)Repository\\b")
        val violations = mutableListOf<String>()
        roots.filter { it.exists() }.forEach { root ->
            root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
                if (f.name.contains("Mock", ignoreCase = true) && f.name.contains("Repository", ignoreCase = true)) {
                    violations.add("Forbidden mock repository file: ${f.path}")
                }
                val text = f.readText()
                if (forbiddenPattern.containsMatchIn(text)) {
                    violations.add("Forbidden mock reference in: ${f.path}")
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("FG30-FR-001 violation — Mock repositories detected in release sources:\n" + violations.joinToString("\n"))
        }
        println("FG30-FR-001 check passed: 0 mock repositories found in :app and :core-model production sources.")
    }
}

tasks.matching { it.name == "preReleaseBuild" || it.name == "assembleRelease" }.configureEach {
    dependsOn("verifyNoMocksInRelease")
}

dependencies {
    implementation(project(":core-model"))

    val composeBom = platform("androidx.compose:compose-bom:2024.10.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // CameraX + ZXing for QR scanning (Child pairing + optional Parent QR import) & QR generation
    implementation("androidx.camera:camera-camera2:1.4.0")
    implementation("androidx.camera:camera-lifecycle:1.4.0")
    implementation("androidx.camera:camera-view:1.4.0")
    implementation("com.google.zxing:core:3.5.3")
}
