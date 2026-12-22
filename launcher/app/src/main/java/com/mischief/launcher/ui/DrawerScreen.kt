package com.mischief.launcher.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import com.mischief.launcher.data.ContactSearch
import com.mischief.launcher.data.ContactHit
import com.mischief.launcher.data.Calculator
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Call
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.AppCategory
import com.mischief.launcher.data.DrawerTag
import com.mischief.launcher.data.DrawerView
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.notifications.AppNotification
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.launch

private const val ACTION_RECENT = "recent"
private const val ACTION_SETTINGS = "settings"
private const val ACTION_WEB = "web"

private sealed interface DrawerItem {
    val id: String

    data class Header(val letter: String) : DrawerItem {
        override val id: String get() = "h:$letter"
    }

    data class Title(val text: String) : DrawerItem {
        override val id: String get() = "t:$text"
    }

    data class App(val entry: AppEntry) : DrawerItem {
        override val id: String get() = "a:${entry.key}"
    }

    data class FolderItem(val folder: HomeEntry.FolderEntry) : DrawerItem {
        override val id: String get() = "f:${folder.folder.id}"
    }

    data class Calc(val expression: String, val answer: String) : DrawerItem {
        override val id: String get() = "calc"
    }

    data class Contact(val hit: ContactHit) : DrawerItem {
        override val id: String get() = "c:${hit.id}"
    }

    data class Action(val action: String, val label: String, val icon: ImageVector) : DrawerItem {
        override val id: String get() = "x:$action"
    }
}

private class DrawerModel(val items: List<DrawerItem>, val letterIndex: Map<String, Int>)

/** A-Z with letter headers (or by category), then folders, then launcher items. */
private fun browseModel(entries: List<AppEntry>, folders: List<HomeEntry.FolderEntry>, view: DrawerView): DrawerModel {
    val items = ArrayList<DrawerItem>()
    val index = LinkedHashMap<String, Int>()
    if (view == DrawerView.CATEGORIES) {
        // Categories in their set order, apps A-Z inside each. No letter strip.
        val groups = entries.groupBy { it.category }
        for (category in AppCategory.entries) {
            val apps = groups[category] ?: continue
            items += DrawerItem.Header(category.label)
            apps.forEach { items += DrawerItem.App(it) }
        }
    } else {
        val groups = entries.groupBy { sectionLetter(it.label) }
        // groupBy keeps the alphabetical order; move the "#" group to the end.
        for (letter in groups.keys.sortedBy { if (it == "#") 1 else 0 }) {
            index[letter] = items.size
            items += DrawerItem.Header(letter)
            groups.getValue(letter).forEach { items += DrawerItem.App(it) }
        }
    }
    if (folders.isNotEmpty()) {
        items += DrawerItem.Title("Folders")
        folders.forEach { items += DrawerItem.FolderItem(it) }
    }
    items += DrawerItem.Title("Launcher")
    items += DrawerItem.Action(ACTION_RECENT, "Recently installed", Icons.Default.Refresh)
    items += DrawerItem.Action(ACTION_SETTINGS, "Launcher settings", Icons.Default.Settings)
    return DrawerModel(items, index)
}

private fun searchModel(
    entries: List<AppEntry>,
    folders: List<HomeEntry.FolderEntry>,
    query: String,
    usage: Map<String, Int>,
    calculator: Boolean,
    contacts: List<ContactHit>,
): DrawerModel {
    val items = ArrayList<DrawerItem>()
    if (calculator) Calculator.evaluate(query)?.let { items += DrawerItem.Calc(query.trim(), Calculator.format(it)) }
    rankByQuery(entries, query, boost = { usage[it.key] ?: 0 }) { it.label }.forEach { items += DrawerItem.App(it) }
    rankByQuery(folders, query) { it.folder.name }.forEach { items += DrawerItem.FolderItem(it) }
    contacts.forEach { items += DrawerItem.Contact(it) }
    items += DrawerItem.Action(ACTION_WEB, "Search the web for \u201c${query.trim()}\u201d", Icons.Default.Search)
    return DrawerModel(items, emptyMap())
}

