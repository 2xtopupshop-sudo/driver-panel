package com.twox.driverpanel

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var pendingPermissionResult: String = "{}"
    private val permissionRequestCode = 1001

    private fun permissionList(): Array<String> {
        val permissions = mutableListOf(
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.BLUETOOTH,
            android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.READ_MEDIA_AUDIO,
            android.Manifest.permission.READ_MEDIA_IMAGES,
            android.Manifest.permission.READ_MEDIA_VIDEO
        )
        if (Build.VERSION.SDK_INT <= 32) {
            permissions.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return permissions.filter {
            if (it == android.Manifest.permission.BLUETOOTH) {
                Build.VERSION.SDK_INT < 31
            } else if (it == android.Manifest.permission.POST_NOTIFICATIONS) {
                Build.VERSION.SDK_INT >= 33
            } else if (it.startsWith("android.permission.READ_MEDIA")) {
                Build.VERSION.SDK_INT >= 33
            } else {
                true
            }
        }.distinct().toTypedArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            isVerticalScrollBarEnabled = false
            addJavascriptInterface(PermissionBridge(this@MainActivity), "AndroidBridge")
        }

        webView.webViewClient = WebViewClient()

        window.statusBarColor = android.graphics.Color.rgb(11, 15, 23)
        window.navigationBarColor = android.graphics.Color.rgb(11, 15, 23)
        window.decorView.systemUiVisibility = 0
        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequestCode) {
            refreshPermissionStatus()
        }
    }

    private fun refreshPermissionStatus() {
        val status = permissionList().associate {
            val label = it.substringAfterLast('.')
            label to (checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED)
        }
        pendingPermissionResult = org.json.JSONObject(status).toString()
        webView.post {
            webView.evaluateJavascript("if(window.updatePermissionStatus)window.updatePermissionStatus('$pendingPermissionResult')", null)
        }
    }

    inner class PermissionBridge(private val context: Context) {
        @JavascriptInterface
        fun getDeviceInfo(): String {
            val device = org.json.JSONObject()
            device.put("model", Build.MODEL)
            device.put("manufacturer", Build.MANUFACTURER)
            device.put("android", Build.VERSION.RELEASE)
            device.put("sdk", Build.VERSION.SDK_INT)
            device.put("rooted", isLikelyRooted())
            return device.toString()
        }

        @JavascriptInterface
        fun getPermissionStatus(): String {
            val status = permissionList().associate {
                val label = it.substringAfterLast('.')
                label to (context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED)
            }
            return org.json.JSONObject(status).toString()
        }

        @JavascriptInterface
        fun requestAllPermissions() {
            val missing = permissionList().filter {
                context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }.toTypedArray()
            if (missing.isEmpty()) {
                refreshPermissionStatus()
            } else {
                this@MainActivity.requestPermissions(missing, permissionRequestCode)
            }
        }

        private fun isLikelyRooted(): Boolean {
            val paths = listOf(
                "/system/bin/su", "/system/xbin/su", "/sbin/su",
                "/system/app/Superuser.apk", "/system/app/magisk"
            )
            return paths.any { java.io.File(it).exists() } ||
                System.getenv("PATH").orEmpty().split(':').any { java.io.File(it, "su").exists() }
        }
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                removeAllViews()
                destroy()
            }
        }
        super.onDestroy()
    }
}
