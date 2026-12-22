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
        register("signing") {
            id = "org.anmican.launcher.build.signing"
            implementationClass = "org.anmican.launcher.build.SigningPlugin"
        }
        register("libVulkan") {
            id = "org.anmican.launcher.build.lib-vulkan"
            implementationClass = "org.anmican.launcher.build.LibVulkanPlugin"
        }
        register("libLinkernsbypass") {
            id = "org.anmican.launcher.build.lib-linkernsbypass"
            implementationClass = "org.anmican.launcher.build.LibLinkernsbypassPlugin"
        }
        register("gameBridge") {
            id = "org.anmican.launcher.build.game-bridge"
            implementationClass = "org.anmican.launcher.build.GameBridgePlugin"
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
