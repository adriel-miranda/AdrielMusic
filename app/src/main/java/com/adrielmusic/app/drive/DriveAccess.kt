package com.adrielmusic.app.drive

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.adrielmusic.app.BuildConfig
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * A entrada no Google Drive, feita pelo próprio Android: a senha nunca passa pelo app. A única permissão pedida é a de ver e
 * mudar os arquivos que o próprio app criou.
 */
class DriveAccess(private val context: Context, only: String = BuildConfig.DRIVE_ACCOUNT) {
    private val client by lazy { Identity.getAuthorizationClient(context) }
    private val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file")))
        .apply { if (only.isNotEmpty()) setAccount(Account(only, "com.google")) }.build()
    @Volatile private var key: String? = null

    /** Nulo se já está autorizado; senão, a tela do Google a abrir. */
    fun ask(): PendingIntent? = authorize().let { result -> if (result.hasResolution()) result.pendingIntent else { key = result.accessToken; null } }

    /** O que a pessoa respondeu na tela do Google. Falso se ela desistiu. */
    fun answered(data: Intent?): Boolean = try {
        key = client.getAuthorizationResultFromIntent(data).accessToken
        key != null
    } catch (e: ApiException) {
        if (e.statusCode == CommonStatusCodes.CANCELED) false else throw problemOf(e)
    }

    @Synchronized
    fun token(refused: String?): String {
        key?.let { if (it != refused) return it }
        if (refused != null) runCatching { Tasks.await(client.clearToken(ClearTokenRequest.builder().setToken(refused).build()), 10, TimeUnit.SECONDS) }
        return authorize().takeUnless { it.hasResolution() }?.accessToken?.also { key = it } ?: throw DriveException(DriveProblem.SIGNED_OUT)
    }

    fun forget() { key = null }

    private fun authorize(): AuthorizationResult = try {
        Tasks.await(client.authorize(request), 30, TimeUnit.SECONDS)
    } catch (e: ExecutionException) {
        throw (e.cause as? ApiException)?.let(::problemOf) ?: IOException(e)
    } catch (e: TimeoutException) {
        throw IOException(e)
    }

    private fun problemOf(e: ApiException) = DriveException(if (e.statusCode == CommonStatusCodes.NETWORK_ERROR || e.statusCode == CommonStatusCodes.TIMEOUT) DriveProblem.OFFLINE else DriveProblem.NOT_READY)

    companion object {
        /** A assinatura deste app, que o Google usa para reconhecê-lo. */
        @Suppress("DEPRECATION")
        fun signature(context: Context): String = runCatching {
            val manager = context.packageManager
            val signer = if (Build.VERSION.SDK_INT >= 28) manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0]
            else manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!![0]
            MessageDigest.getInstance("SHA-1").digest(signer.toByteArray()).joinToString(":") { "%02X".format(it) }
        }.getOrDefault("")
    }
}
