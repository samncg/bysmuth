package app.bysmuth

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()
    private val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    private var allowed by mutableStateOf(false)
    private var refused by mutableStateOf(false)

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        refused = !yes && !shouldShowRequestPermissionRationale(permission)
        check()
    }

    private fun check() {
        allowed = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        if (allowed) model.allowMusic()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        check()
        setContent {
            val look by model.look.collectAsStateWithLifecycle()
            val dark = when (look) { Look.Auto -> isSystemInDarkTheme(); Look.Light -> false; Look.Dark -> true }
            CompositionLocalProvider(LocalPalette provides Palette(dark)) {
                if (allowed) Player(model, window) else Welcome(refused) {
                    if (refused) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) else ask.launch(permission)
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) model.trim()
    }

    override fun onResume() {
        super.onResume()
        check()                 // the permission may have been changed in Settings
    }
}

@Composable
private fun Welcome(refused: Boolean, onAllow: () -> Unit) {
    val c = LocalPalette.current
    Box(Modifier.fillMaxSize().background(c.background).safeDrawingPadding().padding(28.dp)) {
        Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Play the music on this device", Type.page, lines = 3)
            Label(
                if (refused) "Android won't show the question again. Open Settings, choose Permissions, then allow music and audio."
                else "Bysmuth needs permission to find your songs. They stay on this device.",
                Type.body, color = c.soft, lines = 6,
            )
            Spacer(Modifier.height(14.dp))
            Box(Modifier.press(onClick = onAllow).clip(Shapes.button).background(c.accent).padding(horizontal = 26.dp, vertical = 15.dp)) {
                Label(if (refused) "Open Settings" else "Allow access to music", Type.button, color = if (c.dark) Color.Black else Color.White)
            }
        }
    }
}
