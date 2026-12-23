plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.moviro.app"
    compileSdk = 36

    // Release CI stamps the version from the git tag (v1.0.0 -> 1.0.0).
    // Local builds fall back to the defaults below.
    val appVersionName = (project.findProperty("appVersionName") as String?)?.takeUnless(String::isBlank) ?: "3.21.0"
    val appVersionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 3210099

    defaultConfig {
        applicationId = "com.moviro.app"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    // ---- ABI filtering -----------------------------------------------------
    // Default build is arm64-v8a only (what CI ships). Pass -Pabis=universal
    // for one APK that runs on every ABI, or e.g. -Pabis=arm64-v8a,armeabi-v7a.
    val abiList = (project.findProperty("abis") as String? ?: "arm64-v8a")
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "universal" }

    splits {
        abi {
            isEnable = abiList.isNotEmpty()
            reset()
            include(*abiList.toTypedArray())
            isUniversalApk = false
        }
    }

    // ---- Signing -----------------------------------------------------------
    // Optional: sign with a real keystore from CI secrets (keeps the same
    // signature across releases, so in-place updates work).
    signingConfigs {
        val ksPath = System.getenv("ANDROID_KEYSTORE_PATH")
        if (ksPath != null && file(ksPath).exists()) {
            create("ci") {
                storeFile = file(ksPath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")?.takeUnless(String::isBlank) ?: "moviro"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
                    ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    // These properties are supplied only by the release distribution script.
    val publicDistribution = providers.gradleProperty("publicDistribution").map {
        it.toBooleanStrict()
    }.getOrElse(false)
    val distributionDebug = providers.gradleProperty("distributionDebug").map {
        it.toBooleanStrict()
    }.getOrElse(false)

    buildTypes {
        release {
            buildConfigField("boolean", "ADULT_EXTENSIONS_SUPPORTED", (!publicDistribution).toString())
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed APKs install straight from the workflow artifact. Without a
            // CI keystore this falls back to the debug key, so each fresh
            // runner yields a new signature: uninstall the old build first.
            signingConfig = signingConfigs.findByName("ci")
                ?: signingConfigs.getByName("debug")
        }
        debug {
            buildConfigField("boolean", "ADULT_EXTENSIONS_SUPPORTED", (!publicDistribution).toString())
            applicationIdSuffix = if (distributionDebug) ".debug" else ""
            if (distributionDebug) {
                versionNameSuffix = "-debug"
                manifestPlaceholders["appLabel"] = "@string/app_name_debug"
                // Stable CI signing also lets debug distribution updates preserve data.
                signingConfig = signingConfigs.findByName("ci") ?: signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }



    sourceSets.getByName("androidTest").assets.srcDir("src/test/resources")
    sourceSets.getByName("test").resources.srcDir("src/androidTest/assets")

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/INDEX.LIST"
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("com.github.recloudstream.cloudstream:library:4.8.0")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    val composeBom = platform("androidx.compose:compose-bom:2025.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.5")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Media3 / ExoPlayer
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("androidx.media3:media3-ui-compose:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")

    // Room
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    // Networking / parsing / images
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:5.3.2")
    implementation("com.github.Blatzar:NiceHttp:0.4.18")
    implementation("org.jsoup:jsoup:1.21.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")

    // Splash logo animation (res/raw/moviro_splash_lottie.json). Plays once
    // on cold start; the static launcher icon remains the fallback.
    implementation("com.airbnb.android:lottie-compose:6.7.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    testImplementation("com.squareup.okhttp3:okhttp-tls:5.3.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
