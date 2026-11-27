package cz.splnsito.shopais.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TeamDao {
    @Query("SELECT * FROM teams ORDER BY name COLLATE NOCASE")
    fun observeTeams(): Flow<List<TeamEntity>>

    @Query("SELECT * FROM teams WHERE id = :id")
    fun observeTeam(id: String): Flow<TeamEntity?>

    @Query("SELECT * FROM members WHERE teamId = :teamId ORDER BY role, displayName COLLATE NOCASE")
    fun observeMembers(teamId: String): Flow<List<MemberEntity>>

    @Query("SELECT id FROM teams")
    suspend fun teamIds(): List<String>

    /** Nahradí celý obraz týmů a členství stavem ze serveru a odstraní data týmů, kde už nejsem. */
    @Transaction
    suspend fun replaceAll(teams: List<TeamEntity>, members: List<MemberEntity>) {
        val keep = teams.map { it.id }.toSet()
        val gone = teamIds().filterNot { it in keep }
        gone.forEach { purgeTeamData(it) }
        clearTeams(); clearMembers()
        insertTeams(teams); insertMembers(members)
    }

    @Transaction
    suspend fun purgeTeamData(teamId: String) {
        deleteItemsOfTeam(teamId); deleteListsOfTeam(teamId); deleteMembersOfTeam(teamId); deleteTeam(teamId)
    }

    @Query("DELETE FROM teams") suspend fun clearTeams()
    @Query("DELETE FROM members") suspend fun clearMembers()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertTeams(t: List<TeamEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMembers(m: List<MemberEntity>)
    @Query("DELETE FROM shopping_items WHERE teamId = :teamId") suspend fun deleteItemsOfTeam(teamId: String)
    @Query("DELETE FROM shopping_lists WHERE teamId = :teamId") suspend fun deleteListsOfTeam(teamId: String)
    @Query("DELETE FROM members WHERE teamId = :teamId") suspend fun deleteMembersOfTeam(teamId: String)
    @Query("DELETE FROM teams WHERE id = :teamId") suspend fun deleteTeam(teamId: String)
}

@Dao
interface ShoppingDao {
    @Query(
        """
        SELECT l.id, l.teamId, l.name, l.createdBy, l.createdAt,
               (SELECT COUNT(*) FROM shopping_items i WHERE i.listId = l.id AND i.deletedAt IS NULL) AS total,
               (SELECT COUNT(*) FROM shopping_items i WHERE i.listId = l.id AND i.deletedAt IS NULL AND i.isBought = 1) AS bought,
               (l.dirtyFields != '' OR l.isNew) AS pending
        FROM shopping_lists l
        WHERE l.teamId = :teamId AND l.deletedAt IS NULL
        ORDER BY l.createdAt DESC
        """
    )
    fun observeLists(teamId: String): Flow<List<ListWithCounts>>

    @Query("SELECT * FROM shopping_lists WHERE id = :id")
    fun observeList(id: String): Flow<ListEntity?>

    @Query("SELECT * FROM shopping_lists WHERE id = :id")
    suspend fun getList(id: String): ListEntity?

    @Query("SELECT * FROM shopping_lists WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    suspend fun activeLists(): List<ListEntity>

    @Query("SELECT * FROM shopping_items WHERE listId = :listId AND deletedAt IS NULL ORDER BY isBought, createdAt")
    fun observeItems(listId: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM shopping_items WHERE id = :id")
    suspend fun getItem(id: String): ItemEntity?

    @Query("SELECT * FROM shopping_items WHERE id IN (:ids)")
    suspend fun getItems(ids: List<String>): List<ItemEntity>

    @Query("SELECT * FROM shopping_lists WHERE id IN (:ids)")
    suspend fun getLists(ids: List<String>): List<ListEntity>

    @Upsert suspend fun upsertList(l: ListEntity)
    @Upsert suspend fun upsertLists(l: List<ListEntity>)
    @Upsert suspend fun upsertItem(i: ItemEntity)
    @Upsert suspend fun upsertItems(i: List<ItemEntity>)

    @Query("SELECT * FROM shopping_lists WHERE isNew = 1 OR dirtyFields != '' ORDER BY createdAt")
    suspend fun pendingLists(): List<ListEntity>

    @Query("SELECT * FROM shopping_items WHERE isNew = 1 OR dirtyFields != '' ORDER BY createdAt")
    suspend fun pendingItems(): List<ItemEntity>

    @Query(
        """SELECT (SELECT COUNT(*) FROM shopping_lists WHERE isNew = 1 OR dirtyFields != '') +
                  (SELECT COUNT(*) FROM shopping_items WHERE isNew = 1 OR dirtyFields != '')"""
    )
    fun observePendingCount(): Flow<Int>

    /** Po úspěšném odeslání: smaže příznaky jen tehdy, pokud mezitím nevznikla nová místní úprava. */
    @Query("UPDATE shopping_lists SET isNew = 0, dirtyFields = '' WHERE id = :id AND localRev = :rev")
    suspend fun markListSynced(id: String, rev: Long): Int

    @Query("UPDATE shopping_lists SET isNew = 0 WHERE id = :id")
    suspend fun markListInserted(id: String)

    @Query("UPDATE shopping_items SET isNew = 0, dirtyFields = '' WHERE id = :id AND localRev = :rev")
    suspend fun markItemSynced(id: String, rev: Long): Int

    @Query("UPDATE shopping_items SET isNew = 0 WHERE id = :id")
    suspend fun markItemInserted(id: String)

    @Query("DELETE FROM shopping_items WHERE id = :id") suspend fun hardDeleteItem(id: String)
    @Query("DELETE FROM shopping_lists WHERE id = :id") suspend fun hardDeleteList(id: String)

    /** Úklid: tombstony, které už server zná, nejsou potřeba (UI je stejně nezobrazuje). */
    @Query("DELETE FROM shopping_items WHERE deletedAt IS NOT NULL AND isNew = 0 AND dirtyFields = '' AND deletedAt < :before")
    suspend fun pruneItemTombstones(before: String)

    @Query("SELECT * FROM sync_cursors WHERE tableName = :table")
    suspend fun cursor(table: String): SyncCursorEntity?

    @Upsert suspend fun setCursor(c: SyncCursorEntity)

    @Query("DELETE FROM sync_cursors") suspend fun clearCursors()
}
