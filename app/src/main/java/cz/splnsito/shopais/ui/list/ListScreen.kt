package cz.splnsito.shopais.ui.list

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Mic
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.splnsito.shopais.AppContainer
import cz.splnsito.shopais.data.local.ItemEntity
import cz.splnsito.shopais.data.repo.ItemDraft
import cz.splnsito.shopais.domain.Categories
import cz.splnsito.shopais.ui.components.EmptyState
import cz.splnsito.shopais.ui.components.SyncBanner
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private sealed interface Editing {
    data object New : Editing
    data class Existing(val item: ItemEntity) : Editing
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(c: AppContainer, listId: String, back: () -> Unit) {
    val list by c.shopping.observeList(listId).collectAsStateWithLifecycle(null)
    val items by c.shopping.observeItems(listId).collectAsStateWithLifecycle(emptyList())
    val teamId = list?.teamId
    val members by remember(teamId) { teamId?.let { c.teams.observeMembers(it) } ?: flowOf(emptyList()) }
        .collectAsStateWithLifecycle(emptyList())
    val names = members.associate { it.userId to it.displayName }
    val sync by c.syncEngine.state.collectAsStateWithLifecycle()
    val pending by c.shopping.observePendingCount().collectAsStateWithLifecycle(0)
    var quick by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var showBought by rememberSaveable { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(listId) { c.externalAdd.rememberOpenedList(listId) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        val l = list
        if (!text.isNullOrBlank() && l != null) scope.launch {
            snackbar.showSnackbar(c.externalAdd.add(text, l.name))
        }
    }

    // Seznam byl smazán (místně nebo jiným členem) → zpět.
    if (list?.deletedAt != null) { back(); return }

    val toBuy = items.filter { !it.isBought }.sortedWith(compareBy({ Categories.order(it.category) }, { it.createdAt }))
    val bought = items.filter { it.isBought }.sortedByDescending { it.boughtAt ?: it.updatedAt }

    fun delete(item: ItemEntity) = scope.launch {
        c.shopping.deleteItem(item.id)
        val r = snackbar.showSnackbar("Smazáno: ${item.name}", actionLabel = "Zpět", duration = SnackbarDuration.Short)
        if (r == SnackbarResult.ActionPerformed && !c.shopping.undoDelete(item.id)) {
            snackbar.showSnackbar("Smazání už bylo odesláno a nejde vrátit.")
        }
    }

    fun addQuick() {
        val l = list ?: return
        if (quick.isBlank()) return
        val p = QuickAddParser.parse(quick)
        scope.launch { c.shopping.addItem(l, ItemDraft(p.name, p.quantity, p.unit, null, null)) }
        quick = ""
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(list?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp, 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        quick, { quick = it.take(200) }, Modifier.weight(1f),
                        placeholder = { Text("Přidat… (např. 2 kg jablka)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addQuick() }),
                        trailingIcon = {
                            Row {
                                IconButton({
                                    runCatching {
                                        voice.launch(
                                            android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "cs-CZ")
                                                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Co přidat?"),
                                        )
                                    }
                                }) { Icon(Icons.Default.Mic, "Přidat hlasem") }
                                IconButton({ editing = Editing.New }) { Icon(Icons.Default.Tune, "Podrobné zadání") }
                            }
                        },
                        shape = MaterialTheme.shapes.large,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(::addQuick, enabled = quick.isNotBlank()) { Icon(Icons.Default.Add, "Přidat") }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SyncBanner(sync.offline, pending)
            if (items.isEmpty()) {
                EmptyState("🛒", "Seznam je prázdný", "Napište dole, co je potřeba koupit. Ostatní členové to uvidí hned.")
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize().animateContentSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                var lastCategory: String? = "__none__"
                toBuy.forEach { item ->
                    val cat = Categories.get(item.category)
                    if (cat.code != lastCategory) {
                        lastCategory = cat.code
                        item(key = "h-${cat.code}") { SectionHeader("${cat.emoji}  ${cat.label}") }
                    }
                    item(key = item.id) {
                        SwipeItem(item, names, onToggle = { scope.launch { c.shopping.setBought(item.id, true) } },
                            onOpen = { editing = Editing.Existing(item) }, onDelete = { delete(item) })
                    }
                }
                if (toBuy.isEmpty()) item(key = "done") {
                    Text("Vše koupeno 🎉", Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (bought.isNotEmpty()) {
                    item(key = "h-bought") {
                        Row(
                            Modifier.fillMaxWidth().clickable { showBought = !showBought }.padding(16.dp, 16.dp, 16.dp, 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Koupeno (${bought.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Icon(if (showBought) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (showBought) items(bought, key = { it.id }) { item ->
                        SwipeItem(item, names, onToggle = { scope.launch { c.shopping.setBought(item.id, false) } },
                            onOpen = { editing = Editing.Existing(item) }, onDelete = { delete(item) })
                    }
                }
            }
        }
    }

    when (val e = editing) {
        null -> Unit
        Editing.New -> ItemEditorSheet(null, null, { editing = null }, { draft ->
            editing = null
            list?.let { l -> scope.launch { c.shopping.addItem(l, draft) } }
        }, null)
        is Editing.Existing -> ItemEditorSheet(e.item, authorLine(e.item, names), { editing = null }, { draft ->
            editing = null
            scope.launch { c.shopping.updateItem(e.item.id, draft) }
        }, { editing = null; delete(e.item) })
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp))
}

private fun authorLine(item: ItemEntity, names: Map<String, String>): String {
    val added = "Přidal(a): ${item.createdBy?.let { names[it] ?: "bývalý člen" } ?: "?"}"
    val bought = if (item.isBought) " · koupil(a): ${item.boughtBy?.let { names[it] ?: "bývalý člen" } ?: "?"}" else ""
    return added + bought
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeItem(item: ItemEntity, names: Map<String, String>, onToggle: () -> Unit, onOpen: () -> Unit, onDelete: () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onDelete() },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { Icon(Icons.Default.Delete, "Smazat", tint = MaterialTheme.colorScheme.onErrorContainer) }
        },
    ) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(item.isBought, { onToggle() }, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.secondary))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (item.isBought) TextDecoration.LineThrough else null,
                        color = if (item.isBought) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                    val sub = buildList {
                        item.note?.let { add(it) }
                        if (item.isBought) add("koupil(a) ${item.boughtBy?.let { names[it] } ?: "?"}")
                        else item.createdBy?.let { names[it] }?.let { add("přidal(a) $it") }
                    }.joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val qty = formatQuantity(item.quantity, item.unit)
                if (qty.isNotEmpty()) Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(qty, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                if (item.isNew || item.dirtyFields.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.padding(2.dp)) { Text("•", color = MaterialTheme.colorScheme.tertiary) }
                }
            }
        }
    }
}
