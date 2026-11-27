package cz.splnsito.shopais.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.splnsito.shopais.data.local.ItemEntity
import cz.splnsito.shopais.data.repo.ItemDraft
import cz.splnsito.shopais.domain.Categories
import cz.splnsito.shopais.domain.Units

/** Formulář položky: [item] == null znamená novou položku. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemEditorSheet(
    item: ItemEntity?,
    info: String?,
    onDismiss: () -> Unit,
    onSave: (ItemDraft) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf(item?.name ?: "") }
    var qty by rememberSaveable { mutableStateOf(item?.quantity?.let { formatQuantity(it, null) } ?: "") }
    var unit by rememberSaveable { mutableStateOf(item?.unit) }
    var category by rememberSaveable { mutableStateOf(item?.category) }
    var note by rememberSaveable { mutableStateOf(item?.note ?: "") }
    val qtyValue = qty.replace(',', '.').toDoubleOrNull()
    val qtyError = qty.isNotBlank() && (qtyValue == null || qtyValue <= 0)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).imePadding().navigationBarsPadding(),
        ) {
            Text(if (item == null) "Nová položka" else "Upravit položku", style = MaterialTheme.typography.titleLarge)
            info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                name, { name = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Název") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                qty, { qty = it.take(10) }, Modifier.width(160.dp), label = { Text("Množství") }, singleLine = true,
                isError = qtyError, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Spacer(Modifier.height(8.dp))
            Text("Jednotka", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Units.all.forEach { u ->
                    FilterChip(unit == u.code, { unit = if (unit == u.code) null else u.code }, { Text(u.label) })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Kategorie", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Categories.all.forEach { cat ->
                    FilterChip(category == cat.code, { category = if (category == cat.code) null else cat.code }, { Text("${cat.emoji} ${cat.label}") })
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(note, { note = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("Poznámka (značka, kde koupit…)") }, maxLines = 4)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onDelete != null) OutlinedButton(onDelete) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Smazat")
                }
                Spacer(Modifier.weight(1f))
                Button(
                    { onSave(ItemDraft(name, qtyValue, unit, category, note)) },
                    enabled = name.isNotBlank() && !qtyError,
                ) { Text("Uložit") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
