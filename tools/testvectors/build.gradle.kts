// Test vektörü üreticisi. Bir kez çalıştırılır, çıktısı packages/protocol/testvectors'a işlenir.
// Çalıştırma: cd apps/android && ./gradlew -Pnexus.jvmOnly=true :tools:testvectors:run
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":core:transport"))
}

application {
    mainClass.set("io.github.iwillcodesomething.nexus.tools.TestVectorsKt")
}

tasks.named<JavaExec>("run") {
    args(rootProject.file("../../packages/protocol/testvectors").absolutePath)
}
