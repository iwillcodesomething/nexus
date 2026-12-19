// Kimlik, parmak izi, eşleşme kriptografisi ve TLS güven yönetimi. Saf JVM; Android'de de aynen çalışır.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(project(":core:protocol"))
    testImplementation(kotlin("test"))
    testImplementation(libs.serialization.json)
    testImplementation(libs.bouncycastle.pkix)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("nexus.testvectors", rootProject.file("../../packages/protocol/testvectors").absolutePath)
}
