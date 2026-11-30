package ph.edu.batstateu.ecoconnect.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CollectionRequestEntity::class, CollectionReceiptEntity::class],
    version = 5,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class EcoConnectDatabase : RoomDatabase() {

    abstract fun collectionRequestDao(): CollectionRequestDao
    abstract fun collectionReceiptDao(): CollectionReceiptDao

    companion object {
        private const val DB_NAME = "ecoconnect.db"

        /** Two-party online confirmation: existing receipts (Bluetooth) are already complete. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE collection_receipts ADD COLUMN partnerConfirmedAt INTEGER")
                db.execSQL("UPDATE collection_receipts SET partnerConfirmedAt = confirmedAt")
            }
        }

        @Volatile
        private var instance: EcoConnectDatabase? = null

        fun getInstance(context: Context): EcoConnectDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    EcoConnectDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_4_5)
                    // Only for very old test builds (before version 4); real migrations keep local data.
                    .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3)
                    .build()
                    .also { instance = it }
            }
    }
}
