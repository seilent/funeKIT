import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("funekit.fence")
}

group = "net.seilent.funekit"

android {
    namespace = "net.seilent.funekit.drive"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

tasks.withType<KotlinCompile>().configureEach {
    if (!name.contains("Test")) compilerOptions.moduleName.set("funekit-drive")
}

dependencies {
    api(project(":api"))
    api(project(":kit"))
    api(project(":screens"))
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core:1.18.0")
}
