import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The platform's system API (LOGIKA §1, owner's D13): this module is compiled against Android 11's system SDK
// stubs only (no public android.jar), so the system calls Settings makes are checked by the compiler. The stubs
// come from the AOSP tree SecondOS is built from (prebuilts/sdk/30/system/android.jar), named in local.properties
// as `secondos.systemSdk`, as the SDK itself is; they are compile-only: the watch's framework is the real one.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

val systemSdk: String = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}.getProperty("secondos.systemSdk") ?: error("local.properties: secondos.systemSdk (AOSP's prebuilts/sdk/30/system/android.jar) is missing")

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    compileOnly(files(systemSdk))
}
