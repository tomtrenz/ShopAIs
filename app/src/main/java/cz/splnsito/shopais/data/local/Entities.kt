package cz.splnsito.shopais.data.local

import androidx.room.Entity
import androidx.room.Index

/**
 * Místní kopie dat. Seznamy a položky nesou synchronizační stav:
 *  - [isNew]        řádek ještě nikdy nedorazil na server (odešle se INSERT … ON CONFLICT DO NOTHING),
 *  - [dirtyFields]  čárkou oddělené názvy sloupců změněných offline (odešle se jen jejich UPDATE),
 *  - [localRev]     počítadlo místních úprav; brání smazání „dirty“ příznaku, když uživatel
 *                   upraví řádek během probíhajícího odesílání.
 * Časové údaje jsou ISO-8601 řetězce ze serveru (timestamptz); místní dočasné hodnoty se
 * po synchronizaci přepíšou serverovými.
 */
@Entity(tableName = "teams")
data class TeamEntity(
    @androidx.room.PrimaryKey val id: String,
    val name: String,
    val myRole: String,
    val createdAt: String,
)

@Entity(tableName = "members", primaryKeys = ["teamId", "userId"], indices = [Index("userId")])
data class MemberEntity(
    val teamId: String,
    val userId: String,
    val role: String,
    val displayName: String,
    val joinedAt: String,
)

@Entity(tableName = "shopping_lists", indices = [Index("teamId")])
data class ListEntity(
    @androidx.room.PrimaryKey val id: String,
    val teamId: String,
    val name: String,
    val createdBy: String?,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
    val isNew: Boolean = false,
    val dirtyFields: String = "",
    val localRev: Long = 0,
)

@Entity(tableName = "shopping_items", indices = [Index("listId"), Index("teamId")])
data class ItemEntity(
    @androidx.room.PrimaryKey val id: String,
    val listId: String,
    val teamId: String,
    val name: String,
    val quantity: Double?,
    val unit: String?,
    val category: String?,
    val note: String?,
    val isBought: Boolean,
    val boughtBy: String?,
    val boughtAt: String?,
    val createdBy: String?,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
    val isNew: Boolean = false,
    val dirtyFields: String = "",
    val localRev: Long = 0,
)

/** Kurzory přírůstkového stahování (název tabulky -> nejvyšší viděné updated_at). */
@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @androidx.room.PrimaryKey val tableName: String,
    val lastUpdatedAt: String,
)

/** Pomocná projekce: seznam s počty položek. */
data class ListWithCounts(
    val id: String,
    val teamId: String,
    val name: String,
    val createdBy: String?,
    val createdAt: String,
    val total: Int,
    val bought: Int,
    val pending: Boolean,
)
