package moe.shizuku.manager.starter

import moe.shizuku.manager.application
import java.io.File

object Starter {
    private val starterFile: File
        get() = File(application.applicationInfo.nativeLibraryDir, "libshizuku.so")

    val userCommand: String
        get() = starterFile.absolutePath

    val adbCommand: String
        get() = "adb shell $userCommand"

    val internalCommand: String
        get() = "$userCommand --apk=${application.applicationInfo.sourceDir}"
}
