package com.ghost.messenger

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import androidx.appcompat.app.AppCompatActivity
import ghost.Ghost

class MainActivity : AppCompatActivity() {
    private var view: WebView? = null

    // File related:
    private var mFilePathCallback: ValueCallback<Array<Uri>>? = null
    private val REQUEST_CODE_FILE_PICKER = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d("GHOST", "MainActivity onCreate started")

        // Allow multicast mDNS (Discovery)
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifiManager.createMulticastLock("p2p_lock")
        lock.acquire()

        // 1. Start background Go service
        val intent = Intent(this, P2PService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        // 2. WebView init
        view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // Required for FormData & fetch

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false

                    if (url.startsWith("http://127.0.0.1") || url.contains("localhost")) {
                        return false
                    }

                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        startActivity(intent)
                    } catch (e: Exception) {
                        Log.e("GHOST", "link openning failure: $url", e)
                    }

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

        // 3. Start node, load UI
        val port = Ghost.startNode(filesDir.absolutePath)
        if (port > 0) {
            view?.loadUrl("http://127.0.0.1:$port")
        }
    }

    // 4. Processing file pick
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
        view?.destroy()
        super.onDestroy()
    }
}
