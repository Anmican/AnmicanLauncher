import org.anmican.launcher.build.jre

plugins {
    alias(libs.plugins.android.library)
    id("org.anmican.launcher.build.lib-jre")
}

jre(
    tag = "25.0.5.1-android.1",
    assetName = "jre25-android-arm64.tar.zst",
    sha256 = "c6ba4ab5d41fb411c5b66b67fdb2121bc715c5da335ec0134d418be64d00b1de",
)

android {
    namespace = "org.anmican.launcher.jre"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")

        ndk {
            // 与整条技术栈一致：JRE / LWJGL / 原生库都只有 arm64。
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                // OpenJDK 的 libjvm.so 依赖 libc++_shared.so，由 AAR 随包提供。
                arguments += "-DANDROID_STL=c++_shared"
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
}

dependencies {
    // 目录校验与 release 解析都是纯 JVM，可在 PC 上单测：
    // `gradlew :lib-jre:testDebugUnitTest`，不需要设备。
    implementation(libs.commons.compress)
    implementation(libs.xz)
    // The AAR carries Android JNI binaries; host unit tests need the desktop JAR instead.
    implementation(variantOf(libs.zstd.jni) { artifactType("aar") })
    testRuntimeOnly(libs.zstd.jni)
    testImplementation(libs.kotlin.test.junit)
}
