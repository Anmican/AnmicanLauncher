import org.anmican.launcher.build.StageBundledTurnipTask
import org.anmican.launcher.build.stageBundledTurnip

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "org.anmican.launcher.vulkanprobe"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "org.anmican.launcher.vulkanprobe"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(
            stageBundledTurnip(variant.name), StageBundledTurnipTask::outputDir,
        )
    }
}

dependencies {
    implementation(project(":lib-vulkan"))
    testImplementation(libs.junit)
}
