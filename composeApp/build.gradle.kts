import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("com.android.application")
}

// The release tag feeds this in, for example -PdriveCodeVersion=1.2.0
val releaseVersion = (findProperty("driveCodeVersion") as String?)
    ?.trim()
    ?.removePrefix("v")
    ?.takeIf { it.isNotEmpty() }
    ?: "1.0.0"

val releaseNumbers = releaseVersion
    .split(Regex("[^0-9]+"))
    .filter { it.isNotEmpty() }
    .map { it.toInt() }

require(releaseNumbers.isNotEmpty()) {
    "Version '$releaseVersion' needs at least a major number, for example 1.2.0"
}

val releaseMajor = releaseNumbers.getOrElse(0) { 0 }
val releaseMinor = releaseNumbers.getOrElse(1) { 0 }
val releasePatch = releaseNumbers.getOrElse(2) { 0 }
val releaseVersionCode = releaseMajor * 1_000_000 + releaseMinor * 1_000 + releasePatch
val releasePackageVersion = "$releaseMajor.$releaseMinor.$releasePatch"

// The app reports the version it was built with, so the build stamps one small
// generated source file with the same number the installers use.
val versionSourceDir = layout.buildDirectory.dir("generated/appVersion")
val generateAppVersion = tasks.register("generateAppVersion") {
    val version = releasePackageVersion
    val output = versionSourceDir
    inputs.property("version", version)
    outputs.dir(output)
    doLast {
        val file = output.get().file("com/drivecode/app/AppVersion.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package com.drivecode.app\n\n" +
                "/** Release version this build was stamped with. */\n" +
                "const val APP_VERSION = \"$version\"\n",
        )
    }
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        val commonMain by getting {
            kotlin.srcDir(versionSourceDir)
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation(compose.components.resources)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
                implementation("io.ktor:ktor-client-core:3.0.3")
                implementation("io.ktor:ktor-client-content-negotiation:3.0.3")
                implementation("io.ktor:ktor-client-websockets:3.0.3")
            }
        }
        val androidMain by getting {
            dependencies {
                implementation("androidx.activity:activity-compose:1.8.2")
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("io.ktor:ktor-client-okhttp:3.0.3")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
            }
        }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("net.java.dev.jna:jna-platform:5.14.0")
                implementation("io.ktor:ktor-client-okhttp:3.0.3")
                implementation("io.ktor:ktor-server-core:3.0.3")
                implementation("io.ktor:ktor-server-cio:3.0.3")
                implementation("io.ktor:ktor-server-websockets:3.0.3")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}

// Common code reads the generated version file, so every compilation needs it.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
    dependsOn(generateAppVersion)
}

android {
    namespace = "com.drivecode.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.drivecode.app"
        minSdk = 26
        targetSdk = 34
        versionCode = releaseVersionCode
        versionName = releaseVersion
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/INDEX.LIST")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

compose.resources {
    packageOfResClass = "com.drivecode.app.resources"
}

compose.desktop {
    application {
        mainClass = "com.drivecode.app.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "DriveCode"
            packageVersion = releasePackageVersion
            description = "Drive Code - coding agent for Windows and Android"
            vendor = "Drive Code"

            windows {
                menu = true
                shortcut = true
                dirChooser = true
                upgradeUuid = "0d1f7a7e-3d43-4a4f-9d3a-6f0a2b7c9e11"
            }
        }
    }
}
