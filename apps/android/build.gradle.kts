// Android Gradle eklentisi burada bildirilmez; yalnızca :app modülü kullanır.
// Böylece -Pnexus.jvmOnly=true iken Google Maven'a hiç gidilmez.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.wire) apply false
}
