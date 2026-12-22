import org.anmican.launcher.build.jnaNatives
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
        noCompress += listOf("zst", "xz", "zip")
    }
}

// SDL Java glue and its native Android library are built into the Activity.
val sdlVersion = "3.4.22"
sdl(
    tag = "release-$sdlVersion",
    assetName = "SDL3-devel-$sdlVersion-android.zip",
    sha256 = "803fe14168ce74c638b16a1188d845e893cc52f934795af4cd934861907c3907",
)
lwjglNatives(
    tag = "3.4.3-android.5",
    assetName = "lwjgl-3.4.3-android-arm64.zip",
    sha256 = "ecbba3653cec21218cca82ce4e9ff777af31ee20b8427f5cda6fcd6eeaca2313",
)
jnaNatives(
    tag = "5.19.1-android.1",
    assetName = "jna-5.19.1-android-arm64.zip",
    sha256 = "7990048cbef1b4c31a998e0fdd4944062f605826e63b253bdb127201da63eb2a",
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

// Existing diagnostic assertions use Chinese. LanguageTest also exercises English and fallback.
tasks.withType<Test>().configureEach {
    inputs.files("src/main/res", "../lib-jre/src/main/res", "../lib-vulkan/src/main/res")
        .withPropertyName("testStringResources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("user.language", "zh")
    systemProperty("user.country", "CN")
}
