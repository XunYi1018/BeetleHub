import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.rikka.refine)
}

android {
    namespace = "moe.shizuku.manager"
    defaultConfig {
        applicationId = "moe.shizuku.privileged.api"
        versionCode = rootProject.extra["versionCode"] as Int
        versionName = rootProject.extra["versionName"] as String
        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=none")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        prefab = true
    }

    val keystorePropsFile = rootProject.file(providers.environmentVariable("BEETLE_SIGNING_FILE").orElse("keystore.properties").get())
    val hasReleaseKeystore = keystorePropsFile.isFile
    val allowUnsignedRelease = providers.gradleProperty("beetlehub.allowUnsignedRelease")
        .map { it.equals("true", ignoreCase = true) }
        .getOrElse(false)
    val releaseRequested = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
    val keystoreProps = Properties().apply {
        if (hasReleaseKeystore) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }

    fun requireKeystoreProp(key: String): String {
        val value = keystoreProps.getProperty(key)?.trim()
        if (value.isNullOrEmpty()) {
            throw GradleException("keystore.properties 缺少或为空字段: $key")
        }
        return value
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                val rawPath = requireKeystoreProp("storeFile")
                val resolvedStore = File(rawPath).let { if (it.isAbsolute) it else keystorePropsFile.parentFile.resolve(rawPath) }
                if (!resolvedStore.isFile) {
                    throw GradleException("keystore.properties 指定的 storeFile 不存在: ${resolvedStore.absolutePath}")
                }
                storeFile = resolvedStore
                storePassword = requireKeystoreProp("storePassword")
                keyAlias = requireKeystoreProp("keyAlias")
                keyPassword = requireKeystoreProp("keyPassword")
            }
        } else if (releaseRequested && !allowUnsignedRelease) {
            throw GradleException(
                "未找到根目录 keystore.properties；请配置签名文件，或显式传入 -Pbeetlehub.allowUnsignedRelease=true"
            )
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/jni/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            // 必须设为 true，使 libshizuku.so 解压至 nativeLibraryDir 供 ADB / Root 执行
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            )
        }
    }

    sourceSets {
        getByName("debug") {
            assets.srcDir(layout.buildDirectory.dir("generated/remoteAgentAssets/debug"))
        }
        getByName("release") {
            assets.srcDir(layout.buildDirectory.dir("generated/remoteAgentAssets/release"))
        }
    }

    lint {
        checkReleaseBuilds = true
        abortOnError = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

afterEvaluate {
    tasks.named("preDebugBuild").configure {
        dependsOn(":shell:assembleDebug", ":remote-agent:exportDebugRemoteAgentDex")
    }
    tasks.named("preReleaseBuild").configure {
        dependsOn(":shell:assembleRelease", ":remote-agent:exportReleaseRemoteAgentDex")
    }
}

dependencies {
    // Upstream Shizuku core
    implementation(project(":server"))
    implementation(project(":rish"))
    implementation(project(":starter"))
    implementation(project(":api"))
    implementation(project(":provider"))

    // Shizuku ADB Hub modules
    implementation(project(":adb-core"))
    implementation(project(":privileged-core"))

    // Hidden API & Refine
    implementation(libs.hidden.compat)
    compileOnly(libs.hidden.stub)
    implementation(libs.refine.runtime)
    implementation(libs.hiddenapibypass)

    // Native prefab deps required by libshizuku.so & libadb.so
    implementation(libs.boringssl)
    implementation(libs.libcxx)

    // Root shell
    implementation(libs.libsu.core)

    // Coroutines & JSON
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)

    // AndroidX & Jetpack Compose Material 3
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
