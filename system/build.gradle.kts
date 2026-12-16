import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The platform as Settings uses it (LOGIKA-1 §1, owner's D13; LOGIKA-2 §1, D16): this module is compiled against
// the framework's headers of the AOSP tree SecondOS is built from (out/soong/.intermediates/frameworks/base/framework/
// android_common/turbine-combined/framework.jar: public, system and hidden API, as AOSP's own system apps compile),
// named in local.properties as `secondos.framework`, as the SDK itself is. No public android.jar here, no reflection:
// every platform call is checked by the compiler. Compile-only: the watch's framework is the real one.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

val framework: String = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}.getProperty("secondos.framework") ?: error("local.properties: secondos.framework (the AOSP build's framework headers, framework.jar) is missing")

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
    compileOnly(files(framework))
}
