import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.rikka.refine)
}

android {
    namespace = "dev.shizukuhub.agent"
    defaultConfig {
        applicationId = "dev.shizukuhub.agent"
        versionCode = 1
        versionName = "0.1.0"
        multiDexEnabled = false
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    lint {
        checkReleaseBuilds = false
    }
}

val copyDexToAppAssets = { variantName: String ->
    val cap = variantName.replaceFirstChar { it.uppercase() }
    val outDexDir = file("${rootProject.rootDir.path}/app/src/main/assets")
    tasks.named("assemble$cap").configure {
        doLast {
            val apkDir = layout.buildDirectory.dir("outputs/apk/$variantName").get().asFile
            val apk = apkDir.walkTopDown().firstOrNull { it.extension == "apk" }
                ?: error("No APK produced by :remote-agent:$variantName in $apkDir")
            outDexDir.mkdirs()
            val zip = ZipFile(apk)
            zip.use { zf ->
                val dexEntries = zf.entries().asSequence().filter { it.name.endsWith(".dex") }.toList()
                check(dexEntries.size == 1) {
                    "Expected single dex for remote_agent.dex, got ${dexEntries.map { it.name }}"
                }
                val target = File(outDexDir, "remote_agent.dex")
                zf.getInputStream(dexEntries.single()).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                logger.lifecycle("Copied ${dexEntries.single().name} -> ${target.absolutePath} (${target.length()} bytes)")
            }
        }
    }
}

afterEvaluate {
    copyDexToAppAssets("debug")
    copyDexToAppAssets("release")
}

dependencies {
    implementation(project(":privileged-core"))
    implementation(libs.gson)
    compileOnly(libs.hidden.stub)
}
