package eu.kanade.presentation.more.settings.screen.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.TranslationSettingsRoute
import mihon.translation.ApiKeyStore
import mihon.translation.ClaudeTranslator
import mihon.translation.TranslationEffort
import mihon.translation.TranslationException
import mihon.translation.TranslationModel
import mihon.translation.TranslationPreferences
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.util.collectAsState
import tachiyomi.presentation.core.util.plus

@Composable
fun TranslationSettingsScreen() {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<TranslationSettingsViewModel>()
    val state by viewModel.state.collectAsState()
    val model by viewModel.preferences.model.collectAsState()
    val effort by viewModel.preferences.effort.collectAsState()
    val keyInput = rememberTextFieldState()

    Scaffold(
        topBar = {
            AppBar(
                title = TranslationSettingsRoute.TITLE,
                navigateUp = navigator::pop,
                scrollBehavior = it,
            )
        },
    ) { contentPadding ->
        LazyColumn(
            contentPadding = contentPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = "Pages are translated by Claude on your own Anthropic API key, which you pay for. " +
                        "The key is stored encrypted on this device and left out of backups.",
                )
            }
            item {
                if (state.hasKey) {
                    Text(text = "A key is saved.", style = MaterialTheme.typography.titleSmall)
                } else {
                    Text(text = "No key saved.", style = MaterialTheme.typography.titleSmall)
                }
            }
            item {
                OutlinedSecureTextField(
                    state = keyInput,
                    label = { Text(text = "Anthropic API key") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.saveKey(keyInput.text.toString().trim())
                            keyInput.clearText()
                        },
                        enabled = keyInput.text.isNotBlank(),
                    ) {
                        Text(text = "Save key")
                    }
                    OutlinedButton(onClick = viewModel::testKey, enabled = state.hasKey && !state.isTesting) {
                        Text(text = "Test key")
                    }
                    OutlinedButton(onClick = viewModel::removeKey, enabled = state.hasKey) {
                        Text(text = "Remove")
                    }
                }
            }
            state.message?.let { message ->
                item { Text(text = message) }
            }
            item { Text(text = "Model", style = MaterialTheme.typography.titleSmall) }
            items(TranslationModel.entries) { entry ->
                ChoiceRow(
                    label = "${entry.label} (${entry.priceLabel})",
                    selected = entry == model,
                    onClick = { viewModel.preferences.model.set(entry) },
                )
            }
            item { Text(text = "Effort", style = MaterialTheme.typography.titleSmall) }
            items(TranslationEffort.entries) { entry ->
                ChoiceRow(
                    label = entry.name,
                    selected = entry == effort,
                    onClick = { viewModel.preferences.effort.set(entry) },
                )
            }
            item {
                Text(
                    text = "Higher effort thinks more before translating, which costs more and takes longer.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = label)
    }
}

private val TranslationModel.priceLabel: String
    get() = when (this) {
        TranslationModel.Opus -> "$4 / $20 per million tokens"
        TranslationModel.Sonnet -> "$2 / $10 per million tokens"
        TranslationModel.Haiku -> "$0.10 / $0.50 per million tokens"
    }

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class TranslationSettingsViewModel(
    private val apiKeyStore: ApiKeyStore,
    val preferences: TranslationPreferences,
) : ViewModel() {

    @Immutable
    data class State(
        val hasKey: Boolean = false,
        val isTesting: Boolean = false,
        val message: String? = null,
    )

    val state: StateFlow<State>
        field = MutableStateFlow(State())

    init {
        viewModelScope.launch {
            val hasKey = apiKeyStore.hasKey()
            state.update { it.copy(hasKey = hasKey) }
        }
    }

    fun saveKey(apiKey: String) {
        viewModelScope.launch {
            apiKeyStore.save(apiKey)
            state.update { it.copy(hasKey = true, message = "Key saved.") }
        }
    }

    fun removeKey() {
        viewModelScope.launch {
            apiKeyStore.clear()
            state.update { it.copy(hasKey = false, message = "Key removed.") }
        }
    }

    fun testKey() {
        state.update { it.copy(isTesting = true, message = "Testing the key…") }
        viewModelScope.launch {
            val model = preferences.model.get()
            val message = try {
                val apiKey = apiKeyStore.get() ?: error("No key saved")
                ClaudeTranslator(apiKey).use { it.checkKey(model) }
                "The key works and can use ${model.label}."
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                "The key didn't work. ${e.message}"
            } catch (e: Exception) {
                "The key couldn't be tested: ${e.message}"
            }
            state.update { it.copy(isTesting = false, message = message) }
        }
    }
}
