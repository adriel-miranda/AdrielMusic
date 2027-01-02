package com.adrielmusic.app.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TitleKey
import org.json.JSONArray
import org.json.JSONException

/** As páginas do Letras que falam desta música. */
internal fun lyricsSiteAddress(song: Song) = "https://www.google.com/search?q=" +
    Uri.encode("site:letras.mus.br " + listOf(TitleKey(song.title).display, song.artist).filter { it.isNotBlank() }.joinToString(" "))

/** O que a página devolveu ao app: um texto em JSON, ou "null". */
internal fun textFromPage(answer: String?): String = try { JSONArray("[${answer ?: "null"}]").let { if (it.isNull(0)) "" else it.getString(0) } } catch (_: JSONException) { "" }

/** O site da letra, como ele é, dentro do app. Só a página que a pessoa abriu é lida, e só quando ela pede. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LyricsSite(song: Song, modifier: Modifier, say: (String) -> Unit, onClose: () -> Unit, onText: (String) -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    val assets = LocalContext.current.assets
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onClose() }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, "Fechar o site") }
            Text("Abra a página da letra e toque em “Usar esta letra”.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (progress in 1..99) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().height(2.dp))
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Páginas não enxergam os arquivos do aparelho.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        // Links para outros apps ("intent:", "market:") são ignorados.
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https"
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, value: Int) { progress = value }
                    }
                    loadUrl(lyricsSiteAddress(song))
                    web = this
                }
            },
            onRelease = { web = null; it.destroy() },
        )
        Button(
            {
                val page = web ?: return@Button
                if (Uri.parse(page.url.orEmpty()).host.orEmpty().startsWith("www.google.")) return@Button say("Abra primeiro um dos resultados.")
                page.evaluateJavascript(assets.open("letra.js").use { it.readBytes().decodeToString() }) { answer ->
                    val text = textFromPage(answer).take(OwnLyrics.LONGEST)
                    if (text.any { it.isLetter() }) onText(text) else say("Não achei a letra nesta página. Selecione os versos com o dedo e toque de novo.")
                }
            },
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), enabled = web != null,
        ) { Text("Usar esta letra") }
    }
}
