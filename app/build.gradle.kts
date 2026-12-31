import java.io.File
import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

val sherpaOnnxAar = layout.projectDirectory.file("libs/sherpa-onnx-2.0.4.aar")
val sha256Of: (File) -> String = { file ->
    MessageDigest.getInstance("SHA-256")
        .digest(file.readBytes()).joinToString("") { "%02x".format(it) }
}
val fetchSherpaOnnx by tasks.registering {
    val destination = sherpaOnnxAar
    val expectedSha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
    val sourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
    outputs.file(destination)
    // Offline-safe: a present AAR with the pinned hash is never re-fetched,
    // so a cached/vendored copy (see app/libs/README.md) builds with no network.
    onlyIf {
        val existing = destination.asFile
        !existing.exists() || sha256Of(existing) != expectedSha256
    }
    doLast {
        val file = destination.asFile
        if (file.exists() && sha256Of(file) == expectedSha256) return@doLast
        file.parentFile.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        try {
            URL(sourceUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }.getInputStream().use { input ->
                temporary.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            check(sha256Of(temporary) == expectedSha256) { "Sherpa ONNX checksum mismatch" }
            check(temporary.renameTo(file)) { "Cannot install Sherpa ONNX AAR" }
        } catch (error: Exception) {
            throw org.gradle.api.GradleException(
                "Could not fetch Sherpa ONNX AAR from $sourceUrl (${error.message}). " +
                    "For an offline build, place sherpa-onnx-2.0.4.aar with SHA-256 " +
                    "$expectedSha256 in app/libs/ first (see app/libs/README.md).",
                error,
            )
        } finally {
            temporary.delete()
        }
    }
}

tasks.configureEach {
    if (name == "preBuild" || name.startsWith("compile") || name.startsWith("merge")) {
        dependsOn(fetchSherpaOnnx)
    }
}

android {
    namespace = "com.playnest.player"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.playnest.player"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "2.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Phone ABIs only: x86/x86_64 native AI libs roughly double the APK size.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        jniLibs {
            // Sherpa and the Java ONNX bindings share one native runtime in the APK.
            pickFirsts += "**/libonnxruntime.so"
            // Extract native libs on install: avoids silent native-load closes on
            // some OEM Android builds that mishandle compressed .so loading.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui:1.7.2")
    implementation("androidx.compose.ui:ui-tooling-preview:1.7.2")
    implementation("androidx.compose.material3:material3:1.3.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.guava:guava:33.2.1-android")

    // Local ONNX inference. The Sherpa AAR is fetched at build time with a pinned checksum.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    implementation(files(sherpaOnnxAar.asFile))
    // Pure-Java TAR/BZip2 extraction for optional in-app Whisper model downloads.
    implementation("org.apache.commons:commons-compress:1.26.2")

    implementation("androidx.room:room-runtime:2.6.1")
    // All-codec fallback engine (libVLC) for formats Media3 cannot decode.
    // 3.7.8 requires compileSdk 36; 3.6.5 is the last line compatible with SDK 34.
    implementation("org.videolan.android:libvlc-all:3.6.5")
    // Offline subtitle translation (dual subtitles).
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    debugImplementation("androidx.compose.ui:ui-tooling:1.7.2")
}
