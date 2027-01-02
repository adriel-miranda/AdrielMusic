package com.adrielmusic.app.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.adrielmusic.app.AdrielMusicApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

private const val WEEK_MS = 7 * 24 * 60 * 60 * 1000L
/** Quantas cópias automáticas ficam na pasta. */
private const val KEPT = 4
private val ownName = Regex("""AdrielMusic-auto-\d{4}-\d{2}-\d{2}(?: \(\d+\))?\.zip""")

/** O que a cópia automática precisa de uma pasta. */
interface BackupFolder {
    fun create(name: String): Uri?
    fun files(): List<Pair<String, Uri>>
    fun delete(file: Uri)
}

/** Uma pasta escolhida pela pessoa no seletor do Android. O acesso fica guardado. */
class PickedFolder(private val context: Context, private val tree: Uri) : BackupFolder {
    private val resolver = context.contentResolver
    private val root = DocumentsContract.getTreeDocumentId(tree)

    override fun create(name: String): Uri? = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, root), "application/zip", name)

    override fun files(): List<Pair<String, Uri>> = buildList {
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use {
            while (it.moveToNext()) add(it.getString(0).orEmpty() to DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(1)))
        }
    }

    override fun delete(file: Uri) { DocumentsContract.deleteDocument(resolver, file) }

    companion object {
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        fun keepAccess(context: Context, tree: Uri) = context.contentResolver.takePersistableUriPermission(tree, ACCESS)
        fun dropAccess(context: Context, tree: Uri) { runCatching { context.contentResolver.releasePersistableUriPermission(tree, ACCESS) } }

        /** "Cópias", de "primary:Documentos/Cópias". */
        fun nameOf(tree: String): String = runCatching { DocumentsContract.getTreeDocumentId(tree.toUri()) }.getOrDefault(tree).substringAfterLast(':').trim('/').ifEmpty { "Memória do celular" }
    }
}

/** Uma vez por semana, grava a cópia na pasta escolhida e apaga só as automáticas mais antigas. */
class AutoBackup(
    private val settings: SettingsStore, private val save: suspend (Uri) -> Unit, private val folder: (String) -> BackupFolder, private val now: () -> Long = System::currentTimeMillis,
) {
    private val working = Mutex()

    val isDue get() = settings.settings.value.let { it.autoBackupFolder.isNotEmpty() && (it.autoBackupFailed || now() - it.autoBackupAt !in 0 until WEEK_MS) }

    suspend fun runIfDue(): Boolean? = if (isDue) run() else null

    /** Falso se a pasta não está mais acessível ou falta espaço: a tentativa se repete na próxima vez. */
    suspend fun run(): Boolean? {
        val chosen = settings.settings.value.autoBackupFolder
        if (chosen.isEmpty() || !working.tryLock()) return null
        return try {
            withContext(Dispatchers.IO) {
                val place = folder(chosen)
                val today = Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault()).toLocalDate()
                save(place.create("AdrielMusic-auto-$today.zip") ?: throw BackupException("A pasta não aceitou a cópia."))
                // O nome traz a data: em ordem, as mais novas ficam no fim.
                runCatching { place.files().filter { ownName.matches(it.first) }.sortedBy { it.first }.dropLast(KEPT).forEach { runCatching { place.delete(it.second) } } }
            }
            settings.update { it.copy(autoBackupAt = now(), autoBackupFailed = false) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            settings.update { it.copy(autoBackupFailed = true) }
            false
        } finally {
            working.unlock()
        }
    }
}

/** Confere uma vez por dia se já passou uma semana, mesmo sem abrir o app. Depois de reiniciar o celular, volta quando o app abre. */
class AutoBackupJob : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as AdrielMusicApp
        job = app.scope.launch {
            try { app.autoBackup.runIfDue() } finally { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return true }

    companion object {
        private const val ID = 21

        fun update(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!on) return jobs.cancel(ID)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(JobInfo.Builder(ID, ComponentName(context, AutoBackupJob::class.java)).setPeriodic(24 * 60 * 60 * 1000L).setRequiresBatteryNotLow(true).build())
        }
    }
}
