// Desktop (Windows) app. All heavy desktop-only dependencies live ONLY here,
// never in :app, so the Android APK size is unaffected.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":shared"))
    implementation(project(":plugin-runtime"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.foundation:foundation:1.10.3")
    implementation("org.jetbrains.compose.ui:ui:1.10.3")
    // libmpv embedding (wid) through JNA; DLL bundled by CI packaging.
    implementation("net.java.dev.jna:jna:5.17.0")
    // Repository JSON (repo.json/plugins.json), same org.json as Android.
    implementation("org.json:json:20250517")
    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.moviro.desktop.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi)
            packageName = "MoviRoDesktop"
            packageVersion = "4.2.1"
            // Same cat launcher icon as Android (mipmap ic_launcher).
            windows { iconFile.set(project.file("icon.ico")) }
            // dex2jar writes the converted jar through the zip file system
            modules(
                "jdk.zipfs",
                // Edge/CDP Cloudflare clearance uses java.net.http.WebSocket.
                "java.net.http",
                // TLS to extension/provider hosts from worker JVMs.
                "jdk.crypto.ec",
            )
        }
    }
}
