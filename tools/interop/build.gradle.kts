// Uçtan uca birlikte çalışma testi: Swift nexus-testserver'a karşı Kotlin istemci (Faz 1 Ç-3).
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":core:transport"))
    implementation(libs.bouncycastle.pkix)
}

application {
    mainClass.set("io.github.iwillcodesomething.nexus.tools.InteropKt")
}
