package cz.splnsito.shopais.data.sync

import android.util.Log
import androidx.room.withTransaction
import cz.splnsito.shopais.data.local.AppDatabase
import cz.splnsito.shopais.data.local.ItemEntity
import cz.splnsito.shopais.data.local.ListEntity
import cz.splnsito.shopais.data.local.MemberEntity
import cz.splnsito.shopais.data.local.SyncCursorEntity
import cz.splnsito.shopais.data.local.TeamEntity
import cz.splnsito.shopais.data.remote.ItemDto
import cz.splnsito.shopais.data.remote.ListDto
import cz.splnsito.shopais.data.remote.MemberDto
import cz.splnsito.shopais.data.remote.TeamDto
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.Duration
import java.time.Instant

data class SyncState(
    val running: Boolean = false,
    val lastSuccessAt: Instant? = null,
    val lastError: String? = null,
    val offline: Boolean = false,
)

enum class SyncResult { SUCCESS, RETRY, NOT_SIGNED_IN }

/**
 * Obousměrná synchronizace: nejdřív odeslání místních změn (outbox = řádky s isNew/dirtyFields),
 * potom přírůstkové stažení změn ze serveru podle updated_at. Běží vždy jen jedna instance
 * (Mutex), volá ji WorkManager i Realtime. Celá operace je idempotentní – lze ji kdykoli
 * přerušit a opakovat.
 */
