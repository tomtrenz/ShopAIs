package cz.splnsito.shopais.external

import android.content.Context
import cz.splnsito.shopais.data.local.AppDatabase
import cz.splnsito.shopais.data.repo.ItemDraft
import cz.splnsito.shopais.data.repo.ShoppingRepository
import cz.splnsito.shopais.ui.list.formatQuantity

/**
 * Přidávání položek „zvenku“: hlasová zkratka, sdílený text, odkaz shopais://add?text=…&list=…
 * Cílový seznam: jmenovaný v pokynu / parametru → naposledy otevřený → nejnovější.
 */
class ExternalAdd(
    context: Context,
    private val db: AppDatabase,
    private val shopping: ShoppingRepository,
    private val isSignedIn: suspend () -> Boolean,
) {
    private val prefs = context.getSharedPreferences("external_add", Context.MODE_PRIVATE)

    fun rememberOpenedList(listId: String) = prefs.edit().putString(KEY_LAST_LIST, listId).apply()

    /** Vrátí srozumitelnou zprávu pro uživatele (toast). */
    suspend fun add(text: String, listParam: String? = null): String {
        if (!isSignedIn()) return "Nejdřív se v ShopAIs přihlaste."
        val lists = db.shoppingDao().activeLists()
        if (lists.isEmpty()) return "Nejdřív si v ShopAIs vytvořte nákupní seznam."
        val cmd = CommandParser.parse(text, lists.map { it.name })
        if (cmd.items.isEmpty()) return "Nerozuměl jsem, co přidat."
        val wanted = listParam?.takeIf { it.isNotBlank() } ?: cmd.listName
        val target = wanted?.let { w -> lists.firstOrNull { CommandParser.fold(it.name) == CommandParser.fold(w) } }
            ?: prefs.getString(KEY_LAST_LIST, null)?.let { id -> lists.firstOrNull { it.id == id } }
            ?: lists.maxBy { it.createdAt }
        cmd.items.forEach { shopping.addItem(target, ItemDraft(it.name, it.quantity, it.unit, null, null)) }
        val summary = cmd.items.joinToString(", ") { p ->
            val q = formatQuantity(p.quantity, p.unit)
            if (q.isBlank()) p.name else "${p.name} ($q)"
        }
        return "Přidáno do „${target.name}“: $summary"
    }

    private companion object { const val KEY_LAST_LIST = "last_list" }
}
