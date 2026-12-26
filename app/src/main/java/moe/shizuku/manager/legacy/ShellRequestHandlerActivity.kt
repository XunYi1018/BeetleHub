package moe.shizuku.manager.legacy

import android.os.Bundle
import androidx.activity.ComponentActivity
import moe.shizuku.manager.shell.ShellBinderRequestHandler

class ShellRequestHandlerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShellBinderRequestHandler.handleRequest(this, intent)
        finish()
    }
}
