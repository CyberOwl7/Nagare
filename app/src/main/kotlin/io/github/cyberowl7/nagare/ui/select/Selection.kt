package io.github.cyberowl7.nagare.ui.select

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.ShowFlag
import io.github.cyberowl7.nagare.core.data.ShowFlags
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.components.ConfirmDialog
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.MenuItem
import io.github.cyberowl7.nagare.ui.components.MenuSheet
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.rememberLast
import javax.inject.Inject
import io.github.cyberowl7.nagare.ui.saving
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Shows picked by long presses (Discover, Activity, Library, a show page's rails), for the action card. */
class AnimeSelection {
    private val items = mutableStateMapOf<Int, Anime>()
    val active: Boolean get() = items.isNotEmpty()
    val shows: List<Anime> get() = items.values.toList()
    fun contains(id: Int) = id in items
    fun toggle(anime: Anime) {
        if (anime.id in items) items.remove(anime.id) else items[anime.id] = anime
    }
    fun clear() = items.clear()
}

/** The selection of the screen a poster or row is on; null where nothing can be selected. */
val LocalAnimeSelection = compositionLocalOf<AnimeSelection?> { null }

/**
 * Diagonal zebra stripes over the whole thumbnail when [on], so selected shows stand out at a glance. Put it after
 * the thumbnail's clip so the stripes follow its corners.
 */
fun Modifier.zebraStripes(on: Boolean, color: Color): Modifier = if (!on) this else drawWithContent {
    drawContent()
    drawRect(color.copy(alpha = 0.18f))
    val band = 6.dp.toPx()
    val step = band * 2.5f
    val h = size.height
    var x = -h
    while (x < size.width) {
        drawLine(color.copy(alpha = 0.5f), Offset(x, h), Offset(x + h, 0f), strokeWidth = band)
        x += step
    }
}

/** [zebraStripes] when [anime] is selected on this screen. */
@Composable
fun Modifier.selectionStripes(anime: Anime?): Modifier {
    val selected = anime != null && LocalAnimeSelection.current?.contains(anime.id) == true
    return zebraStripes(selected, MaterialTheme.colorScheme.primary)
}

/** The tick on a selected poster; an empty ring on the others while a selection is open. */
@Composable
fun SelectedMark(selected: Boolean, selecting: Boolean, modifier: Modifier = Modifier) {
    // Appears and goes at once: no zoom.
    if (!selecting) return
    Box(
        modifier.padding(6.dp).size(24.dp)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f), CircleShape)
            .border(2.dp, MaterialTheme.colorScheme.onPrimary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
    }
}

/** What the action card can do to shows. */
enum class ShowAction(val label: String, val icon: ImageVector, /** What it does, where there's room to say so. */ val hint: String? = null) {
    WATCHING("Watching", Icons.Filled.PlayCircle),
    WATCH_LATER("Watch later", Icons.Filled.WatchLater, "Adds it to Planning"),
    MARK_WATCHED("Mark watched", Icons.Filled.CheckCircle, "Every episode, and moves it to Completed"),
    REMOVE("Remove from library", Icons.Filled.Delete),
    REMIND("Remind me", Icons.Filled.NotificationsActive, "Alerts for its new episodes, in the library or not"),
    NO_REMINDERS("No reminders", Icons.Filled.NotificationsOff),
    IGNORE("Ignore", Icons.Filled.DoNotDisturbOn, "Out of Activity, and no alerts"),
    UNIGNORE("Stop ignoring", Icons.Filled.DoNotDisturbOn),
    HIDE("Hide", Icons.Filled.VisibilityOff, "Out of Discover and its search"),
    UNHIDE("Show again", Icons.Filled.Visibility),
}

data class ShowActionsState(
    val flags: ShowFlags = ShowFlags(),
    val statuses: Map<Int, ListStatus> = emptyMap(),
    /** AniList is linked and syncing: the card offers to keep a change local. */
    val linked: Boolean = false,
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
)

