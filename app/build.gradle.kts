plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.ruslin.cooler"
    compileSdk {
        version = release(37)
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "app.ruslin.cooler"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            ndk {
                abiFilters += "arm64-v8a"
            }
            optimization {
                enable = true
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Ensure uncompressed page-aligned .so packaging for 16KB page size compliance
            useLegacyPackaging = false
        }
    }
}

// Compile Rust native core per variant (arm64-v8a + x86_64 for debug, arm64-v8a for release)
android.sourceSets.getByName("main").jniLibs.directories.clear()
for (buildType in listOf("debug", "release")) {
    val variant = buildType.replaceFirstChar(Char::uppercaseChar)
    val output = layout.buildDirectory.dir("generated/rustJniLibs/$buildType")
    val rustDir = rootProject.layout.projectDirectory.dir("rust-core")
    val buildScript = if (buildType == "debug") {
        """
        "${'$'}1" build --release --locked --target aarch64-linux-android
        install -Dm644 "${'$'}CARGO_TARGET_DIR/aarch64-linux-android/release/libcooler_core.so" "${'$'}2/arm64-v8a/libcooler_core.so"
        "${'$'}1" build --release --locked --target x86_64-linux-android
        install -Dm644 "${'$'}CARGO_TARGET_DIR/x86_64-linux-android/release/libcooler_core.so" "${'$'}2/x86_64/libcooler_core.so"
        """.trimIndent()
    } else {
        """
        "${'$'}1" build --release --locked --target aarch64-linux-android
        install -Dm644 "${'$'}CARGO_TARGET_DIR/aarch64-linux-android/release/libcooler_core.so" "${'$'}2/arm64-v8a/libcooler_core.so"
        """.trimIndent()
    }
    val nativeTask = tasks.register<Exec>("build${variant}RustCore") {
        workingDir = rustDir.asFile
        inputs.files(rustDir.file("Cargo.toml"), rustDir.file("Cargo.lock"), rustDir.file(".cargo/config.toml"))
        inputs.dir(rustDir.dir("src"))
        outputs.dir(output)
        environment("CARGO_TARGET_DIR", layout.buildDirectory.dir("rustTarget/$buildType").get().asFile.absolutePath)
        val cargo = File(System.getProperty("user.home"), ".cargo/bin/cargo").absolutePath
        commandLine("bash", "-eu", "-c", buildScript, "build-cooler-native", cargo, output.get().asFile.absolutePath)
    }
    android.sourceSets.getByName(buildType).jniLibs.directories.add(output.get().asFile.absolutePath)
    tasks.configureEach {
        if (name == "merge${variant}JniLibFolders") dependsOn(nativeTask)
    }
}

dependencies {
    implementation(project(":liquid-glass"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.util)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
