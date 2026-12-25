package com.shohlabs.langlearn.core

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.R
import java.util.Locale

/**
 * Builds user-visible diagnostic details for support emails (including local VPN status).
 */
object SupportDiagnostics {
    const val SUPPORT_EMAIL = "shohlabs.dev@gmail.com"

    fun buildSummary(context: Context, extraContext: Map<String, String> = emptyMap()): String {
        val (networkLabel, vpnLabel) = readNetworkAndVpn(context)
        val deviceName = listOf(Build.MANUFACTURER, Build.MODEL)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")

        return buildString {
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) [${BuildConfig.APPLICATION_ID}]")
            appendLine("OS: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            if (deviceName.isNotEmpty()) appendLine("Device: $deviceName")
            appendLine("System locale: ${Locale.getDefault().toLanguageTag()}")
            appendLine("Network: $networkLabel")
            appendLine("VPN: $vpnLabel")
            extraContext.forEach { (key, value) ->
                if (value.isNotBlank()) appendLine("$key: $value")
            }
        }.trimEnd()
    }

    fun buildEmailBody(promptNote: String, diagnostics: String): String {
        val header = promptNote.trim()
        return if (header.isEmpty()) {
            "\n\n--- Diagnostics ---\n$diagnostics"
        } else {
            "$header\n\n--- Diagnostics ---\n$diagnostics"
        }
    }

    fun buildMailIntent(subject: String, body: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL"))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)

    private fun readNetworkAndVpn(context: Context): Pair<String, String> {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "Unknown" to "Unknown"
            val active = cm.activeNetwork ?: return "Offline" to "Inactive"
            val caps = cm.getNetworkCapabilities(active) ?: return "Offline" to "Inactive"
            val network = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Other"
            }
            val vpn = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "Active" else "Inactive"
            network to vpn
        } catch (_: SecurityException) {
            "Unknown" to "Unknown"
        }
    }
}

/** Launch only a composer, not a sent message. A failed launch must leave the preview open. */
internal fun openSupportComposer(launch: () -> Unit, onOpened: () -> Unit, onUnavailable: () -> Unit) {
    val opened = try {
        launch()
        true
    } catch (_: RuntimeException) {
        false
    }
    if (opened) onOpened() else onUnavailable()
}

@Composable
fun SupportFeedbackDialog(
    subject: String,
    diagnostics: String,
    initialNote: String = "",
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var composerUnavailable by remember(subject, diagnostics, initialNote) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.support_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.support_dialog_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (composerUnavailable) {
                    Text(
                        text = stringResource(R.string.support_composer_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = diagnostics,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val body = SupportDiagnostics.buildEmailBody(initialNote, diagnostics)
                    val mail = SupportDiagnostics.buildMailIntent(subject, body)
                    openSupportComposer(
                        launch = { context.startActivity(mail) },
                        onOpened = onDismiss,
                        onUnavailable = { composerUnavailable = true },
                    )
                },
            ) {
                Text(stringResource(R.string.support_dialog_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
