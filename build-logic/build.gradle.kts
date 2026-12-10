plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradle.api)
    implementation(libs.commons.compress)
    testImplementation(libs.junit)
}

gradlePlugin {
    plugins {
        register("distribution") {
            id = "org.anmican.launcher.build.distribution"
            implementationClass = "org.anmican.launcher.build.DistributionPlugin"
        }
        register("releaseSigning") {
            id = "org.anmican.launcher.build.release-signing"
            implementationClass = "org.anmican.launcher.build.ReleaseSigningPlugin"
        }
        register("libVulkan") {
            id = "org.anmican.launcher.build.lib-vulkan"
            implementationClass = "org.anmican.launcher.build.LibVulkanPlugin"
        }
        register("libLinkernsbypass") {
            id = "org.anmican.launcher.build.lib-linkernsbypass"
            implementationClass = "org.anmican.launcher.build.LibLinkernsbypassPlugin"
        }
        register("app") {
            id = "org.anmican.launcher.build.app"
            implementationClass = "org.anmican.launcher.build.AppPlugin"
        }
        register("libJre") {
            id = "org.anmican.launcher.build.lib-jre"
            implementationClass = "org.anmican.launcher.build.LibJrePlugin"
        }
    }
}
