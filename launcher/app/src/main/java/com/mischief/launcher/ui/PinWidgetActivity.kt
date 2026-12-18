package com.mischief.launcher.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.mischief.launcher.data.WidgetSlot
import com.mischief.launcher.launcherApp

/**
 * When an app asks to put its widget on the home screen ("Add widget" in Icon Pack Studio,
 * say), Android sends the request to the default launcher. This asks the user, then binds
 * the widget and adds it under the others.
 */
class PinWidgetActivity : ComponentActivity() {
    private var request: LauncherApps.PinItemRequest? = null
    private var pendingId = AppWidgetManager.INVALID_APPWIDGET_ID

    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = pendingId
        val info = request?.getAppWidgetProviderInfo(this)
        if (result.resultCode == Activity.RESULT_OK && info != null) place(id, info)
        else {
            launcherApp.widgets.discard(id)
            Toast.makeText(this, "The widget wasn't added", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val req = runCatching { getSystemService(LauncherApps::class.java).getPinItemRequest(intent) }.getOrNull()
        val info = req?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET }
            ?.getAppWidgetProviderInfo(this)
        if (req == null || info == null) { finish(); return }
        request = req
        val label = info.loadLabel(packageManager)
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(info.provider.packageName, 0)) }.getOrNull()
        setContent {
            val state by launcherApp.prefs.state.collectAsState()
            val ids by launcherApp.widgets.ids.collectAsState()
            LauncherTheme(accent = rememberAccent(state.settings)) {
                val full = ids.size >= WidgetSlot.MAX_WIDGETS
                AlertDialog(
                    onDismissRequest = ::finish,
                    title = { Text("Add widget") },
                    text = {
                        Text(
                            if (full) "Your home screen already has ${WidgetSlot.MAX_WIDGETS} widgets. Remove one first (long-press it)."
                            else "Add \u201c$label\u201d${app?.let { " from $it" } ?: ""} under your clock? Long-press it afterwards to size or move it.",
                        )
                    },
                    confirmButton = { if (!full) TextButton(onClick = { add(info) }) { Text("Add") } },
                    dismissButton = { TextButton(onClick = ::finish) { Text(if (full) "OK" else "Cancel") } },
                )
            }
        }
    }

    private fun add(info: AppWidgetProviderInfo) {
        val slot = launcherApp.widgets
        slot.replaceNext(AppWidgetManager.INVALID_APPWIDGET_ID) // this adds; it never swaps one out
        val id = slot.allocate()
        pendingId = id
        if (slot.bindIfAllowed(id, info)) place(id, info)
        else runCatching { bind.launch(slot.bindIntent(id, info)) }.onFailure {
            slot.discard(id)
            Toast.makeText(this, "Android wouldn't let the launcher add widgets", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    /** Tells the app it worked, runs the widget's setup screen if it needs one, and shows it. */
    private fun place(id: Int, info: AppWidgetProviderInfo) {
        val slot = launcherApp.widgets
        val accepted = runCatching { request?.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) == true }.getOrDefault(false)
        if (!accepted) {
            slot.discard(id)
            Toast.makeText(this, "The app took its widget back", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (slot.needsConfigure(info)) {
            slot.startConfigure(this, id) // the result comes back to onActivityResult
            if (id in slot.ids.value) finish() // no setup screen could open: it was added as is
        } else {
            slot.commit(id)
            Toast.makeText(this, "Widget added to your home screen", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("Widget setup screens report back through the old activity-result API.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (launcherApp.widgets.onActivityResult(requestCode, resultCode)) {
            finish()
        } else {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
        }
    }
}
