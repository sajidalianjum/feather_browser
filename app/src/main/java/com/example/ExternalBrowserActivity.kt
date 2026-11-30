package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.BrowserViewModel
import com.example.media.BrowserPlaybackState
import com.example.media.MediaSessionManager
import com.example.ui.CompactBrowserScreen
import com.example.ui.theme.MyApplicationTheme

/**
 * Compact, custom-tabs-style browser used when another app opens a link with
 * Feather as the default browser. It owns a separate document task so closing
 * it returns to the calling app instead of the full browser.
 */
class ExternalBrowserActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels(
        factoryProducer = { BrowserViewModel.factory(application, isExternalSession = true) }
    )

    private var notificationPermissionRequested = false
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Notification is posted only when media actually starts playing.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val useMaterialYou by viewModel.useMaterialYou.collectAsStateWithLifecycle()
            val isPrivateMode by viewModel.isPrivateMode.collectAsStateWithLifecycle()
            val playbackState by MediaSessionManager.playbackState.collectAsStateWithLifecycle()

            LaunchedEffect(playbackState) {
                if (playbackState == BrowserPlaybackState.PLAYING ||
                    playbackState == BrowserPlaybackState.BUFFERING
                ) {
                    requestNotificationPermissionIfNeeded()
                }
            }

            MyApplicationTheme(
                themeMode = themeMode,
                useMaterialYou = useMaterialYou,
                isPrivateMode = isPrivateMode
            ) {
                CompactBrowserScreen(
                    viewModel = viewModel,
                    onClose = { closeCompact() },
                    onOpenFullBrowser = { url -> openFullBrowser(url) },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.dataString
        if (data.isNullOrBlank()) return
        viewModel.startExternalSession(data)
        // Prevent a configuration change or a later re-read from replaying the link.
        intent.data = null
    }

    private fun closeCompact() {
        viewModel.closeExternalSession()
        finish()
    }

    private fun openFullBrowser(url: String) {
        val fullIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            if (url.isNotBlank() && url != "about:blank") {
                data = Uri.parse(url)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startActivity(fullIntent)
        } catch (_: Exception) {
            // Still close the compact tab; the user can launch the browser manually.
        }
        closeCompact()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !notificationPermissionRequested &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionRequested = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
