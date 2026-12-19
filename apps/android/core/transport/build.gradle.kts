// Çerçeveleme, TLS bağlantısı, oturum (Hello, heartbeat), eşleşme akışları ve yeniden bağlanma. Saf JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(project(":core:protocol"))
    api(project(":core:security"))
    api(libs.coroutines.core)
    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.test)
    testImplementation(libs.serialization.json)
    testImplementation(libs.bouncycastle.pkix)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("nexus.testvectors", rootProject.file("../../packages/protocol/testvectors").absolutePath)
}
