package xyz.mdhv.formanalyser.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import xyz.mdhv.formanalyser.app.BuildConfig

/** Mail to the developer, written here and sent by the athlete from their own mail app. */
object SupportMail {
    /** Opens the mail. With no mail app on the phone it copies the text instead and returns false. */
    fun open(context: Context, subject: String, body: String): Boolean {
        val intent =
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                .putExtra(Intent.EXTRA_EMAIL, listOf(BuildConfig.SUPPORT_EMAIL).filter(String::isNotEmpty).toTypedArray())
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, body)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(subject, "$subject\n\n$body"))
            false
        }
    }
}
