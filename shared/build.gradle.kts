plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

/**
 * Gemeinsamer Code für Android, PC (Windows/Linux) und iOS: Tresor, Kryptografie, Sync, Oberfläche.
 * - commonMain: fast alles, inkl. reiner Kotlin-Kryptografie (für iOS) und Compose-Oberfläche
 * - jvmShared:  Android + PC: geprüfte Kryptografie aus BouncyCastle/JCE, Sockets aus java.net
 * - iosMain:    iOS: POSIX-Sockets, Schlüsselbund (Face ID / Touch ID)
 */
kotlin {
    androidTarget { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    jvm("desktop") { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { t ->
        t.binaries.framework { baseName = "Shared"; isStatic = true }
    }
    applyDefaultHierarchyTemplate()
    sourceSets {
        all { languageSettings.optIn("kotlin.ExperimentalStdlibApi") }
        commonMain.dependencies {
            api(compose.runtime)
            api(compose.foundation)
            api(compose.material3)
            api("org.jetbrains.compose.material:material-icons-core:1.7.3")
            api(compose.ui)
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            api("com.squareup.okio:okio:3.10.2")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val jvmShared by creating {
            dependsOn(commonMain.get())
            dependencies {
                api("org.bouncycastle:bcprov-jdk18on:1.82")   // Argon2id, X25519, ML-KEM-768, ChaCha20-Poly1305, HKDF, Ed25519
                implementation("com.google.zxing:core:3.5.3")  // QR-Code für die Kopplung
            }
        }
        androidMain {
            dependsOn(jvmShared)
            dependencies {
                api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
                implementation("androidx.activity:activity-compose:1.10.1")
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("androidx.biometric:biometric:1.1.0")
                implementation("androidx.fragment:fragment-ktx:1.8.5")
                implementation("com.journeyapps:zxing-android-embedded:4.3.0") { isTransitive = false }
            }
        }
        val desktopMain by getting {
            dependsOn(jvmShared)
            dependencies { api("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2") }
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("junit:junit:4.13.2")
            }
        }
    }
}

android {
    namespace = "app.pocketkey.shared"
    compileSdk = 35
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { disable += "GradleDependency" }
}
