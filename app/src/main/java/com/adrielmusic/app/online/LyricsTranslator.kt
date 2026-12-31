package com.adrielmusic.app.online

import android.content.Context
import android.net.ConnectivityManager
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface LyricsTranslation {
    data class Working(val downloading: Boolean = false) : LyricsTranslation
    /** Falta o tradutor desse idioma; só é baixado quando o usuário aceita. */
    data class NeedsDownload(val language: String) : LyricsTranslation
    data object AlreadyPortuguese : LyricsTranslation
    data object UnknownLanguage : LyricsTranslation
    data object Failed : LyricsTranslation
    /** Tradução de cada verso pelo texto original. */
    data class Ready(val verses: Map<String, String>) : LyricsTranslation
}

/** Traduz no próprio aparelho: a letra não sai do celular. */
class LyricsTranslator(private val context: Context) {
    private val models by lazy { RemoteModelManager.getInstance() }

    /** O código do idioma do texto, ou "und" quando não há certeza. */
    suspend fun languageOf(text: String): String {
        val identifier = LanguageIdentification.getClient()
        return try { identifier.identifyLanguage(text).await() } finally { identifier.close() }
    }

    /** Cada verso é traduzido do próprio idioma, porque muitas músicas misturam dois ou mais. */
    suspend fun translate(lyrics: String, allowDownload: Boolean): LyricsTranslation {
        val verses = lyrics.lines().map { it.trim() }.filter { line -> line.any { it.isLetter() } }.distinct()
        val identifier = LanguageIdentification.getClient()
        val languages = try {
            VerseLanguages({ text -> identifier.identifyPossibleLanguages(text).await().map { LanguageGuess(it.languageTag, it.confidence) } }, TranslateLanguage::fromLanguageTag).of(verses)
        } finally {
            identifier.close()
        }
        if (languages.isEmpty()) return LyricsTranslation.UnknownLanguage
        val foreign = languages.filterValues { it != TranslateLanguage.PORTUGUESE }
        if (foreign.isEmpty()) return LyricsTranslation.AlreadyPortuguese
        return translate(foreign, allowDownload)
    }

    /** Um texto comum, em um idioma só, mesmo que cite nomes em outra escrita. */
    suspend fun translateText(text: String, allowDownload: Boolean): LyricsTranslation {
        val source = TranslateLanguage.fromLanguageTag(languageOf(text)) ?: return LyricsTranslation.UnknownLanguage
        if (source == TranslateLanguage.PORTUGUESE) return LyricsTranslation.AlreadyPortuguese
        return translate(text.lines().map { it.trim() }.filter { line -> line.any { it.isLetter() } }.associateWith { source }, allowDownload)
    }

    /** [languages] traz o idioma de cada verso. */
    private suspend fun translate(languages: Map<String, String>, allowDownload: Boolean): LyricsTranslation {
        val sources = languages.values.distinct()
        // O inglês já vem com o tradutor.
        val missing = (sources + TranslateLanguage.PORTUGUESE).filter { it != TranslateLanguage.ENGLISH }
            .filter { !models.isModelDownloaded(TranslateRemoteModel.Builder(it).build()).await() }
        if (missing.isNotEmpty()) {
            if (!allowDownload) return LyricsTranslation.NeedsDownload((missing - TranslateLanguage.PORTUGUESE).ifEmpty { sources }.joinToString(" e do ") { Locale.forLanguageTag(it).getDisplayLanguage(Locale("pt", "BR")) })
            // Sem rede, o Android deixaria o pedido esperando sem avisar.
            if (context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null) return LyricsTranslation.Failed
        }
        val result = LinkedHashMap<String, String>()
        for (source in sources) {
            val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(TranslateLanguage.PORTUGUESE).build())
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                for (verse in languages.filterValues { it == source }.keys) result[verse] = translator.translate(verse).await().trim()
            } finally {
                translator.close()
            }
        }
        // Repetir o verso igual embaixo dele não ajuda.
        return LyricsTranslation.Ready(result.filter { (from, to) -> !from.equals(to, true) })
    }
}

/** Uma linha por verso: original, tabulação, tradução. */
fun Map<String, String>.packed() = TRANSLATION_MARK + entries.joinToString("\n") { (from, to) -> "${from.replace('\t', ' ')}\t${to.replace('\n', ' ')}" }
fun unpackVerses(text: String) = text.lines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { if (it.isSuccessful) c.resume(it.result) else c.resumeWithException(it.exception ?: IllegalStateException()) }
}
