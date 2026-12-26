// Desktop-only extension runtime. Never depended on by :app, so nothing here
// (dex2jar, CloudStream JVM library, Android stubs) enters the Android APK.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    // Same upstream CloudStream library as :app; Gradle resolves its JVM
    // variant here and the Android variant in :app, so the extension API
    // surface (MainAPI, SearchResponse, app/http, extractors) is identical.
    implementation("com.github.recloudstream.cloudstream:library:4.8.0")
    // Dalvik -> JVM bytecode conversion (Apache-2.0).
    implementation("de.femtopedia.dex2jar:dex-translator:2.4.38")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.json:json:20250517")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
}
