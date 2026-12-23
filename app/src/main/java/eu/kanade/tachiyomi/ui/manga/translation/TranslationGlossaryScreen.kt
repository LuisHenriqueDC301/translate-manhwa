package eu.kanade.tachiyomi.ui.manga.translation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.components.AppBar
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mihon.core.navigation.LocalNavigator
import mihon.domain.translation.interactor.DeleteGlossaryEntry
import mihon.domain.translation.interactor.GetSeriesSummary
import mihon.domain.translation.interactor.GetTranslationGlossary
import mihon.domain.translation.interactor.SaveGlossaryEntry
import mihon.domain.translation.interactor.SaveSeriesSummary
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.SeriesSummary
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Close
import mihon.translation.TranslationPreferences
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.shouldExpandFAB

@Composable
fun TranslationGlossaryScreen(mangaId: Long) {
    val navigator = LocalNavigator.current
    val viewModel = assistedMetroViewModel<TranslationGlossaryViewModel, TranslationGlossaryViewModel.Factory> {
        create(mangaId = mangaId)
    }
    val state by viewModel.state.collectAsState()
    var editingEntry by remember { mutableStateOf<GlossaryEntry?>(null) }
    var editingSummary by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(MR.strings.action_translation_glossary),
                navigateUp = navigator::pop,
                scrollBehavior = it,
            )
        },
        floatingActionButton = {
            SmallExtendedFloatingActionButton(
                text = { Text(text = stringResource(MR.strings.translation_glossary_add_term)) },
                icon = { Icon(imageVector = MaterialSymbols.Rounded.Add, contentDescription = null) },
                onClick = { editingEntry = viewModel.newEntry() },
                expanded = listState.shouldExpandFAB(),
            )
        },
    ) { contentPadding ->
        val loaded = state
        if (loaded == null) {
            LoadingScreen()
            return@Scaffold
        }
        LazyColumn(
            state = listState,
            contentPadding = contentPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SummaryCard(summary = loaded.summary, onEdit = { editingSummary = true })
            }
            item {
                IgnoredTermsSection(
                    terms = loaded.ignoredTerms,
                    onAdd = viewModel::addIgnoredTerm,
                    onRemove = viewModel::removeIgnoredTerm,
                )
            }
            item {
                Text(
                    text = stringResource(MR.strings.translation_glossary_terms),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (loaded.glossary.isEmpty()) {
                item { Text(text = stringResource(MR.strings.translation_glossary_empty)) }
            }
            items(loaded.glossary, key = { it.id }) { entry ->
                GlossaryRow(entry = entry, onClick = { editingEntry = entry })
            }
        }
    }

    editingEntry?.let { entry ->
        GlossaryEntryDialog(
            entry = entry,
            onDismiss = { editingEntry = null },
            onSave = {
                viewModel.save(it)
                editingEntry = null
            },
            onDelete = {
                viewModel.delete(entry)
                editingEntry = null
            },
        )
    }
    if (editingSummary) {
        SummaryDialog(
            summary = state?.summary?.summary.orEmpty(),
            onDismiss = { editingSummary = false },
            onSave = {
                viewModel.saveSummary(it)
                editingSummary = false
            },
        )
    }
}

@Composable
private fun SummaryCard(summary: SeriesSummary?, onEdit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(MR.strings.translation_glossary_summary),
            style = MaterialTheme.typography.titleMedium,
        )
        summary?.throughChapter?.let { chapter ->
            Text(
                text = stringResource(MR.strings.translation_glossary_summary_through, chapter.chapterLabel()),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            text =
            summary?.summary?.takeIf { it.isNotBlank() }
                ?: stringResource(MR.strings.translation_glossary_summary_empty),
        )
    }
}

@Composable
private fun IgnoredTermsSection(terms: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(MR.strings.translation_glossary_ignored),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(MR.strings.translation_glossary_ignored_summary),
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            terms.forEach { term ->
                InputChip(
                    selected = false,
                    onClick = { onRemove(term) },
                    label = { Text(text = term) },
                    trailingIcon = { Icon(imageVector = MaterialSymbols.Rounded.Close, contentDescription = null) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text(text = stringResource(MR.strings.translation_glossary_ignored_word)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    onAdd(input)
                    input = ""
                },
                enabled = input.isNotBlank(),
            ) {
                Text(text = stringResource(MR.strings.action_add))
            }
        }
    }
}

