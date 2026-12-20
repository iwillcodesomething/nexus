// Protobuf sınıfları her derlemede packages/protocol'den Wire ile üretilir.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.wire)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

wire {
    sourcePath {
        srcDir(rootProject.file("../../packages/protocol/proto"))
    }
    kotlin {}
}

dependencies {
    api(libs.wire.runtime)
}
