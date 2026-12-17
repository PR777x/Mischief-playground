package com.mischief.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.update.UpdateInfo
import com.mischief.launcher.update.UpdateStatus

/** What the top of the drawer suggests, when it isn't searching. */
data class DrawerInsights(
    /** Ask for usage access (not granted, and the user hasn't said "Not now"). */
    val showUsagePrompt: Boolean,
    /** Suggestions come from phone-wide usage, not only from opens in this launcher. */
    val fromPhoneUsage: Boolean,
    val forHome: List<HomeSuggestion<AppEntry>>,
    val unused: List<UnusedApp<AppEntry>>,
    /** The user already tried "Turn on": if it's still off, the phone is probably blocking it. */
    val usageAsked: Boolean = false,
    val update: UpdateInfo? = null,
    val updateStatus: UpdateStatus = UpdateStatus.Idle,
) {
    /** How many list items the insights take, ahead of the A–Z list. */
    val itemCount: Int
        get() = listOf(update != null, showUsagePrompt, forHome.isNotEmpty(), unused.isNotEmpty()).count { it }

    val unusedBytes: Long?
        get() = unused.mapNotNull { it.sizeBytes }.takeIf { it.isNotEmpty() }?.sum()
}

class InsightActions(
    val onInstallUpdate: (UpdateInfo) -> Unit,
    val onOpenAppPage: () -> Unit,
    val onAllowUsage: () -> Unit,
    val onDismissPrompt: () -> Unit,
    val onAddToHome: (AppEntry) -> Unit,
    val onDismissSuggestion: (AppEntry) -> Unit,
    val onAppLongClick: (AppEntry) -> Unit,
    val onOpenUnused: () -> Unit,
)

private val Subtle = Color.White.copy(alpha = 0.6f)
private val Card = Color.White.copy(alpha = 0.08f)

@Composable
private fun InsightHeader(title: String, subtitle: String?) {
    Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 14.dp, bottom = 8.dp)) {
        Text(
            title,
            style = TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, shadow = TextShadow),
        )
        if (subtitle != null) Text(subtitle, color = Subtle, fontSize = 13.sp)
    }
}

/** "Update ready", with an Install button and its progress. */
@Composable
fun UpdateCard(update: UpdateInfo, status: UpdateStatus, onInstall: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
            .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 6.dp),
    ) {
        Text("Update ready: ${update.versionName}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (update.notes.isNotBlank()) {
            Text(update.notes, color = Subtle, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, end = 8.dp))
        }
        val statusText = updateStatusText(status)
        if (statusText.isNotEmpty()) {
            Text(statusText, color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, end = 8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            // A way out if installing from here doesn't work on this phone: download it in the browser.
            if ((status is UpdateStatus.HandedOff || status is UpdateStatus.Failed) && update.pageUrl.isNotBlank()) {
                val context = LocalContext.current
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("Get it from GitHub") }
            }
            val busy = status is UpdateStatus.Downloading || status is UpdateStatus.Installing
            Button(onClick = onInstall, enabled = !busy) {
                Text(
                    when {
                        busy -> "Installing\u2026"
                        status is UpdateStatus.HandedOff || status is UpdateStatus.Failed -> "Try again"
                        else -> "Install"
                    },
                )
            }
        }
    }
}

/** One line on how an update is going, for the drawer card and Customize. */
fun updateStatusText(status: UpdateStatus): String = when (status) {
    UpdateStatus.Idle, UpdateStatus.UpToDate -> ""
    UpdateStatus.Checking -> "Checking\u2026"
    is UpdateStatus.Downloading -> "Downloading ${(status.progress * 100).toInt()}%"
    UpdateStatus.Installing -> "Handing it to Android\u2026"
    UpdateStatus.HandedOff -> "Tap Update in Android's installer. If nothing changes, try again or get it from GitHub."
    UpdateStatus.NeedsInstallPermission -> "Allow installs from this app first, then tap Install again"
    is UpdateStatus.Failed -> status.message
}

/**
 * Asks for usage access, with a way to say no. After one try that didn't take, it explains
 * Android's "restricted settings" block for apps installed from a file, and how to lift it.
 */