@Composable
private fun GlossaryRow(entry: GlossaryEntry, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Text(text = "${entry.sourceTerm} → ${entry.translation}", style = MaterialTheme.typography.bodyLarge)
        val details = buildList {
            add(stringResource(entry.kind.label))
            if (entry.mainCharacter) add(stringResource(MR.strings.translation_glossary_main_character))
            add(
                stringResource(
                    if (entry.origin == GlossaryOrigin.User) {
                        MR.strings.translation_glossary_by_user
                    } else {
                        MR.strings.translation_glossary_automatic
                    },
                ),
            )
            if (entry.locked) add(stringResource(MR.strings.translation_glossary_locked))
        }
        Text(
            text = details.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (entry.note.isNotBlank()) {
            Text(text = entry.note, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun GlossaryEntryDialog(
    entry: GlossaryEntry,
    onDismiss: () -> Unit,
    onSave: (GlossaryEntry) -> Unit,
    onDelete: () -> Unit,
) {
    var sourceTerm by remember { mutableStateOf(entry.sourceTerm) }
    var translation by remember { mutableStateOf(entry.translation) }
    var note by remember { mutableStateOf(entry.note) }
    var kind by remember { mutableStateOf(entry.kind) }
    var locked by remember { mutableStateOf(entry.locked) }
    var mainCharacter by remember { mutableStateOf(entry.mainCharacter) }
    val isNew = entry.id == 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (isNew) MR.strings.translation_glossary_add_term else MR.strings.translation_glossary_edit_term,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = sourceTerm,
                    onValueChange = { sourceTerm = it },
                    label = { Text(text = stringResource(MR.strings.translation_glossary_source)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = translation,
                    onValueChange = { translation = it },
                    label = { Text(text = stringResource(MR.strings.translation_glossary_translation)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(text = stringResource(MR.strings.translation_glossary_note)) },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlossaryKind.entries.forEach { entryKind ->
                        FilterChip(
                            selected = entryKind == kind,
                            onClick = { kind = entryKind },
                            label = { Text(text = stringResource(entryKind.label)) },
                        )
                    }
                }
                SwitchRow(
                    title = stringResource(MR.strings.translation_glossary_main_character),
                    checked = mainCharacter,
                    onCheckedChange = { mainCharacter = it },
                )
                SwitchRow(
                    title = stringResource(MR.strings.translation_glossary_locked),
                    subtitle = stringResource(MR.strings.translation_glossary_locked_summary),
                    checked = locked,
                    onCheckedChange = { locked = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        entry.copy(
                            sourceTerm = sourceTerm,
                            translation = translation,
                            note = note,
                            kind = kind,
                            locked = locked,
                            mainCharacter = mainCharacter,
                        ),
                    )
                },
                enabled = sourceTerm.isNotBlank() && translation.isNotBlank(),
            ) {
                Text(text = stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            Row {
                if (!isNew) {
                    TextButton(onClick = onDelete) {
                        Text(text = stringResource(MR.strings.action_delete))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            }
        },
    )
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title)
            if (subtitle != null) Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SummaryDialog(summary: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(summary) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.translation_glossary_edit_summary)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 6,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) {
                Text(text = stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}

private val GlossaryKind.label: StringResource
    get() = when (this) {
        GlossaryKind.Character -> MR.strings.translation_glossary_kind_character
        GlossaryKind.Place -> MR.strings.translation_glossary_kind_place
        GlossaryKind.Technique -> MR.strings.translation_glossary_kind_technique
        GlossaryKind.Other -> MR.strings.translation_glossary_kind_other
    }

private fun Double.chapterLabel(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()

@AssistedInject
class TranslationGlossaryViewModel(
    @Assisted private val mangaId: Long,
    getTranslationGlossary: GetTranslationGlossary,
    getSeriesSummary: GetSeriesSummary,
    translationPreferences: TranslationPreferences,
    private val saveGlossaryEntry: SaveGlossaryEntry,
    private val deleteGlossaryEntry: DeleteGlossaryEntry,
    private val saveSeriesSummary: SaveSeriesSummary,
) : ViewModel() {

    @Immutable
    data class State(
        val glossary: List<GlossaryEntry>,
        val summary: SeriesSummary?,
        val ignoredTerms: List<String>,
    )

    private val ignoredTerms = translationPreferences.ignoredTerms(mangaId)

    val state: StateFlow<State?> = combine(
        getTranslationGlossary.subscribe(mangaId),
        getSeriesSummary.subscribe(mangaId),
        ignoredTerms.changes(),
    ) { glossary, summary, ignored ->
        State(glossary, summary, ignored.sortedBy { it.lowercase() })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun addIgnoredTerm(term: String) {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return
        ignoredTerms.set(ignoredTerms.get() + trimmed)
    }

    fun removeIgnoredTerm(term: String) {
        ignoredTerms.set(ignoredTerms.get() - term)
    }

    fun newEntry() = GlossaryEntry(
        id = 0,
        mangaId = mangaId,
        sourceTerm = "",
        translation = "",
        kind = GlossaryKind.Character,
        note = "",
        origin = GlossaryOrigin.User,
        locked = true,
        mainCharacter = false,
    )

    fun save(entry: GlossaryEntry) {
        viewModelScope.launch { saveGlossaryEntry.await(entry) }
    }

    fun delete(entry: GlossaryEntry) {
        viewModelScope.launch { deleteGlossaryEntry.await(entry.id) }
    }

    fun saveSummary(summary: String) {
        viewModelScope.launch {
            val throughChapter = state.value?.summary?.throughChapter
            saveSeriesSummary.await(SeriesSummary(mangaId, summary, throughChapter))
        }
    }

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaId: Long): TranslationGlossaryViewModel
    }
}
