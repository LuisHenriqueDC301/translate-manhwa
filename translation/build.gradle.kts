import mihon.gradle.Config

plugins {
    alias(mihonx.plugins.android.library)
    alias(mihonx.plugins.spotless)

    alias(libs.plugins.metro)
}

android {
    namespace = "mihon.translation"

    sourceSets {
        getByName("main") {
            if (Config.includeMlKit) {
                kotlin.directories.add("src/mlkit/kotlin")
            } else {
                kotlin.directories.add("src/nomlkit/kotlin")
            }
        }
    }
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.domain)

    implementation(libs.androidx.core)
    implementation(libs.anthropic.java)
    implementation(libs.metro.runtime)
    implementation(libs.bundles.kotlinx.coroutines)
    implementation(libs.onnxruntime.android)

    if (Config.includeMlKit) {
        implementation(libs.mlkit.textRecognition.korean)
        implementation(libs.mlkit.textRecognition.latin)
        implementation(libs.kotlinx.coroutines.playServices)
    }

    testImplementation(libs.bundles.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
