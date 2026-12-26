pluginManagement {
    repositories {
        google()
        mavenLocal()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "8.10.1"
        id("com.android.library") version "8.10.1"
        id("org.jetbrains.kotlin.android") version "2.1.21"
        id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
        id("dev.rikka.tools.refine") version "4.4.0"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenLocal()
        mavenCentral()
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroup("com.github.topjohnwu.libsu")
            }
        }
    }
}

rootProject.name = "ShizukuAdbHub"

// Upstream RikkaApps/Shizuku core modules
include(":server", ":starter", ":shell", ":common")
project(":server").projectDir = file("upstream/server")
project(":starter").projectDir = file("upstream/starter")
project(":shell").projectDir = file("upstream/shell")
project(":common").projectDir = file("upstream/common")

// Upstream RikkaApps/Shizuku-API modules
include(":aidl", ":rish", ":shared", ":api", ":provider", ":server-shared")
project(":aidl").projectDir = file("upstream/api/aidl")
project(":rish").projectDir = file("upstream/api/rish")
project(":shared").projectDir = file("upstream/api/shared")
project(":api").projectDir = file("upstream/api/api")
project(":provider").projectDir = file("upstream/api/provider")
project(":server-shared").projectDir = file("upstream/api/server-shared")

// Shizuku ADB Hub modules
include(":adb-core")
include(":privileged-core")
include(":remote-agent")
include(":app")