/**
 * Applies the action card's actions. List changes go to AniList too unless the card's switch says otherwise;
 * hide, ignore and reminders are Nagare's own.
 */
@HiltViewModel
class ShowActionsViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    accounts: AccountRepository,
) : ViewModel() {
    val state: StateFlow<ShowActionsState> = combine(
        settings.showFlags,
        library.statuses,
        combine(accounts.account, settings.settings) { a, s -> (a != null && !a.needsReauth && s.syncEnabled) to s.titleLanguage },
    ) { flags, statuses, (linked, lang) -> ShowActionsState(flags, statuses, linked, lang) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShowActionsState())

    /** The actions that make sense for [shows] as they are now. */
    fun available(shows: List<Anime>, s: ShowActionsState): List<ShowAction> {
        val ids = shows.map { it.id }
        fun all(set: Set<Int>) = ids.isNotEmpty() && ids.all { it in set }
        val statuses = ids.mapNotNull { s.statuses[it] }
        return buildList {
            if (statuses.size < ids.size || statuses.any { it != ListStatus.CURRENT }) add(ShowAction.WATCHING)
            if (statuses.size < ids.size || statuses.any { it != ListStatus.PLANNING }) add(ShowAction.WATCH_LATER)
            if (statuses.size < ids.size || statuses.any { it != ListStatus.COMPLETED }) add(ShowAction.MARK_WATCHED)
            if (statuses.isNotEmpty()) add(ShowAction.REMOVE)
            add(if (all(s.flags.remind)) ShowAction.NO_REMINDERS else ShowAction.REMIND)
            add(if (all(s.flags.ignored)) ShowAction.UNIGNORE else ShowAction.IGNORE)
            add(if (all(s.flags.hidden)) ShowAction.UNHIDE else ShowAction.HIDE)
        }
    }

    /** Runs to its end even when the screen closes right after, so a selection is never changed only in part. */
    fun apply(action: ShowAction, shows: List<Anime>, sync: Boolean) {
        val ids = shows.map { it.id }
        // Without a login the change waits for one, as an edit on the show's page does; the switch only shows with one.
        val toAniList = sync || !state.value.linked
        saving {
            withContext(NonCancellable) {
                when (action) {
                    ShowAction.WATCHING -> shows.forEach { library.setStatus(it, ListStatus.CURRENT, toAniList) }
                    ShowAction.WATCH_LATER -> shows.forEach { library.setStatus(it, ListStatus.PLANNING, toAniList) }
                    ShowAction.MARK_WATCHED -> shows.forEach { library.setStatus(it, ListStatus.COMPLETED, toAniList) }
                    ShowAction.REMOVE -> ids.forEach { library.remove(it, toAniList) }
                    ShowAction.REMIND -> settings.setShowFlag(ShowFlag.REMIND, ids, true)
                    ShowAction.NO_REMINDERS -> settings.setShowFlag(ShowFlag.REMIND, ids, false)
                    ShowAction.IGNORE -> settings.setShowFlag(ShowFlag.IGNORED, ids, true)
                    ShowAction.UNIGNORE -> settings.setShowFlag(ShowFlag.IGNORED, ids, false)
                    ShowAction.HIDE -> settings.setShowFlag(ShowFlag.HIDDEN, ids, true)
                    ShowAction.UNHIDE -> settings.setShowFlag(ShowFlag.HIDDEN, ids, false)
                }
            }
        }
    }
}

