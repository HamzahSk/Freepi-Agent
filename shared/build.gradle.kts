// Pure Kotlin/JVM shared module: no Android, no external runtime dependencies.
// Keeping it dependency-free is what guarantees the Android APK does not grow
// when :app starts depending on it in a later phase.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    testImplementation("junit:junit:4.13.2")
}
