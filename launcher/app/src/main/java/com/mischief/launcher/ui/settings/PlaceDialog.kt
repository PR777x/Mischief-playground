package com.mischief.launcher.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.Place
import com.mischief.launcher.launcherApp
import kotlinx.coroutines.launch

/** Type a city for the weather, or go back to the phone's location (null). */
@Composable
fun PlaceDialog(current: String, onPick: (Place?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(current) }
    var results by remember { mutableStateOf<List<Place>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun search() {
        if (query.isBlank()) return
        message = "Searching\u2026"
        scope.launch {
            runCatching { context.launcherApp.weather.findPlaces(query) }
                .onSuccess {
                    results = it
                    message = if (it.isEmpty()) "No places called \u201c${query.trim()}\u201d" else null
                }
                .onFailure { message = "Couldn't search. Check your connection." }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weather for") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("City") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                message?.let { Text(it, color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
                results.orEmpty().forEach { place ->
                    Text(
                        place.name,
                        color = Color.White,
                        fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(place) }.padding(vertical = 10.dp),
                    )
                }
                Text(
                    "Use where I am",
                    color = Subtle,
                    fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(null) }.padding(top = 14.dp, bottom = 4.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = ::search) { Text("Search") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
