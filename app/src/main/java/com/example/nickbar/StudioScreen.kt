package com.example.nickbar

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val STUDIO_HOST = "studio.nickbar.invalid"
private const val STUDIO_ORIGIN = "https://$STUDIO_HOST"

@Composable
internal fun StudioScreen(active: Boolean, onClose: () -> Unit, onExported: () -> Unit) {
    val context = LocalContext.current
    val latestExported by rememberUpdatedState(onExported)
    var selectedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var selectionNumber by remember { mutableStateOf(0) }
    var pageAttempt by remember { mutableStateOf(0) }
    var rendererFailed by remember(pageAttempt) { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri?.scheme == ContentResolver.SCHEME_CONTENT) {
            selectedUri = uri.toString()
            selectionNumber++
        }
    }
    val palette = JSONObject().apply {
        put("card", Panel.cssColor(alpha = "db"))
        put("glow", Accent.cssColor(alpha = "28"))
        put("border", Accent.cssColor(alpha = "33"))
        put("line", PanelHi.cssColor())
        put("text", TextMain.cssColor())
        put("muted", TextDim.cssColor())
        put("accent", Accent.cssColor())
        put("on-accent", OnAccentColor.cssColor())
    }.toString()
    val page = remember(context, pageAttempt) {
        StudioPage(
            context.applicationContext,
            initialPalette = palette,
            pick = {
                try {
                    picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                        putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                    })
                    true
                } catch (_: ActivityNotFoundException) {
                    false
                }
            },
            onSaved = { latestExported() },
            onRendererFailed = { rendererFailed = true },
        )
    }
    val scrollSize = with(LocalDensity.current) { 4.dp.roundToPx().coerceAtLeast(2) }
    val scrollColor = Accent.toArgb()
    val scrollTrackColor = PanelHi.toArgb()
    val scrollThumb = remember(scrollSize, scrollColor) {
        GradientDrawable().apply { setColor(scrollColor); cornerRadius = scrollSize / 2f }
    }
    val scrollTrack = remember(scrollSize, scrollTrackColor) {
        GradientDrawable().apply { setColor(scrollTrackColor); cornerRadius = scrollSize / 2f }
    }
    LaunchedEffect(page, palette) { page.setPalette(palette) }
    LaunchedEffect(page, active) { if (!active) page.deactivate() }
    LaunchedEffect(page, selectedUri, selectionNumber) {
        val uri = selectedUri?.let(Uri::parse) ?: return@LaunchedEffect
        val source = withContext(Dispatchers.IO) {
            runCatching { StudioSource.read(context.contentResolver, uri) }.getOrNull()
        }
        if (source == null) page.showReadError() else page.open(source)
    }
    DisposableEffect(context, page) {
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) page.pause()
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        CenteredNickBarHeader(title = ui(R.string.nb_studio_title), start = {
            val back = ui(R.string.nb_voltar)
            IconBtn(Ico.BACK, onClose, modifier = Modifier.semantics { contentDescription = back })
        })
        if (rendererFailed) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 420.dp).fillMaxWidth()
                        .background(Panel, NickDesign.card).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        ui(R.string.nb_studio_web_error),
                        color = TextMain,
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    NbButton(
                        onClick = {
                            selectedUri = null
                            pageAttempt++
                        },
                        shape = NickDesign.control,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccentColor),
                    ) {
                        Text(ui(R.string.nb_studio_reopen))
                    }
                }
            }
        } else {
            AndroidView(
                factory = page::createView,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onReset = null,
                onRelease = page::release,
                update = { web ->
                    web.scrollBarSize = scrollSize
                    web.setVerticalScrollbarThumbDrawable(scrollThumb)
                    web.setVerticalScrollbarTrackDrawable(scrollTrack)
                },
            )
        }
        Text(
            ui(R.string.nb_studio_credit),
            color = TextDim,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

private fun Color.cssColor(alpha: String = "") = "#%06x".format(toArgb() and 0xFFFFFF) + alpha

private data class StudioSource(val uri: Uri, val name: String, val mime: String, val route: String) {
    companion object {
        fun read(resolver: ContentResolver, uri: Uri): StudioSource {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?.takeUnless { it.isBlank() } ?: "Audio"
            val mime = resolver.getType(uri)?.takeIf { it.startsWith("audio/") } ?: "application/octet-stream"
            return StudioSource(uri, name.substringBeforeLast('.').take(150), mime, "/source/${UUID.randomUUID()}")
        }
    }
}

private class StudioPage(
    private val context: Context,
    initialPalette: String,
    private val pick: () -> Boolean,
    private val onSaved: () -> Unit,
    private val onRendererFailed: () -> Unit,
) : WebViewClient() {
    private val handler = Handler(Looper.getMainLooper())
    private val export = StudioWavExport(context.contentResolver)
    private var view: WebView? = null
    private var initialized = false
    @Volatile private var palette = initialPalette
    private var readError = false
    @Volatile private var source: StudioSource? = null

    @Suppress("SetJavaScriptEnabled")
    fun createView(context: Context) = WebView(context).also { web ->
        view = web
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        web.isVerticalScrollBarEnabled = true
        web.isScrollbarFadingEnabled = false
        web.scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
        web.settings.apply {
            javaScriptEnabled = true
            // Local assets are served in-process; never reuse a stylesheet
            // generated for a previous accent color from the WebView cache.
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
        }
        web.webViewClient = this
        web.addJavascriptInterface(Bridge(), "StudioAndroid")
        val language = context.resources.configuration.locales[0].language
        web.loadUrl("$STUDIO_ORIGIN/index.html?lang=${Uri.encode(language)}")
    }

    fun release(web: WebView) {
        view = null
        initialized = false
        source = null
        export.close()
        web.removeJavascriptInterface("StudioAndroid")
        web.destroy()
    }

    fun setPalette(value: String) {
        palette = value
        evaluate("NickStudio.palette($palette)")
    }

    fun open(track: StudioSource) {
        source = track
        readError = false
        loadSource(track)
    }

    fun showReadError() {
        readError = true
        evaluate("NickStudio.error()")
    }

    fun pause() = evaluate("NickStudio.pause()")

    fun deactivate() = evaluate("NickStudio.deactivate()")

    private fun loadSource(track: StudioSource) {
        evaluate("NickStudio.selectSource(${JSONObject.quote(track.name)}, ${JSONObject.quote(track.route)})")
    }

    private fun evaluate(script: String) {
        if (initialized) view?.evaluateJavascript(script, null)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        if (view === this.view) {
            Log.w("NickBarStudio", "WebView renderer stopped (crash=${detail.didCrash()}).")
            onRendererFailed()
        }
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val url = request.url
        if (request.method != "GET" || url.scheme != "https" || url.encodedAuthority != STUDIO_HOST) {
            return missing()
        }
        val track = source
        if (track != null && track.route == url.path) {
            val stream = runCatching { context.contentResolver.openInputStream(track.uri) }.getOrNull()
                ?: return missing()
            return WebResourceResponse(track.mime, null, stream)
        }
        val mime = when (url.path) {
            "/index.html" -> "text/html"
            "/studio.css" -> "text/css"
            "/studio.js", "/pitch-worklet.js", "/pitch-core.js", "/pitch-renderer.js" -> "text/javascript"
            "/strings.json" -> "application/json"
            else -> return missing()
        }
        val asset = context.assets.open("studio${url.path}")
        // Serve the current palette with the very first stylesheet, before the
        // WebView can paint the default purple values. Keep the existing CSP.
        val stream = if (url.path == "/studio.css") {
            val colors = JSONObject(palette)
            val allowed = listOf("card", "glow", "border", "line", "text", "muted", "accent", "on-accent")
            val hex = Regex("^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$")
            val overrides = allowed.mapNotNull { name ->
                colors.optString(name).takeIf { hex.matches(it) }?.let { "--$name:$it;" }
            }.joinToString("", prefix = "\n:root{", postfix = "}\n")
            java.io.SequenceInputStream(asset, ByteArrayInputStream(overrides.toByteArray(Charsets.UTF_8)))
        } else asset
        return WebResourceResponse(mime, "UTF-8", stream)
    }

    private fun missing() = WebResourceResponse(
        "text/plain", "UTF-8", 404, "Not Found", emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )

    inner class Bridge {
        @JavascriptInterface
        fun ready() {
            handler.post {
                if (view == null) return@post
                initialized = true
                setPalette(palette)
                source?.let(::loadSource)
                if (readError) showReadError()
            }
        }

        @JavascriptInterface
        fun pickAudio() {
            handler.post { if (view != null && !pick()) showReadError() }
        }

        @JavascriptInterface
        fun beginWav(size: Int): Boolean {
            val track = source ?: return false
            return export.begin(track.name, size)
        }

        @JavascriptInterface
        fun writeWav(chunk: String) = export.write(chunk)

        @JavascriptInterface
        fun finishWav(): Boolean {
            val saved = export.finish()
            if (saved) handler.post { onSaved() }
            return saved
        }

        @JavascriptInterface
        fun cancelWav() = export.cancel()
    }
}
