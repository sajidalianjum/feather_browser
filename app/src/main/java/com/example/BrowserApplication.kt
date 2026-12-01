package com.example

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Bundle
import android.system.Os
import com.example.browser.DeviceUtils
import com.example.browser.MemoryPressureRelay
import com.example.browser.WebViewTimers
import com.example.media.MediaPlaybackService
import com.example.media.MediaSessionManager
import com.example.privacy.WebViewProfileManager
import java.io.File

class BrowserApplication : Application() {

    /**
     * Number of Feather activities currently started. When it drops to zero the whole
     * browser is in the background; with no music/video playing, page timers are paused
     * until the user returns. Two activities exist (full browser + external link session),
     * so a counter is used instead of a boolean.
     */
    private var startedActivities = 0

    init {
        configureGraphicsEnvironment()
    }

    override fun attachBaseContext(base: android.content.Context?) {
        super.attachBaseContext(base)
        configureGraphicsEnvironment()
    }

    override fun onCreate() {
        super.onCreate()
        configureGraphicsEnvironment()

        // Create the media notification channel at process start so it always exists
        // before MediaPlaybackService promotes itself to foreground. On some devices a
        // foreground-service notification posted against a channel created in the same
        // instant can be dropped; pre-creating removes that race.
        try {
            MediaPlaybackService.createNotificationChannel(this)
        } catch (e: Throwable) {
            android.util.Log.e("BrowserApp", "Failed to pre-create media notification channel", e)
        }

        // Clean up any improperly nested Code Cache inside HTTP Cache that breaks Chromium's SimpleIndexFile
        try {
            val cache = cacheDir
            val legacyWrongCache = File(cache, "WebView/Default/HTTP Cache/Code Cache")
            if (legacyWrongCache.exists()) {
                legacyWrongCache.deleteRecursively()
            }

            // Ensure standard root WebView cache directories exist with proper access permissions
            val defaultHttpCache = File(cache, "WebView/Default/HTTP Cache")
            if (!defaultHttpCache.exists()) {
                defaultHttpCache.mkdirs()
            }
            defaultHttpCache.setReadable(true, false)
            defaultHttpCache.setWritable(true, false)
            defaultHttpCache.setExecutable(true, false)

            val defaultCodeCache = File(cache, "WebView/Default/Code Cache")
            if (!defaultCodeCache.exists()) {
                defaultCodeCache.mkdirs()
            }
            defaultCodeCache.setReadable(true, false)
            defaultCodeCache.setWritable(true, false)
            defaultCodeCache.setExecutable(true, false)
        } catch (e: Throwable) { }

        // Finish profile deletions that WebKit had to defer because a WebView was still
        // alive at the time, and drop any private-session cookies from the last run.
        // Both must happen before the first WebView opens a profile.
        try {
            WebViewProfileManager.processPendingDeletions(this)
            WebViewProfileManager.clearProfileData(this, WebViewProfileManager.PRIVATE_PROFILE_ID)
        } catch (t: Throwable) {
            android.util.Log.w("BrowserApp", "Profile cleanup failed", t)
        }

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                if (startedActivities == 1) {
                    WebViewTimers.resume()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities != 0) return
                // Never pause page timers while a tab owns audio/video playback. A merely
                // paused media session is fine: MediaSessionManager resumes timers before it
                // dispatches a play/toggle command from the notification or lock screen.
                if (!MediaSessionManager.isPlaybackActive() &&
                    MediaSessionManager.playbackOwnerTabId.value == null
                ) {
                    WebViewTimers.pause()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when (level) {
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                MemoryPressureRelay.report(MemoryPressureRelay.LEVEL_LOW)
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE ->
                MemoryPressureRelay.report(MemoryPressureRelay.LEVEL_CRITICAL)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        MemoryPressureRelay.report(MemoryPressureRelay.LEVEL_CRITICAL)
    }

    private fun configureGraphicsEnvironment() {
        // In containerized and virtualized emulator environments, silence Mesa debug logging
        // and direct Mesa to software rendering to prevent rendernode ENOENT errors when /dev/dri is absent.
        try {
            Os.setenv("MESA_DEBUG", "silent", true)
            Os.setenv("MESA_LOG_FILE", "/dev/null", true)

            val hasDri = try {
                val driDir = File("/dev/dri")
                driDir.exists() && (driDir.listFiles()?.isNotEmpty() == true)
            } catch (e: Throwable) {
                false
            }

            if (!hasDri || DeviceUtils.isEmulator) {
                Os.setenv("LIBGL_ALWAYS_SOFTWARE", "1", true)
                Os.setenv("GALLIUM_DRIVER", "llvmpipe", true)
                Os.setenv("MESA_LOADER_DRIVER_OVERRIDE", "swrast", true)
            }
        } catch (e: Throwable) { }
    }
}
