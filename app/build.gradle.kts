plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sdm.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sdm.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.2.2"
        resourceConfigurations += listOf("en")
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    }

    packaging {
        jniLibs {
            // Required by youtubedl-android so embedded python/aria2c/qjs binaries are executable.
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.version",
                "DebugProbesKt.bin"
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Core video extraction + 16-32 connection fast downloader (native Android MediaMuxer replaces 34MB FFmpeg)
    val youtubedlVersion = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$youtubedlVersion")
    implementation("io.github.junkfood02.youtubedl-android:aria2c:$youtubedlVersion")

    testImplementation("junit:junit:4.13.2")
}

// Automatically strip dead static archives/test modules from libpython.zip.so
// and recompress embedded runtime zips at Deflate level 9 during release builds.
tasks.configureEach {
    if (name == "mergeReleaseNativeLibs") {
        doLast {
            val scriptFile = rootProject.file("scripts/slim_python_zip.py")
            if (!scriptFile.exists()) return@doLast
            val pythonCmd = listOf("python3", "python").firstOrNull { candidate ->
                runCatching {
                    ProcessBuilder(candidate, "--version").start().waitFor() == 0
                }.getOrDefault(false)
            }
            if (pythonCmd == null) {
                logger.warn("[slim_python_zip] Python not found; skipping native zip optimization.")
                return@doLast
            }
            val dirs = outputs.files.files.filter { it.exists() }.map { it.absolutePath }
            if (dirs.isEmpty()) return@doLast
            val proc = ProcessBuilder(listOf(pythonCmd, scriptFile.absolutePath) + dirs)
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            logger.lifecycle(out.trim())
            if (code != 0) {
                throw GradleException("slim_python_zip.py failed with exit code $code")
            }
        }
    }
}
