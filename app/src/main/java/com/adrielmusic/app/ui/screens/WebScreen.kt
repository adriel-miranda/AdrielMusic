package com.adrielmusic.app.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.adrielmusic.app.online.DownloadRequest
import com.adrielmusic.app.ui.ConfirmDialog

private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "oga", "opus")

internal fun isAudioFile(url: String): Boolean =
    Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS

/** Um endereço digitado abre direto; qualquer outra coisa vira pesquisa. */
internal fun addressFor(text: String): String {
    val t = text.trim()
    return when {
        t.isEmpty() -> "https://www.google.com/"
        t.startsWith("https://") -> t
        t.startsWith("http://") -> "https://" + t.removePrefix("http://")
        ' ' !in t && Regex("^[\\w-]+(\\.[\\w-]+)*\\.[a-zA-Z]{2,}(/.*)?$").matches(t) -> "https://$t"
        else -> "https://www.google.com/search?q=" + Uri.encode(t)
    }
}

/** Navegador simples: os áudios baixados vão para a biblioteca; outros arquivos são recusados. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(query: String, onDownload: (DownloadRequest) -> Unit, say: (String) -> Unit, onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    val saved = rememberSaveable { Bundle() }
    var address by rememberSaveable { mutableStateOf("") }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var offer by remember { mutableStateOf<DownloadRequest?>(null) }
    val focus = LocalFocusManager.current

    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onClose() }

    fun ask(view: WebView, url: String, disposition: String?, mime: String?) {
        if (!url.startsWith("https://")) {
            say(if (url.startsWith("http://")) "O site não usa conexão segura (https), então o download foi bloqueado."
                else "Este site gera o arquivo de um jeito que o app não consegue baixar.")
            return
        }
        val name = URLUtil.guessFileName(url, disposition, mime)
        val isAudio = mime.orEmpty().startsWith("audio/") || mime == "application/ogg" || isAudioFile(url) ||
            name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
        if (!isAudio) {
            say("“$name” não é uma música. O AdrielMusic só baixa áudio.")
            return
        }
        offer = DownloadRequest(
            url, name,
            headers = buildMap {
                put("User-Agent", view.settings.userAgentString)
                CookieManager.getInstance().getCookie(url)?.let { put("Cookie", it) }
                view.url?.takeIf { it.startsWith("https://") }?.let { put("Referer", it) }
            },
        )
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, "Fechar navegador") }
            TextField(
                address, { address = it }, Modifier.weight(1f).padding(vertical = 6.dp), singleLine = true, shape = RoundedCornerShape(14.dp),
                placeholder = { Text("Pesquisar no Google") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions { focus.clearFocus(); web?.loadUrl(addressFor(address)) },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            IconButton({ web?.goBack() }, enabled = canBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Página anterior") }
            IconButton({ web?.goForward() }, enabled = canForward) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Próxima página") }
            IconButton({ web?.reload() }) { Icon(Icons.Rounded.Refresh, "Recarregar") }
        }
        if (progress in 1..99) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().height(2.dp))
        AndroidView(
            // Sem o recorte, a página é desenhada por cima da barra de endereço.
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // Páginas não enxergam os arquivos do aparelho.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url.toString()
                            // Links para outros apps ("intent:", "market:") são ignorados.
                            if (request.url.scheme != "https" && request.url.scheme != "http") return true
                            // Sem isto, o navegador tocaria o áudio em vez de oferecer o download.
                            if (request.isForMainFrame && isAudioFile(url)) {
                                ask(view, url, null, null)
                                return true
                            }
                            if (request.isForMainFrame && request.url.scheme == "http") {
                                view.loadUrl("https" + url.removePrefix("http"))
                                return true
                            }
                            return false
                        }

                        override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) { address = url }

                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                            address = url
                            canBack = view.canGoBack()
                            canForward = view.canGoForward()
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, value: Int) { progress = value }
                    }
                    setDownloadListener { url, _, disposition, mime, _ -> ask(this, url, disposition, mime) }
                    if (restoreState(saved) == null) loadUrl(addressFor(query))
                    web = this
                }
            },
            onRelease = {
                it.saveState(saved)
                web = null
                it.destroy()
            },
        )
    }
    offer?.let { request ->
        ConfirmDialog(
            "Baixar para a biblioteca?",
            "${request.fileName}\n\nDe ${Uri.parse(request.url).host}. Baixe somente músicas gratuitas, compradas ou autorizadas pelo artista.",
            "Baixar", { offer = null },
        ) { onDownload(request) }
    }
}
