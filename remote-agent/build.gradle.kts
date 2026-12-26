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

val registerExportDexTask = { variantName: String ->
    val cap = variantName.replaceFirstChar { it.uppercase() }
    val apkDirProvider = layout.buildDirectory.dir("outputs/apk/$variantName")
    val outDexFile = rootProject.file("app/build/generated/remoteAgentAssets/$variantName/remote_agent.dex")
    tasks.register("export${cap}RemoteAgentDex") {
        dependsOn("assemble$cap")
        inputs.dir(apkDirProvider)
        outputs.file(outDexFile)
        doLast {
            val apkDir = apkDirProvider.get().asFile
            val apk = apkDir.walkTopDown().firstOrNull { it.extension == "apk" }
                ?: error("No APK produced by :remote-agent:$variantName in $apkDir")
            outDexFile.parentFile.mkdirs()
            ZipFile(apk).use { zf ->
                val dexEntries = zf.entries().asSequence().filter { it.name.endsWith(".dex") }.toList()
                check(dexEntries.size == 1) {
                    "Expected single dex for remote_agent.dex, got ${dexEntries.map { it.name }}"
                }
                zf.getInputStream(dexEntries.single()).use { input ->
                    outDexFile.outputStream().use { output -> input.copyTo(output) }
                }
                logger.lifecycle("Exported ${dexEntries.single().name} -> ${outDexFile.absolutePath} (${outDexFile.length()} bytes)")
            }
        }
    }
}

afterEvaluate {
    registerExportDexTask("debug")
    registerExportDexTask("release")
}

dependencies {
    implementation(project(":privileged-core"))
    implementation(libs.gson)
    compileOnly(libs.hidden.stub)
}
