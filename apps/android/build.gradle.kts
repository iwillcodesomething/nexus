// Android Gradle eklentisi Kotlin eklentisiyle aynı sınıf yükleyicide olmalı, bu yüzden kökte yüklenir.
// -Pnexus.jvmOnly=true iken hiç yüklenmez (Google Maven'a erişimi olmayan ortamda çekirdek testleri için).
buildscript {
    val jvmOnly = (project.findProperty("nexus.jvmOnly") as String?) == "true"
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Sürüm gradle/libs.versions.toml'daki "agp" ile aynı tutulur.
        if (!jvmOnly) classpath("com.android.tools.build:gradle:8.11.1")
    }
}

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.wire) apply false
}
