import org.anmican.launcher.build.adrenotools
import org.anmican.launcher.build.turnip

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    id("org.anmican.launcher.build.lib-vulkan")
}

// The412Banner/Banners-Turnip 上最后一个 v26.3.0 release
turnip(
    tag = "v26.3.0-20261015-r7",
    assetName = "Turnip-v26.3.0-20261015-r7.zip",
    sha256 = "81bd1b48a3860d0adea164b4c821875bb202046a22d3cde02057fdcae795bd00",
)

// On upgrade, check the fork's linkernsbypass submodule against :lib-linkernsbypass.
adrenotools(
    commit = "990774e4876261e120994380a0bee2821d646281",
    sha256 = "3f3fc4b0cdd24990baf4ffccb78cb3012b65c5f721c0481f055156696059a5a2",
)

android {
    namespace = "org.anmican.vulkan"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")

        ndk {
            // 与整条技术栈一致：驱动 / LWJGL / JRE 都只有 arm64。
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
                cppFlags += listOf("-Wall", "-Wextra")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        prefab = true
    }
}

dependencies {
    api(project(":lib-linkernsbypass"))
    implementation(libs.kotlinx.serialization.json)
}