@Composable
fun UsagePromptCard(onAllow: () -> Unit, onDismiss: () -> Unit, asked: Boolean = false, onAppPage: () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(Card, RoundedCornerShape(20.dp))
            .padding(start = 18.dp, end = 10.dp, top = 16.dp, bottom = 6.dp),
    ) {
        Text(if (asked) "Switch greyed out?" else "Smarter suggestions", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            if (asked) {
                "Android blocks this for apps installed from a file. Open the app page, tap \u22ee " +
                    "in the corner, choose \u201cAllow restricted settings\u201d and confirm. Then tap Try again."
            } else {
                "Turn on Usage access and the drawer can suggest apps for your home screen " +
                    "and point out the ones you never open. It all stays on your phone."
            },
            color = Subtle,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 4.dp, end = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Not now") }
            Spacer(Modifier.width(4.dp))
            if (asked) {
                TextButton(onClick = onAppPage) { Text("App page") }
                Spacer(Modifier.width(4.dp))
                Button(onClick = onAllow) { Text("Try again") }
            } else {
                Button(onClick = onAllow) { Text("Turn on") }
            }
        }
    }
}

/** Your most-used apps that aren't on the home screen: tap one to add it there. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeSuggestionsRow(
    suggestions: List<HomeSuggestion<AppEntry>>,
    settings: LauncherSettings,
    fromPhoneUsage: Boolean,
    actions: InsightActions,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()) {
        InsightHeader(
            "Suggested for home",
            if (fromPhoneUsage) "What you've used most in the last 2 weeks" else "What you open most from here",
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(suggestions, key = { it.item.key }) { s ->
                Box(
                    Modifier
                        .width(96.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Card)
                        .combinedClickable(
                            onClick = { actions.onAddToHome(s.item) },
                            onLongClick = { actions.onAppLongClick(s.item) },
                        ),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp, start = 8.dp, end = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppIcon(s.item.app, settings, 44.dp, showDot = false)
                        Text(
                            s.item.label,
                            color = Color.White,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(usageLabel(s.opens, s.minutes), color = Subtle, fontSize = 11.sp, maxLines = 1)
                        Row(
                            Modifier.padding(top = 6.dp).background(accent.copy(alpha = 0.18f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                            Text("Add", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Don't suggest ${s.item.label}",
                        tint = Subtle,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .clickable { actions.onDismissSuggestion(s.item) }
                            .padding(4.dp)
                            .size(14.dp),
                    )
                }
            }
        }
    }
}

/** One line in the drawer: how many apps you never open, and how much space they take. */
@Composable
fun UnusedAppsRow(insights: DrawerInsights, onClick: () -> Unit) {
    val count = insights.unused.size
    val bytes = insights.unusedBytes
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(Card, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Delete, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("Unused apps", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(
                buildString {
                    append(if (count == 1) "1 app" else "$count apps")
                    append(" not opened in $UNUSED_AFTER_DAYS+ days")
                    if (bytes != null) append(" \u00b7 ${formatBytes(bytes)}")
                },
                color = Subtle,
                fontSize = 13.sp,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Subtle)
    }
}

/** The apps you never open, each with Keep and Uninstall. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnusedAppsSheet(
    apps: List<UnusedApp<AppEntry>>,
    settings: LauncherSettings,
    now: Long,
    onDismiss: () -> Unit,
    onUninstall: (AppEntry) -> Unit,
    onKeep: (AppEntry) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Text(
            "Unused apps",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
        )
        val total = apps.mapNotNull { it.sizeBytes }.takeIf { it.isNotEmpty() }?.sum()
        Text(
            "Not opened in $UNUSED_AFTER_DAYS days or more" +
                (if (total != null) ". Removing them all frees about ${formatBytes(total)}" else "") +
                ". You can reinstall any of them later. \u201cKeep\u201d takes an app off this list.",
            color = Subtle,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
        )
        if (apps.isEmpty()) {
            Text(
                "Nothing left here. Nice and tidy.",
                color = Subtle,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
            )
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 560.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            items(apps, key = { it.item.key }) { u ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(u.item.app, settings, 40.dp, showDot = false)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(u.item.label, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            unusedLabel(u.lastUsed, now) + (u.sizeBytes?.let { " \u00b7 ${formatBytes(it)}" } ?: ""),
                            color = Subtle,
                            fontSize = 13.sp,
                        )
                    }
                    TextButton(onClick = { onKeep(u.item) }) { Text("Keep", color = Subtle) }
                    TextButton(onClick = { onUninstall(u.item) }) { Text("Uninstall") }
                }
            }
        }
    }
}
