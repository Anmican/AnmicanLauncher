import org.anmican.launcher.build.LinkernsbypassLayout
import org.anmican.launcher.build.StageNativeLicenseTask
import org.anmican.launcher.build.linkernsbypass

plugins {
    alias(libs.plugins.android.library)
    id("org.anmican.launcher.build.lib-linkernsbypass")
}

linkernsbypass(
    commit = "aa3975893d83ef1bc84c321ec60c65fbf1287887",
    sha256 = "da1128c8aa771c4d24766b53a47822d0717baa5c536ca8491220402942b80638",
)

android {
    namespace = "org.anmican.launcher.linkernsbypass"
    compileSdk { version = release(37) }

    defaultConfig {
        minSdk = 29
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                val sources = layout.buildDirectory.dir(LinkernsbypassLayout.SOURCES).get().asFile
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DLINKERNSBYPASS_ROOT=${sources.invariantSeparatorsPath}"
                )
            }
        }
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    buildFeatures { prefabPublishing = true }
    prefab {
        create("linkernsbypass") {
            headers = layout.buildDirectory.dir(LinkernsbypassLayout.PREFAB_HEADERS)
                .get().asFile.absolutePath
        }
    }
}

val stageLicense = tasks.named<StageNativeLicenseTask>("stageLinkernsbypassLicense")
androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(
            stageLicense,
            StageNativeLicenseTask::outputDir
        )
    }
}
