package com.modx.floatingtube

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var etUrl: EditText
    private lateinit var btnGo: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var fabPopPlay: ExtendedFloatingActionButton

    private var detectedStreamUrl: String? = null
    private var pendingStreamUrl: String? = null

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            pendingStreamUrl?.let { launchFloatingService(it) }
        } else {
            Toast.makeText(this, "Overlay permission needed for Pop-up Player", Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        etUrl = findViewById(R.id.etUrl)
        btnGo = findViewById(R.id.btnGo)
        progressBar = findViewById(R.id.progressBar)
        fabPopPlay = findViewById(R.id.fabPopPlay)

        requestNotificationPermissionIfNeeded()
        setupWebView()
        setupControls()
        setupBackNavigation()

        val initialUrl = intent.getStringExtra("OPEN_URL") ?: "https://m.youtube.com"
        loadUrlFromInput(initialUrl)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.addJavascriptInterface(VideoBridge(), "AndroidBridge")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                progressBar.progress = newProgress
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                url?.let { etUrl.setText(it) }
                detectedStreamUrl = null
                fabPopPlay.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectVideoDetectorScript()
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url.toString()
                if (isDirectMediaStream(url)) {
                    checkOverlayAndLaunch(url)
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url.toString()
                if (isDirectMediaStream(url)) {
                    runOnUiThread {
                        detectedStreamUrl = url
                        fabPopPlay.visibility = View.VISIBLE
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
    }

    private fun injectVideoDetectorScript() {
        val js = """
            (function() {
                setInterval(function() {
                    var videos = document.getElementsByTagName('video');
                    for (var i = 0; i < videos.length; i++) {
                        var src = videos[i].currentSrc || videos[i].src;
                        if (src && src.startsWith('http')) {
                            AndroidBridge.onVideoDetected(src);
                            break;
                        }
                    }
                }, 2000);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private inner class VideoBridge {
        @JavascriptInterface
        fun onVideoDetected(videoUrl: String) {
            runOnUiThread {
                if (detectedStreamUrl != videoUrl) {
                    detectedStreamUrl = videoUrl
                    fabPopPlay.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun isDirectMediaStream(url: String): Boolean {
        val cleanUrl = url.substringBefore("?").lowercase()
        return cleanUrl.endsWith(".mp4") ||
                cleanUrl.endsWith(".m3u8") ||
                cleanUrl.endsWith(".mpd") ||
                cleanUrl.endsWith(".webm")
    }

    private fun setupControls() {
        btnGo.setOnClickListener {
            loadUrlFromInput(etUrl.text.toString())
        }

        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                loadUrlFromInput(etUrl.text.toString())
                true
            } else {
                false
            }
        }

        fabPopPlay.setOnClickListener {
            val stream = detectedStreamUrl
            if (!stream.isNullOrEmpty()) {
                webView.onPause()
                checkOverlayAndLaunch(stream)
            } else {
                Toast.makeText(this, "Play a video first to pop out", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadUrlFromInput(raw: String) {
        val trimmed = raw.trim()
        val finalUrl = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
        webView.loadUrl(finalUrl)
    }

    private fun checkOverlayAndLaunch(streamUrl: String) {
        if (Settings.canDrawOverlays(this)) {
            launchFloatingService(streamUrl)
        } else {
            pendingStreamUrl = streamUrl
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        }
    }

    private fun launchFloatingService(streamUrl: String) {
        val intent = Intent(this, FloatingPlayerService::class.java).apply {
            putExtra("STREAM_URL", streamUrl)
            putExtra("PAGE_URL", webView.url ?: "https://m.youtube.com")
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }
}
