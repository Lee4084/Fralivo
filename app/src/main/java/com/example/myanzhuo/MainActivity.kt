package com.example.myanzhuo

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import androidx.compose.runtime.SideEffect
import com.example.myanzhuo.ui.theme.MyAnzhuoTheme

class MainActivity : ComponentActivity() {
    private val vm by viewModels<DeskViewModel>()
    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { result ->
        vm.import(listOfNotNull(result))
    }
    private val clips = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Limits.CLIPS)) { result ->
        vm.import(result)
    }
    private val clip = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { result ->
        vm.import(listOfNotNull(result))
    }
    private val files = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { result ->
        vm.import(result)
    }
    private val photoFiles = registerForActivityResult(ActivityResultContracts.OpenDocument()) { result ->
        vm.import(listOfNotNull(result))
    }
    private val saveDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val draft = vm.draft
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null && draft != null && vm.page == Page.EXPORT) {
            val flags = result.data?.flags.orZero() and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            vm.export(draft, uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = vm.appearance == "Dark" || vm.appearance == "System" && isSystemInDarkTheme()
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            MyAnzhuoTheme(dark) {
                DeskApp(vm, onBack = { onBackPressedDispatcher.onBackPressed() },
                    onPick = ::chooseMedia, onSave = ::saveMedia, onShare = { launchMedia(it, true) },
                    onOpen = { launchMedia(it, false) }, onStorage = ::openSystemStorage)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.cancelTask(interruption = true)
    }

    private fun chooseMedia(fromFiles: Boolean) {
        try {
            if (vm.isPhotoPicker) {
                if (fromFiles) photoFiles.launch(arrayOf("image/*"))
                else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } else {
                val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                if (fromFiles) files.launch(arrayOf("video/*"))
                else if (vm.remainingClips <= 1 || vm.relinking) clip.launch(request)
                else clips.launch(request)
            }
        } catch (_: android.content.ActivityNotFoundException) {
            vm.notice = "Couldn't open media selection. Try Browse files."
        }
    }

    private fun saveMedia(draft: Draft) {
        if (Build.VERSION.SDK_INT >= 29 && !vm.saveElsewhere) {
            vm.export(draft)
        } else {
            val base = vm.options.fileBase ?: draft.name
            val name = (if (draft.isPhoto) photoFileName(base, vm.options.png) else videoFileName(base)) ?: return
            val mime = if (!draft.isPhoto) "video/mp4" else if (vm.options.png) "image/png" else "image/jpeg"
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
                .putExtra(Intent.EXTRA_TITLE, name)
            try { saveDocument.launch(intent) }
            catch (_: android.content.ActivityNotFoundException) { vm.notice = "Couldn't open the system save dialog." }
        }
    }

    private fun launchMedia(output: Output, share: Boolean) {
        val uri = Uri.parse(output.uri)
        if (!vm.storage.outputAvailable(output)) {
            vm.panel = Panel("ET-Q13", if (vm.storage.outputMismatch(output)) "mismatch" else "file")
            return
        }
        val target = if (share) Intent(Intent.ACTION_SEND).setType(output.mime).putExtra(Intent.EXTRA_STREAM, uri)
            else Intent(Intent.ACTION_VIEW).setDataAndType(uri, output.mime)
        target.clipData = ClipData.newUri(contentResolver, output.name, uri)
        target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(if (share) Intent.createChooser(target, null) else target)
        } catch (_: android.content.ActivityNotFoundException) {
            vm.notice = if (share) "No app can share this file." else "No app can open this file. You can still share it."
        }
    }

    private fun openSystemStorage() {
        try { startActivity(Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
        catch (_: android.content.ActivityNotFoundException) { vm.notice = "Couldn't open system storage settings." }
    }
}

private fun Int?.orZero() = this ?: 0
