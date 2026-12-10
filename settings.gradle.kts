pluginManagement {
    includeBuild("build-logic")

    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AnmicanLauncher"

// 启动器本体：下载器、MC 协议层、界面、:game 进程
include(":app")

// 正式安装前的独立 Vulkan 环境检测工具
include(":vulkanprobe")

// Vulkan 驱动库：检测驱动Vulkan能力、加载Vulkan
include(":lib-vulkan")
include(":lib-linkernsbypass")

// JRE 库
include(":lib-jre")

// 游戏叠加层：独立控件包框架与基岩风虚拟操控 UI
include(":lib-overlay")
