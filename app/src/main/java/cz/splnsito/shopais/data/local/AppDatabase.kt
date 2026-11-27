package cz.splnsito.shopais.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Místní databáze. Schémata se exportují do app/schemas – při každé změně entit zvyšte
 * [version] a přidejte Migration (nebo AutoMigration), aby uživatelé nepřišli o neodeslaná data.
 */
@Database(
    entities = [TeamEntity::class, MemberEntity::class, ListEntity::class, ItemEntity::class, SyncCursorEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun teamDao(): TeamDao
    abstract fun shoppingDao(): ShoppingDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "shopais.db").build()
    }
}