class SyncEngine(
    private val supabase: SupabaseClient,
    private val db: AppDatabase,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Stav sítě hlášený systémem (ConnectivityManager) – lišta „Offline“ se ukáže hned. */
    fun setNetworkAvailable(available: Boolean) {
        _state.update { it.copy(offline = !available) }
    }

    private val teamDao get() = db.teamDao()
    private val dao get() = db.shoppingDao()

    suspend fun syncNow(): SyncResult = mutex.withLock {
        if (supabase.auth.currentUserOrNull() == null) return SyncResult.NOT_SIGNED_IN
        _state.update { it.copy(running = true) }
        try {
            refreshTeams()
            pushLists()
            pushItems()
            pullLists()
            pullItems()
            dao.pruneItemTombstones(Instant.now().minus(Duration.ofDays(7)).toString())
            _state.update { SyncState(lastSuccessAt = Instant.now()) }
            SyncResult.SUCCESS
        } catch (e: Exception) {
            val offline = e.isNetworkError()
            Log.w(TAG, "Synchronizace selhala", e)
            _state.update {
                it.copy(running = false, offline = offline, lastError = if (offline) null else e.message)
            }
            SyncResult.RETRY
        }
    }

    // ---------- Týmy a členství: malá data, stahují se vždy celá ----------

    suspend fun refreshTeams() {
        val me = supabase.auth.currentUserOrNull()?.id ?: return
        val teams = supabase.from("teams").select().decodeList<TeamDto>()
        val members = supabase.from("team_members")
            .select(Columns.raw("team_id,user_id,role,joined_at,profiles(display_name)"))
            .decodeList<MemberDto>()
        val myRoles = members.filter { it.userId == me }.associate { it.teamId to it.role }
        teamDao.replaceAll(
            teams.filter { it.id in myRoles }.map { TeamEntity(it.id, it.name, myRoles.getValue(it.id), it.createdAt) },
            members.map {
                MemberEntity(it.teamId, it.userId, it.role, it.profiles?.displayName ?: "?", it.joinedAt)
            },
        )
    }

    // ---------- Odeslání (push) ----------

    private suspend fun pushLists() {
        for (l in dao.pendingLists()) {
            try {
                if (l.isNew) {
                    val inserted = supabase.from("shopping_lists").upsert(listInsertJson(l)) {
                        onConflict = "id"; ignoreDuplicates = true; select()
                    }.decodeList<ListDto>()
                    dao.markListInserted(l.id)
                    if (inserted.isNotEmpty() && l.deletedAt == null) {
                        applyListResult(l, inserted.first()); continue
                    }
                    // Řádek už na serveru byl (opakovaný pokus) nebo je smazán offline -> doplnit UPDATE.
                }
                val fields = if (l.isNew) MergeRules.parseDirty(l.dirtyFields) + "name" else MergeRules.parseDirty(l.dirtyFields)
                val body = buildJsonObject {
                    if ("name" in fields) put("name", l.name)
                    if ("deleted_at" in fields && l.deletedAt != null) put("deleted_at", l.deletedAt)
                }
                val rows = supabase.from("shopping_lists").update(body) {
                    filter { eq("id", l.id) }; select()
                }.decodeList<ListDto>()
                if (rows.isNotEmpty()) applyListResult(l, rows.first()) else reconcileList(l.id)
            } catch (e: RestException) {
                if (e.isPermanent()) { Log.w(TAG, "Seznam ${l.id} odmítnut: ${e.message}"); reconcileList(l.id) } else throw e
            }
        }
    }

    private suspend fun pushItems() {
        for (i in dao.pendingItems()) {
            try {
                if (i.isNew) {
                    val inserted = supabase.from("shopping_items").upsert(itemInsertJson(i)) {
                        onConflict = "id"; ignoreDuplicates = true; select()
                    }.decodeList<ItemDto>()
                    dao.markItemInserted(i.id)
                    if (inserted.isNotEmpty() && i.deletedAt == null) {
                        applyItemResult(i, inserted.first()); continue
                    }
                }
                val fields = if (i.isNew) MergeRules.ITEM_FIELDS.toSet() else MergeRules.parseDirty(i.dirtyFields)
                val body = itemUpdateJson(i, fields)
                val rows = supabase.from("shopping_items").update(body) {
                    filter { eq("id", i.id) }; select()
                }.decodeList<ItemDto>()
                if (rows.isNotEmpty()) applyItemResult(i, rows.first()) else reconcileItem(i.id)
            } catch (e: RestException) {
                if (e.isPermanent()) { Log.w(TAG, "Položka ${i.id} odmítnuta: ${e.message}"); reconcileItem(i.id) } else throw e
            }
        }
    }

    private suspend fun applyListResult(sent: ListEntity, server: ListDto) = db.withTransaction {
        val current = dao.getList(sent.id)
        if (current == null || current.localRev == sent.localRev) {
            dao.upsertList(MergeRules.listFromRemote(server, sent.localRev))
        } else {
            // Během odesílání vznikla další místní úprava – ponecháme ji k odeslání.
            dao.upsertList(MergeRules.mergeList(current.copy(isNew = false), server))
        }
    }

    private suspend fun applyItemResult(sent: ItemEntity, server: ItemDto) = db.withTransaction {
        val current = dao.getItem(sent.id)
        if (current == null || current.localRev == sent.localRev) {
            dao.upsertItem(MergeRules.itemFromRemote(server, sent.localRev))
        } else {
            dao.upsertItem(MergeRules.mergeItem(current.copy(isNew = false), server))
        }
    }

    /** Server řádek neupravil (je smazaný, nebo k němu nemám přístup) – převezmeme stav serveru. */
    private suspend fun reconcileItem(id: String) {
        val rows = supabase.from("shopping_items").select { filter { eq("id", id) } }.decodeList<ItemDto>()
        if (rows.isEmpty()) dao.hardDeleteItem(id) else dao.upsertItem(MergeRules.itemFromRemote(rows.first()))
    }

    private suspend fun reconcileList(id: String) {
        val rows = supabase.from("shopping_lists").select { filter { eq("id", id) } }.decodeList<ListDto>()
        if (rows.isEmpty()) dao.hardDeleteList(id) else dao.upsertList(MergeRules.listFromRemote(rows.first()))
    }

    // ---------- Stažení (pull) ----------

    private suspend fun pullLists() {
        pull<ListDto>("shopping_lists", { it.updatedAt }) { rows ->
            val locals = dao.getLists(rows.map { it.id }).associateBy { it.id }
            dao.upsertLists(rows.map { MergeRules.mergeList(locals[it.id], it) })
        }
    }

    private suspend fun pullItems() {
        pull<ItemDto>("shopping_items", { it.updatedAt }) { rows ->
            val locals = dao.getItems(rows.map { it.id }).associateBy { it.id }
            dao.upsertItems(rows.map { MergeRules.mergeItem(locals[it.id], it) })
        }
    }

    /**
     * Přírůstkové stažení. Kurzor posouváme na nejvyšší viděné updated_at a dotaz bereme
     * s 2minutovým překryvem: transakce, které se na serveru potvrdily „pozdě“, tak neutečou.
     * Opakované zpracování téhož řádku je díky slučovacím pravidlům neškodné.
     */
    private suspend inline fun <reified T : Any> pull(
        table: String,
        crossinline updatedAt: (T) -> String?,
        crossinline apply: suspend (List<T>) -> Unit,
    ) {
        val cursor = dao.cursor(table)?.lastUpdatedAt
        val since = cursor?.let { MergeRules.toInstant(it).minus(OVERLAP).toString() }
        var from = 0L
        var maxSeen = cursor
        while (true) {
            val page = supabase.from(table).select {
                filter {
                    if (since != null) gte("updated_at", since) else exact("deleted_at", null)
                }
                order("updated_at", Order.ASCENDING)
                order("id", Order.ASCENDING)
                range(from, from + PAGE - 1)
            }.decodeList<T>()
            if (page.isNotEmpty()) {
                db.withTransaction { apply(page) }
                page.forEach { maxSeen = MergeRules.maxIso(maxSeen, updatedAt(it)) }
            }
            if (page.size < PAGE) break
            from += PAGE
        }
        maxSeen?.let { dao.setCursor(SyncCursorEntity(table, it)) }
    }

    // ---------- JSON těla ----------

    private fun listInsertJson(l: ListEntity): JsonObject = buildJsonObject {
        put("id", l.id); put("team_id", l.teamId); put("name", l.name)
    }

    private fun itemInsertJson(i: ItemEntity): JsonObject = buildJsonObject {
        put("id", i.id); put("list_id", i.listId)
        // team_id server stejně přepíše podle seznamu; posíláme ho jen pro úplnost.
        put("team_id", i.teamId)
        put("name", i.name); put("quantity", i.quantity); put("unit", i.unit)
        put("category", i.category); put("note", i.note); put("is_bought", i.isBought)
    }

    private fun itemUpdateJson(i: ItemEntity, fields: Set<String>): JsonObject = buildJsonObject {
        for (f in fields) when (f) {
            "name" -> put("name", i.name)
            "quantity" -> put("quantity", i.quantity)
            "unit" -> put("unit", i.unit)
            "category" -> put("category", i.category)
            "note" -> put("note", i.note)
            "is_bought" -> put("is_bought", i.isBought)
            "deleted_at" -> if (i.deletedAt != null) put("deleted_at", JsonPrimitive(i.deletedAt))
        }
    }

    companion object {
        private const val TAG = "SyncEngine"
        private const val PAGE = 500L
        private val OVERLAP: Duration = Duration.ofMinutes(2)
    }
}

internal fun Throwable.isNetworkError(): Boolean =
    this is HttpRequestException || this is HttpRequestTimeoutException || this is IOException ||
        cause?.isNetworkError() == true

/** 4xx kromě 401/408/429 = požadavek nikdy neprojde (RLS, kontrola dat) -> převzít stav serveru. */
internal fun RestException.isPermanent(): Boolean = statusCode in 400..499 && statusCode !in setOf(401, 408, 429)
