import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("funekit.syntax")
    id("funekit.fence")
}

group = "net.seilent.funekit"

android {
    namespace = "net.seilent.funekit"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
    }

    sourceSets {
        getByName("main") {
            kotlin.directories += "src/common/kotlin"
        }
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
    if (!name.contains("Test")) compilerOptions.moduleName.set("funekit-kit")
}

funekitSyntax {
    repo.set(layout.projectDirectory.dir(".."))
    roots.set(listOf("kit/src/main/kotlin", "kit/src/common/kotlin"))
    rootKeys.set(true)
    literals.set(layout.projectDirectory.file("literals.txt"))
    fallbacks.set(layout.projectDirectory.file("fallbacks.txt"))
}

dependencies {
    api(project(":tokens"))
    implementation(project(":core"))
    implementation("org.jetbrains.kotlinx:atomicfu:0.33.0")
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core:1.18.0")
    implementation("androidx.window:window:1.5.1")
    implementation("org.hipparchus:hipparchus-core:4.1")
    implementation("org.apache.commons:commons-rng-client-api:1.7")
    add("funePsi", "org.jetbrains.kotlin:kotlin-compiler-embeddable:2.4.10")
}
