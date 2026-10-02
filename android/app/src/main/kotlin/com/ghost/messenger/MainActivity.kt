package com.ghost.messenger

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    companion object {
        /** Where the page's last route is kept between activity instances. */
        private const val PREFS = "ghost-messenger"
        private const val ROUTE = "route"
    }

    private var view: WebView? = null
    private var bound = false
    private var port = 0

    /** The bound service, so the activity can tell it when it is on screen. */
    private var service: P2PService? = null
    private var uiVisible = false

    /** Set while the app is being left, so its screen is not remembered on the way out. */
    private var leaving = false

    // File related:
    private var mFilePathCallback: ValueCallback<Array<Uri>>? = null
    private val REQUEST_CODE_FILE_PICKER = 101
    private val REQUEST_CODE_NOTIFICATIONS = 102

    /** The node lives in the service; the activity only waits for its port. */
    private val nodeConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = (binder as? P2PService.LocalBinder)?.service ?: return
            this@MainActivity.service = service
            // A message that arrives while the UI is being built is not worth a
            // notification; the activity is about to show it anyway.
            service.setUiVisible(uiVisible)
            service.observePort { nodePort -> runOnUiThread { onNodePort(nodePort) } }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            this@MainActivity.service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d("GHOST", "MainActivity onCreate started")

        // A restart hands the app a notice to come back through; being here means
        // it is back, so the notice has done its job.
        NotificationManagerCompat.from(this).cancel(GhostNotifications.RESTART_ID)

        askForNotificationPermission()
        setupWebView()
        setupBackHandling()

        // 1. Start the background service, which owns the node. Nothing here
        // touches the core: the service has to reach startForeground() in a few
        // seconds, and a node boot (storage, migrations, DHT) does not fit in it.
        val serviceIntent = Intent(this, P2PService::class.java)
        try {
            startForegroundService(serviceIntent)
        } catch (e: Exception) {
            Log.e("GHOST", "cannot start the node service", e)
        }
        bound = bindService(serviceIntent, nodeConnection, Context.BIND_AUTO_CREATE)
    }

    /** The WebView is the whole UI, so its lifecycle is the app's lifecycle. */
    private fun setupWebView() {
        view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // Required for FormData & fetch

            // Only the loopback page is loaded here; every other link goes to
            // the browser. The bridge is how the front-end asks to leave.
            addJavascriptInterface(Bridge(), "GhostAndroid")

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false

                    if (isNodePage(uri)) return false

                    // A foreign frame has no business here either, and the links the
                    // user taps are in the main frame.
                    if (request?.isForMainFrame == false) {
                        Log.w("GHOST", "blocked a subframe navigation to $uri")
                        return true
                    }

                    openOutside(uri)
                    return true
                }
            }

            // Configure WebChromeClient for processing file pick:
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    // Reset previous one callback if it hang:
                    mFilePathCallback?.onReceiveValue(null)
                    mFilePathCallback = filePathCallback

                    val pickerIntent = fileChooserParams?.createIntent()
                    try {
                        startActivityForResult(pickerIntent!!, REQUEST_CODE_FILE_PICKER)
                    } catch (e: ActivityNotFoundException) {
                        mFilePathCallback = null
                        Log.e("GHOST", "File picker not found", e)
                        return false
                    }
                    return true
                }
            }
        }
        setContentView(view!!)
    }

    /**
     * Whether [uri] is the page the messenger node serves. That page is the only
     * document this WebView may load: the whole front-end lives there, and the
     * bridge is injected into every frame, so a foreign page would run with
     * `window.GhostAndroid` in reach. The parsed host decides, not the string —
     * `http://127.0.0.1@evil.com` and `http://127.0.0.1.evil.com` both pass a
     * prefix check while they load another host — and the port is pinned, because
     * any app on this device can listen on loopback, not just the node.
     */
    private fun isNodePage(uri: Uri): Boolean =
        uri.scheme == "http" &&
            (uri.host == "127.0.0.1" || uri.host == "localhost") &&
            (port == 0 || uri.port == port)

    /** Hands a link to the system, so the app itself never renders a foreign page. */
    private fun openOutside(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            Log.e("GHOST", "cannot open the link: $uri", e)
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val webView = view
                if (webView != null && webView.canGoBack()) {
                    webView.goBack()
                    return
                }
                showExitDialog()
            }
        })
    }

    private fun onNodePort(nodePort: Int) {
        if (nodePort <= 0) {
            Log.e("GHOST", "node reported port $nodePort")
            AlertDialog.Builder(this)
                .setTitle("Ghost Messenger")
                .setMessage("The node did not start. Restart the app?")
                .setPositiveButton("Restart") { _, _ -> exitApp(restart = true) }
                .setNegativeButton("Close", null)
                .show()
            return
        }
        if (port == nodePort) return

        port = nodePort
        val screen = savedRoute()
        Log.d("GHOST", "node is listening on $nodePort, opening ${screen.ifEmpty { "the boot screen" }}")
        view?.loadUrl("http://127.0.0.1:$nodePort$screen")
    }

    /**
     * The screen the page is on lives in its URL fragment (`#chat/<peer>`), and
     * the WebView is rebuilt from scratch whenever the activity is: remember the
     * fragment, so the page comes back to the screen the user left when the task
     * was swiped away and the process is still running behind it.
     *
     * Leaving the app is not that: [exitApp] forgets the screen, and the
     * `leaving` flag keeps this from writing it back on the way out.
     */
    private fun rememberRoute() {
        if (leaving) return

        val fragment = view?.url?.let { Uri.parse(it).encodedFragment } ?: return
        if (fragment == getSharedPreferences(PREFS, MODE_PRIVATE).getString(ROUTE, "")) return

        Log.d("GHOST", "remembering the screen #$fragment")
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(ROUTE, fragment).apply()
    }

    /** The remembered route as the `#fragment` to load the node's page with. */
    private fun savedRoute(): String {
        val fragment = getSharedPreferences(PREFS, MODE_PRIVATE).getString(ROUTE, "").orEmpty()
        return if (fragment.isEmpty()) "" else "#$fragment"
    }

    /** What every messenger asks before it disappears: exit, restart or stay. */
    private fun showExitDialog() {
        AlertDialog.Builder(this)
            .setTitle("Ghost Messenger")
            .setMessage("The node stops and messages stop arriving until the app runs again.")
            .setPositiveButton("Exit") { _, _ -> exitApp(restart = false) }
            .setNeutralButton("Restart") { _, _ -> exitApp(restart = true) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Leaves for real. The service stops the node and kills the process (see
     * [P2PService.shutdown]) because the core cannot be restarted in a live
     * process; a restart is therefore a cold start, handed over to the user.
     *
     * The screen does not outlive the app: whatever the page is on is forgotten
     * here, so the next launch is a first launch — the boot console, the welcome
     * glow, the roster — and not a return to where the app was left. Swiping the
     * task away is the other thing altogether: that is a pause, and the screen is
     * kept for it.
     */
    private fun exitApp(restart: Boolean) {
        Log.d("GHOST", "leaving the app, restart=$restart")

        // `rememberRoute` runs on the way out too, and it must not put the screen
        // back after this.
        leaving = true
        forgetRoute()

        if (restart) handOverRestart()
        stopService(Intent(this, P2PService::class.java))
        finishAndRemoveTask()
    }

    /** Leaving the app is not a pause: the screen is not worth coming back to. */
    private fun forgetRoute() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(ROUTE).apply()
    }

    /**
     * A restart cannot be silent. Since Android 14 an app cannot start an
     * activity from the background unless the trigger is allowed — a visible
     * window, the launcher, or a system-sent PendingIntent — and an alarm is not
     * on that list, so the process ends here and the restart is completed by the
     * tap on the notice left in the shade.
     *
     * The alarm below is a best-effort fast path for devices that still allow it:
     * when it lands, the app comes back on its own and [onCreate] clears the
     * notice; when it does not, the notice is the way back.
     */
    private fun handOverRestart() {
        GhostNotifications.ensureChannels(this)
        NotificationManagerCompat.from(this)
            .notify(GhostNotifications.RESTART_ID, GhostNotifications.restart(this))
        scheduleRestart()
    }

    private fun scheduleRestart() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Inexact on purpose: exact alarms need SCHEDULE_EXACT_ALARM on Android
        // 12+, and a restart does not have to be accurate to the millisecond.
        alarm.set(AlarmManager.RTC, System.currentTimeMillis() + 500, pending)
    }

    /**
     * Front-end hook: `GhostAndroid.confirmExit()`, the quit button in the client
     * header. It opens the dialog the Back gesture ends with: the button is a
     * shortcut to that prompt, not a second way out of the app.
     */
    private inner class Bridge {
        @JavascriptInterface
        fun confirmExit() {
            runOnUiThread { showExitDialog() }
        }
    }

    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
        if (granted == PackageManager.PERMISSION_GRANTED) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_CODE_NOTIFICATIONS
        )
    }

    override fun onResume() {
        super.onResume()
        uiVisible = true
        service?.setUiVisible(true)
        view?.onResume()
    }

    override fun onPause() {
        // The node keeps running in the service; the page does not need to burn
        // battery on timers while it is not drawn. The service has to know, so it
        // announces the messages that arrive from now on.
        uiVisible = false
        service?.setUiVisible(false)
        rememberRoute()
        view?.onPause()
        super.onPause()
    }

    // Processing file pick
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_CODE_FILE_PICKER) {
            if (mFilePathCallback == null) return

            // Parse results and send back it to WebView (js handler)
            val results = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            mFilePathCallback?.onReceiveValue(results)
            mFilePathCallback = null
        }
    }

    // Clean up
    override fun onDestroy() {
        // The service outlives the task now, so the callback into this dying
        // activity goes before it does.
        service?.clearPortListener()
        if (bound) {
            unbindService(nodeConnection)
            bound = false
        }
        service = null
        view?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        view = null
        super.onDestroy()
    }
}