@Composable
fun DrawerScreen(
    entries: List<AppEntry>,
    folders: List<HomeEntry.FolderEntry>,
    notifications: Map<String, List<AppNotification>>,
    settings: LauncherSettings,
    suggestions: List<AppEntry>,
    usage: Map<String, Int>,
    insights: DrawerInsights?,
    insightActions: InsightActions,
    /** Apps focus mode is hiding: left out of the list, still found by search. */
    focusHidden: Set<String>,
    onDrawerViewChange: (DrawerView) -> Unit,
    isActive: Boolean,
    searchFocusToken: Int,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    onRecentClick: () -> Unit,
    onSettingsClick: () -> Unit,
    /** The user's own filters, pinned above the list. */
    tags: List<DrawerTag> = emptyList(),
    onSaveTag: (id: String?, name: String, apps: List<String>, category: String?) -> String = { _, _, _, _ -> "" },
    onDeleteTag: (String) -> Unit = {},
    onMoveTag: (String, Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    var editingTag by remember { mutableStateOf<DrawerTag?>(null) }
    var creatingTag by remember { mutableStateOf(false) }
    val activeTag = tags.firstOrNull { it.id == selectedTag }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var activeLetter by remember { mutableStateOf<String?>(null) }
    // The search bar can only take focus once it's "armed": by a touch on it, or when the
    // keyboard is meant to open on its own. Nothing else (Android restoring the last focus
    // after an app closes, or the pager settling) can bring the keyboard up.
    var searchArmed by remember { mutableStateOf(false) }
    fun dropSearchFocus() {
        searchArmed = false
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (query.isEmpty()) dropSearchFocus() }

    // Contacts are looked up a moment after typing stops, off the main thread.
    var contactHits by remember { mutableStateOf<List<ContactHit>>(emptyList()) }
    LaunchedEffect(query, settings.searchContacts) {
        if (!settings.searchContacts || query.trim().length < 2) { contactHits = emptyList(); return@LaunchedEffect }
        delay(150)
        contactHits = withContext(Dispatchers.IO) { ContactSearch.find(context, query) }
    }
    val model = remember(entries, folders, query, usage, focusHidden, settings.drawerView, activeTag, contactHits, settings.searchCalculator) {
        val visible = entries.filter { it.key !in focusHidden }
        when {
            query.isNotBlank() -> searchModel(entries, folders, query, usage, settings.searchCalculator, contactHits)
            activeTag != null -> browseModel(visible.inTag(activeTag), emptyList(), settings.drawerView)
            else -> browseModel(visible, folders, settings.drawerView)
        }
    }
    val showInsights = query.isBlank() && activeTag == null && insights != null

    // Leaving the drawer: start fresh next time.
    LaunchedEffect(isActive) {
        if (!isActive) {
            query = ""
            selectedTag = null
            dropSearchFocus()
            listState.scrollToItem(0)
        }
    }
    // Search-first: the keyboard opens with the drawer when that's turned on, and always
    // after a tap on the home search button. Each tap bumps the token once; only a token
    // this drawer hasn't seen yet counts, so one tap doesn't keep the keyboard coming back.
    var seenSearchToken by remember { mutableIntStateOf(searchFocusToken) }
    LaunchedEffect(isActive, searchFocusToken) {
        if (!isActive) return@LaunchedEffect
        val fromSearchButton = searchFocusToken != seenSearchToken
        seenSearchToken = searchFocusToken
        if (settings.openKeyboardInDrawer || fromSearchButton) {
            searchArmed = true
            withFrameNanos { } // let the bar become focusable first
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        } else {
            dropSearchFocus()
        }
    }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) listState.scrollToItem(0)
    }
    val hideKeyboardOnScroll = remember(keyboard) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) keyboard?.hide()
                return Offset.Zero
            }
        }
    }

    fun runAction(action: String) {
        when (action) {
            ACTION_RECENT -> onRecentClick()
            ACTION_SETTINGS -> onSettingsClick()
            ACTION_WEB -> LauncherActions.webSearch(context, query)
        }
    }

    fun copyAnswer(answer: String) {
        val clip = context.getSystemService(android.content.ClipboardManager::class.java)
        clip?.setPrimaryClip(android.content.ClipData.newPlainText("Answer", answer))
        Toast.makeText(context, "Copied $answer", Toast.LENGTH_SHORT).show()
    }

    fun openFirstResult() {
        when (val first = model.items.firstOrNull()) {
            is DrawerItem.App -> onAppClick(first.entry)
            is DrawerItem.FolderItem -> onFolderClick(first.folder)
            is DrawerItem.Calc -> copyAnswer(first.answer)
            is DrawerItem.Contact -> ContactSearch.open(context, first.hit)
            is DrawerItem.Action -> runAction(first.action)
            else -> Unit
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            // Sideways, the camera cutout and a side navigation bar would cover the letters.
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)),
    ) {
        if (query.isBlank()) {
            TagChipRow(
                tags = tags,
                selected = activeTag?.id,
                onSelect = { id ->
                    selectedTag = id
                    scope.launch { listState.scrollToItem(0) }
                },
                onEdit = { editingTag = it },
                onNew = { creatingTag = true },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    // While searching, the best match sits right above the search bar.
                    reverseLayout = query.isNotBlank(),
                    modifier = Modifier.weight(1f).fillMaxHeight().nestedScroll(hideKeyboardOnScroll),
                    contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp),
                ) {
                    // Suggestions sit above the A–Z list, and only while not searching.
                    if (showInsights && insights != null) {
                        insights.update?.let { update ->
                            item(key = "insight-update") {
                                UpdateCard(update, insights.updateStatus) { insightActions.onInstallUpdate(update) }
                            }
                        }
                        if (insights.showUsagePrompt) {
                            item(key = "insight-usage") {
                                UsagePromptCard(
                                    onAllow = insightActions.onAllowUsage,
                                    onDismiss = insightActions.onDismissPrompt,
                                    asked = insights.usageAsked,
                                    onAppPage = insightActions.onOpenAppPage,
                                )
                            }
                        }
                        if (insights.forHome.isNotEmpty()) {
                            item(key = "insight-home") {
                                HomeSuggestionsRow(insights.forHome, settings, insights.fromPhoneUsage, insightActions)
                            }
                        }
                        if (insights.unused.isNotEmpty()) {
                            item(key = "insight-unused") { UnusedAppsRow(insights, insightActions.onOpenUnused) }
                        }
                    }
                    if (query.isBlank()) {
                        item(key = "view-toggle") { DrawerViewToggle(settings.drawerView, onDrawerViewChange) }
                    }
                    items(model.items, key = { it.id }, contentType = { it::class }) { item ->
                        when (item) {
                            is DrawerItem.Header -> SectionLabel(item.letter, Modifier.padding(start = 28.dp, top = 18.dp, bottom = 2.dp))
                            is DrawerItem.Title -> SectionLabel(item.text, Modifier.padding(start = 28.dp, top = 28.dp, bottom = 2.dp))
                            is DrawerItem.App -> AppRow(
                                entry = item.entry,
                                settings = settings,
                                hasNotification = notifications[item.entry.notificationKey].orEmpty().isNotEmpty(),
                                onClick = { onAppClick(item.entry) },
                                onLongClick = { onAppLongClick(item.entry) },
                            )
                            is DrawerItem.FolderItem -> FolderRow(
                                folder = item.folder,
                                settings = settings,
                                hasNotification = item.folder.hasNotification(notifications),
                                onClick = { onFolderClick(item.folder) },
                                onLongClick = { onFolderLongClick(item.folder) },
                            )
                            is DrawerItem.Calc -> CalcRow(item, settings.textScale) { copyAnswer(item.answer) }
                            is DrawerItem.Contact -> ContactRow(
                                item.hit,
                                settings.textScale,
                                onClick = { ContactSearch.open(context, item.hit) },
                                onCall = item.hit.number?.let { n -> { ContactSearch.dial(context, n) } },
                            )
                            is DrawerItem.Action -> ActionRow(item.label, item.icon, settings.textScale) { runAction(item.action) }
                        }
                    }
                }
                if (query.isBlank() && settings.showLetterStrip && model.letterIndex.size > 1) {
                    AlphabetScroller(
                        letters = model.letterIndex.keys.toList(),
                        activeLetter = activeLetter,
                        onActiveLetterChange = { letter ->
                            activeLetter = letter
                            val index = letter?.let { model.letterIndex[it] }
                            // Insight cards and the A-Z / Categories switch sit above the list.
                            val offset = (if (showInsights) insights?.itemCount ?: 0 else 0) + 1
                            if (index != null) scope.launch { listState.scrollToItem(index + offset) }
                        },
                        modifier = Modifier.width((36 * settings.letterSize).coerceAtLeast(28f).dp).fillMaxHeight().padding(vertical = 24.dp),
                        size = settings.letterSize,
                        second = secondColor(settings, MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        if (query.isBlank() && settings.showQuickRow && suggestions.isNotEmpty()) {
            SuggestionRow(suggestions, settings, onAppClick, onAppLongClick)
        }
        editingTag?.let { tag ->
            TagEditorSheet(
                tag = tag,
                entries = entries,
                settings = settings,
                onSave = { name, apps, category -> onSaveTag(tag.id, name, apps, category); editingTag = null },
                onDelete = {
                    onDeleteTag(tag.id)
                    if (selectedTag == tag.id) selectedTag = null
                    editingTag = null
                },
                onMove = { by -> onMoveTag(tag.id, by) },
                onDismiss = { editingTag = null },
            )
        }
        if (creatingTag) {
            TagEditorSheet(
                tag = null,
                entries = entries,
                settings = settings,
                onSave = { name, apps, category ->
                    selectedTag = onSaveTag(null, name, apps, category)
                    creatingTag = false
                },
                onDelete = null,
                onMove = null,
                onDismiss = { creatingTag = false },
            )
        }
        SearchField(
            query = query,
            onQueryChange = { query = it },
            focusRequester = focusRequester,
            armed = searchArmed,
            onArm = { searchArmed = true },
            onGo = ::openFirstResult,
            onSettings = onSettingsClick,
            alpha = settings.drawerSearchAlpha,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

/** "A–Z | Categories" above the app list. */
@Composable
private fun DrawerViewToggle(view: DrawerView, onChange: (DrawerView) -> Unit) {
    Row(Modifier.padding(start = 22.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(DrawerView.AZ to "A\u2013Z", DrawerView.CATEGORIES to "Categories").forEach { (option, label) ->
            val selected = option == view
            Text(
                label,
                color = if (selected) Color.Black else Color.White.copy(alpha = 0.8f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(if (selected) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.1f), RoundedCornerShape(50))
                    .clickable { onChange(option) }
                    .semantics { this.selected = selected }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, shadow = TextShadow),
        modifier = modifier,
    )
}

@Composable
private fun ActionRow(label: String, icon: ImageVector, scale: Float, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 28.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size((30 * scale).dp).padding(3.dp))
        Spacer(Modifier.width(20.dp))
        Text(label, style = labelStyle(scale))
    }
}

/** "12 × 4 = 48": tap to copy the answer. */
@Composable
private fun CalcRow(item: DrawerItem.Calc, scale: Float, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 28.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${item.expression} equals ${item.answer}. Tap to copy." },
    ) {
        Text(item.expression + " =", color = Color.White.copy(alpha = 0.6f), fontSize = (14 * scale).sp)
        Text(item.answer, color = MaterialTheme.colorScheme.primary, fontSize = (30 * scale).sp, fontWeight = FontWeight.Light, maxLines = 1)
    }
}

/** A contact: their photo or initial, name and number; the phone button opens the dialer. */
@Composable
private fun ContactRow(hit: ContactHit, scale: Float, onClick: () -> Unit, onCall: (() -> Unit)?) {
    val context = LocalContext.current
    var photo by remember(hit.photo) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(hit.photo) {
        val uri = hit.photo ?: return@LaunchedEffect
        photo = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 28.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val size = (30 * scale).dp
        Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
            val p = photo
            if (p != null) androidx.compose.foundation.Image(p, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Text(hit.name.take(1).uppercase(), color = Color.White, fontSize = (14 * scale).sp)
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.name, style = labelStyle(scale), maxLines = 1)
            if (hit.number != null) Text(hit.number, color = Color.White.copy(alpha = 0.55f), fontSize = (13 * scale).sp, maxLines = 1)
        }
        if (onCall != null) {
            IconButton(onClick = onCall) { Icon(Icons.Default.Call, contentDescription = "Call ${hit.name}", tint = Color.White) }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    armed: Boolean,
    onArm: () -> Unit,
    onGo: () -> Unit,
    onSettings: () -> Unit,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().height(54.dp).pointerInput(Unit) {
            // Sees the finger before the text field does, so a tap arms it in time to focus.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                onArm()
            }
        },
        shape = RoundedCornerShape(27.dp),
        color = Color(0xFF1C1C1C).copy(alpha = alpha.coerceIn(0f, 1f)),
        // A see-through bar still needs an edge to read as a search box.
        border = if (alpha < 0.5f) BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 18.dp, end = 4.dp)) {
            Icon(Icons.Default.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text("Search apps", color = Color.White.copy(alpha = 0.45f), fontSize = 16.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                    modifier = Modifier.fillMaxWidth().focusProperties { canFocus = armed }.focusRequester(focusRequester),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color.White.copy(alpha = 0.7f))
                }
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Launcher settings", tint = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

/** Your most-used apps, as chips right above the search bar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionRow(
    apps: List<AppEntry>,
    settings: LauncherSettings,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        items(apps, key = { it.key }) { app ->
            Row(
                Modifier
                    .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(50))
                    .combinedClickable(onClick = { onAppClick(app) }, onLongClick = { onAppLongClick(app) })
                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.app, settings, 26.dp, showDot = false)
                Spacer(Modifier.width(8.dp))
                Text(app.label, color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}