/** The actions for one show in a sheet of its own (a show page's "More actions"), closed by [onDone]. */
@Composable
fun ShowActionSheet(show: Anime?, title: String, visible: Boolean, onDone: () -> Unit, vm: ShowActionsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var sync by rememberSaveable { mutableStateOf(true) }
    var removing by remember { mutableStateOf<List<Anime>>(emptyList()) }
    if (removing.isNotEmpty()) {
        RemoveShowsDialog(removing.size, title, onAniList = state.linked && sync, onDismiss = { removing = emptyList() }) {
            vm.apply(ShowAction.REMOVE, removing, sync)
        }
    }
    MenuSheet(visible && show != null, onDismissRequest = onDone, title = title) {
        val shows = listOfNotNull(rememberLast(show))
        // As they were when it opened: a choice changes what applies, while the sheet is still sliding away.
        val actions = remember { vm.available(shows, state) }
        actions.forEach { action ->
            MenuItem(
                text = {
                    Column {
                        Text(action.label)
                        action.hint?.let { QuietText(it) }
                    }
                },
                onClick = {
                    if (action == ShowAction.REMOVE) removing = shows else vm.apply(action, shows, sync)
                    onDone()
                },
                leadingIcon = { Icon(action.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
        }
        if (state.linked) SyncSwitch(sync, { sync = it }, Modifier.padding(horizontal = 24.dp))
    }
}

/** Asks before [count] shows ([title], when it's one) leave the library: their status, score and progress go with them. */
@Composable
fun RemoveShowsDialog(count: Int, title: String, onAniList: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDialog(
        title = if (count == 1) "Remove from library?" else "Remove $count shows from library?",
        text = (if (count == 1) "$title leaves your library" else "They leave your library") +
            (if (onAniList) " and your AniList" else "") + if (count == 1) ", with its score and episode count." else ", with their scores and episode counts.",
        confirm = "Remove",
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/** Whether list changes go to AniList too. */
@Composable
internal fun SyncSwitch(sync: Boolean, onSync: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        Modifier.fillMaxWidth().toggleable(sync, role = Role.Switch, onValueChange = onSync).then(modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Also update AniList", style = MaterialTheme.typography.bodyMedium)
            QuietText(if (sync) "List changes sync to your AniList" else "List changes stay in Nagare")
        }
        Switch(checked = sync, onCheckedChange = null)
    }
}

/**
 * The floating card for [shows]: how many are picked, the actions that apply, and (with AniList linked) whether list
 * changes go to AniList too (on by default). [onDone] runs after an action, and from the close button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShowActionCard(
    shows: List<Anime>,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    vm: ShowActionsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var sync by rememberSaveable { mutableStateOf(true) }
    var removing by remember { mutableStateOf(false) }
    if (removing && shows.isNotEmpty()) {
        val title = shows.first().title.preferred(state.titleLanguage)
        RemoveShowsDialog(shows.size, title, onAniList = state.linked && sync, onDismiss = { removing = false }) {
            vm.apply(ShowAction.REMOVE, shows, sync)
            onDone()
        }
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        modifier = modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (shows.size == 1) "1 show selected" else "${shows.size} shows selected",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                HintIconButton(Icons.Filled.Close, "Clear selection", onDone)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 8.dp)) {
                vm.available(shows, state).forEach { action ->
                    AssistChip(
                        onClick = {
                            if (action == ShowAction.REMOVE) {
                                removing = true
                            } else {
                                vm.apply(action, shows, sync)
                                onDone()
                            }
                        },
                        label = { Text(action.label) },
                        leadingIcon = { Icon(action.icon, null, Modifier.size(AssistChipDefaults.IconSize)) },
                        colors = AssistChipDefaults.assistChipColors(leadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                }
            }
            if (state.linked) SyncSwitch(sync, { sync = it }, Modifier.padding(end = 8.dp))
        }
    }
}

/**
 * A row for [anime]: tapping opens it ([onOpen]), a long press selects it, and while a selection is open a tap
 * selects or unselects it. Selected rows are tinted.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.selectableShow(anime: Anime?, onOpen: () -> Unit): Modifier {
    val selection = LocalAnimeSelection.current
    val selected = anime != null && selection?.contains(anime.id) == true
    val tint = MaterialTheme.colorScheme.secondaryContainer
    return this
        .then(if (selected) Modifier.background(tint) else Modifier)
        .combinedClickable(
            onClick = { if (anime != null && selection?.active == true) selection.toggle(anime) else onOpen() },
            onLongClick = if (anime != null && selection != null) ({ selection.toggle(anime) }) else null,
            onLongClickLabel = if (selection != null) "Select" else null,
        )
}
