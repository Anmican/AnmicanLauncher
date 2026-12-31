import org.anmican.launcher.build.glfw
import org.anmican.launcher.build.lwjglNatives
import org.anmican.launcher.build.sdl

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    id("org.anmican.launcher.build.app")
    id("org.anmican.launcher.build.game-bridge")
}

gameBridge {
    assetDirectory.set("bridge")
}

android {
    namespace = "org.anmican.launcher"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "org.anmican.launcher"
        minSdk = 30
        targetSdk = 37
        versionCode = 3
        versionName = "0.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 只支持 arm64
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
                cppFlags += listOf("-Wall", "-Wextra")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        create("dev") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            applicationIdSuffix = ".dev"
        }
        release {
            optimization {
                enable = true
            }
        }
    }

    compileOptions {
        // 包含 java.nio.file 与 Stream.toList 的低版本 Android 实现。
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        buildConfig = true
        compose = true
        prefab = true
    }

    androidResources {
        noCompress += listOf("zst", "xz", "zip", "so")
    }
}

// SDL Java glue and its native Android library are built into the Activity.
val sdlVersion = "3.4.22"
sdl(
    tag = "release-$sdlVersion",
    assetName = "SDL3-devel-$sdlVersion-android.zip",
    sha256 = "803fe14168ce74c638b16a1188d845e893cc52f934795af4cd934861907c3907",
)
glfw(
    tag = "3.5.1-android.1",
    assetName = "glfw-3.5.1-android-arm64.zip",
    sha256 = "52153df133de2d88715359706334c686cfaaa2ffee25f4878a11a1bee2e25450",
)
lwjglNatives(
    tag = "2026.12.30",
    assetName = "lwjgl-android-arm64.zip",
    sha256 = "6f56799dd3f48b9df07c9e48201c820027498f38a76bab55bd9fe04219b66e89",
)

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    implementation(project(":lib-jre"))
    implementation(project(":lib-linkernsbypass"))
    implementation(project(":lib-overlay"))
    implementation(project(":lib-vulkan"))

    // 由 Compose BOM 统一管理版本。
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // 其他 AndroidX 库单独管理版本。
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.xz)

    testImplementation(libs.commons.compress)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.zstd.jni)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}
