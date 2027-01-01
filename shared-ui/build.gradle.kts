plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Original RikkaHub relies on Material 3 Expressive APIs for its theme and controls.
kotlin.compilerOptions {
    optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
}

kotlin {
    androidLibrary {
        namespace = "me.rerere.rikkahub.shared.ui"
        compileSdk = 37
        minSdk = 26
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        }
    }

    iosArm64 {
        binaries.framework {
            baseName = "RikkaHubSharedUI"
            isStatic = true
            export(project(":shared-core"))
        }
    }
    iosSimulatorArm64 {
        binaries.framework {
            baseName = "RikkaHubSharedUI"
            isStatic = true
            export(project(":shared-core"))
        }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        commonMain.dependencies {
            api(project(":shared-core"))
            implementation(libs.kotlinx.datetime)
            implementation(compose.runtime)
            implementation(compose.animation)
            implementation(compose.foundation)
            implementation(libs.coil.compose)
            implementation("io.coil-kt.coil3:coil-network-ktor3:${libs.versions.coil.get()}")
            // Use CMP's KMP publication; AndroidX's direct 1.5.0 coordinate has only an Android variant.
            implementation(libs.compose.material3)
            implementation(compose.ui)
            // BetterText is Android-only; use its verified Compose Multiplatform counterpart here.
            implementation("com.mikepenz:multiplatform-markdown-renderer:0.43.0")
            implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.43.0")
            implementation("com.mikepenz:multiplatform-markdown-renderer-code:0.43.0")
            implementation("org.jetbrains:markdown:0.7.5")
            implementation("ru.wertik.orcex:orcex-core:0.5.0")
            implementation("ru.wertik.orcex:orcex-layout:0.5.0")
            implementation("ru.wertik.orcex:orcex-render-compose:0.5.0")
        }
    }
}
