plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// libs/media3-decoder-ffmpeg-audio.aar is built by tools/wsl-build.sh (alac flac opus vorbis); see README.
android {
    namespace = "com.kinotvapp.codec.audio"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kinotvapp.codec.audio"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // Release keystore lives outside the repo; override with -P or env vars.
    fun conf(name: String, def: String) =
        (findProperty(name) as String?) ?: System.getenv(name) ?: def
    val home = System.getProperty("user.home")
    val ksFile = file(conf("KINO_PLUGINS_KEYSTORE", "$home/.config/kino/kino-plugins-release.jks"))
    val passFile = file(conf("KINO_PLUGINS_KEYSTORE_PASS_FILE", "$home/.config/kino/kino-plugins-keystore.pass"))
    signingConfigs {
        create("release") {
            if (ksFile.exists() && passFile.exists()) {
                val pass = passFile.readText().trim()
                storeFile = ksFile
                storePassword = pass
                keyAlias = "kino-plugins"
                keyPassword = pass
            }
        }
    }
    buildTypes {
        release { signingConfig = signingConfigs.getByName("release") }
    }
    gradle.taskGraph.whenReady {
        if (allTasks.any { it.name.contains("Release") } && !(ksFile.exists() && passFile.exists())) {
            throw GradleException("Release signing files missing: keystore=$ksFile, password file=$passFile. " +
                "Set KINO_PLUGINS_KEYSTORE / KINO_PLUGINS_KEYSTORE_PASS_FILE. Refusing to fall back to debug signing.")
        }
    }

    // Kino external codec contract (Apache-2.0), copied verbatim from Kino's codec-contract/.
    sourceSets["main"].aidl.srcDir("../contract/aidl")
    sourceSets["main"].java.srcDir("../contract/kotlin")
    buildFeatures { aidl = true }
}

dependencies {
    implementation(files("libs/media3-decoder-ffmpeg-audio.aar"))
    implementation("androidx.media3:media3-decoder:1.11.1")
    implementation("androidx.media3:media3-common:1.11.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.media3:media3-extractor:1.11.1")
}
