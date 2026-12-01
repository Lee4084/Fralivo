package com.example.myanzhuo

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class LegalDocument(val title: String, val url: String, val asset: String) {
    PRIVACY("Privacy policy", ReleaseInfo.privacyUrl, ReleaseInfo.privacyAsset),
    TERMS("App agreement", ReleaseInfo.termsUrl, ReleaseInfo.termsAsset)
}

@Composable
internal fun PersonalCenter(vm: DeskViewModel) {
    Paper {
        Section("Movia")
        Muted("Version 1.0")
    }
    Paper {
        Action("Privacy policy") { vm.panel = Panel("ET-Q14", LegalDocument.PRIVACY.title) }
        Action("App agreement") { vm.panel = Panel("ET-Q14", LegalDocument.TERMS.title) }
    }
}

@Composable
internal fun LegalDocumentPanel(document: LegalDocument, close: () -> Unit) {
    val context = LocalContext.current
    var problem by rememberSaveable { mutableStateOf(false) }
    val text by produceState<String?>(null, document) {
        if (document.asset.isNotBlank()) value = withContext(Dispatchers.IO) {
            runCatching { readAsset(context, document.asset) }.getOrNull()
        }
    }
    val link = remember(document) { Uri.parse(document.url).takeIf { it.scheme == "https" && !it.host.isNullOrBlank() } }
    DeskDialog(document.title, close) {
        text?.let { Text(it) }
        if (link != null) Action("Open in browser", primary = true) {
            problem = try {
                context.startActivity(Intent(Intent.ACTION_VIEW, link))
                false
            } catch (_: ActivityNotFoundException) { true }
              catch (_: SecurityException) { true }
        }
        if (text == null && link == null) Text("This document is unavailable in this build.")
        if (problem) Status("Couldn't open this link. Try again in a browser.", error = true)
        Action("Close", onClick = close)
    }
}

internal fun readAsset(context: Context, asset: String): String = context.assets.open(asset).bufferedReader().use { it.readText() }
