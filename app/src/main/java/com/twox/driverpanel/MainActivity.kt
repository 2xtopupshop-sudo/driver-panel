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
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

private data class CommandResult(val exitCode: Int, val output: String, val error: String)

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

        @JavascriptInterface
        fun getKernelRelease(): String {
            val direct = try {
                File("/proc/sys/kernel/osrelease").readText().trim()
            } catch (_: Exception) {
                ""
            }
            if (direct.isNotEmpty()) return direct

            val rootResult = runSuCommand("uname -r", 5000)
            val viaRoot = rootResult.output.trim()
            return if (rootResult.exitCode == 0 && viaRoot.isNotEmpty()) viaRoot else "Unknown"
        }

        @JavascriptInterface
        fun getDriverStatus(): String {
            val kernel = getKernelRelease()
            val loadedFromProc = try {
                File("/proc/modules").readText().split('\n').any {
                    it.trimStart().startsWith("paradise ")
                }
            } catch (_: Exception) {
                false
            }
            val loadedFromRoot = if (loadedFromProc) true else {
                val modules = runSuCommand("cat /proc/modules", 5000)
                modules.exitCode == 0 && modules.output.split('\n').any {
                    it.trimStart().startsWith("paradise ")
                }
            }
            val status = org.json.JSONObject()
            status.put("kernel", kernel)
            status.put("module", "paradise")
            status.put("loaded", loadedFromRoot)
            status.put("root", runSuCommand("id", 5000).exitCode == 0)
            return status.toString()
        }

        @JavascriptInterface
        fun loadDriver(): String {
            val kernel = getKernelRelease()
            val exactMatches = mapOf(
                "5.10.252-dirty" to "5.10",
                "5.15.202-android13-5.15.202_r00-dirty" to "5.15",
                "6.1.166-dirty" to "6.1",
                "6.6.127-4k-g46a034eca005-dirty" to "6.6",
                "6.12.76-4k-gae4e2f4f997e-dirty" to "6.12"
            )
            val match = exactMatches[kernel]
                ?: return errorJson("Exact kernel mismatch: $kernel. Driver not loaded.")

            val root = runSuCommand("id", 5000)
            if (root.exitCode != 0) {
                return errorJson("Root shell unavailable. Grant root access in Magisk/MT Manager and try again.")
            }

            val assetName = "drivers/$match.ko.sh"
            val script = File(context.cacheDir, "$match.ko.sh")
            return try {
                context.assets.open(assetName).use { input ->
                    FileOutputStream(script).use { output ->
                        input.copyTo(output)
                    }
                }
                script.setReadable(true, false)
                script.setExecutable(true, false)

                val result = runSuCommand("sh '${script.absolutePath}'", 120000)
                val output = (result.output + "\n" + result.error).trim()
                val loadedFromProc = try {
                    File("/proc/modules").readText().split('\n').any {
                        it.trimStart().startsWith("paradise ")
                    }
                } catch (_: Exception) {
                    false
                }
                val loadedFromRoot = if (loadedFromProc) true else {
                    val modules = runSuCommand("cat /proc/modules", 5000)
                    modules.exitCode == 0 && modules.output.split('\n').any {
                    it.trimStart().startsWith("paradise ")
                    }
                }
                val status = org.json.JSONObject()
                status.put("match", match)
                status.put("exitCode", result.exitCode)
                status.put("loaded", loadedFromRoot)
                status.put("output", output.take(4000))
                status.toString()
            } catch (exception: Exception) {
                errorJson("Unable to prepare driver: ${exception.message}")
            }
        }

        private fun errorJson(message: String): String {
            val status = org.json.JSONObject()
            status.put("error", message)
            status.put("loaded", false)
            return status.toString()
        }

        private fun runSuCommand(command: String, timeoutMs: Long): CommandResult {
            return try {
                val process = ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(false)
                    .start()
                val output = process.inputStream.bufferedReader().use(BufferedReader::readText)
                val error = process.errorStream.bufferedReader().use(BufferedReader::readText)
                if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    process.destroy()
                    return CommandResult(-1, output, "Command timed out")
                }
                CommandResult(process.exitValue(), output, error)
            } catch (exception: Exception) {
                CommandResult(-1, "", exception.message ?: "Root shell unavailable")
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
