package org.twonote.twonote

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.twonote.api.initAndroidEnv
import org.twonote.twonote.intents.installAndroidBrowserIntentLauncher
import org.twonote.twonote.intents.onAndroidBrowserIntentRedirect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()

        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        super.onCreate(savedInstanceState)

        logIncomingIntent("onCreate", intent)

        initAndroidEnv(this)
        installAndroidBrowserIntentLauncher(this)
        intent?.dataString?.let(::onAndroidBrowserIntentRedirect)

        setContent {
            App()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            WindowCompat
                .getInsetsController(window, window.decorView)
                .hide(WindowInsetsCompat.Type.navigationBars())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        logIncomingIntent("onNewIntent", intent)
        intent.dataString?.let(::onAndroidBrowserIntentRedirect)
    }

    private fun logIncomingIntent(source: String, intent: Intent?) {
        val action = intent?.action
        val data = intent?.dataString
        Log.d("BROWSER_INTENT", "$source action=$action data=$data")
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}