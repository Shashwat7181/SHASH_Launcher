package app.lawnchair.data

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import app.lawnchair.data.folder.FolderInfoEntity
import app.lawnchair.data.folder.FolderItemEntity
import app.lawnchair.data.folder.service.FolderDao
import app.lawnchair.data.iconoverride.IconOverride
import app.lawnchair.data.iconoverride.IconOverrideDao
import app.lawnchair.data.smartspacer.SmartspacerComplicationEntity
import app.lawnchair.data.smartspacer.SmartspacerDao
import app.lawnchair.data.smartspacer.SmartspacerPluginEntity
import app.lawnchair.data.smartspacer.SmartspacerRequirementEntity
import app.lawnchair.data.smartspacer.SmartspacerTargetEntity
import app.lawnchair.data.wallpaper.Wallpaper
import app.lawnchair.data.wallpaper.service.WallpaperDao
import app.lawnchair.util.MainThreadInitializedObject
import kotlinx.coroutines.runBlocking

@Database(
    entities = [
        IconOverride::class,
        Wallpaper::class,
        FolderInfoEntity::class,
        FolderItemEntity::class,
        SmartspacerTargetEntity::class,
        SmartspacerComplicationEntity::class,
        SmartspacerRequirementEntity::class,
        SmartspacerPluginEntity::class,
    ],
    version = 4,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun iconOverrideDao(): IconOverrideDao
    abstract fun wallpaperDao(): WallpaperDao
    abstract fun folderDao(): FolderDao
    abstract fun smartspacerDao(): SmartspacerDao

    suspend fun checkpoint() {
        iconOverrideDao().checkpoint(SimpleSQLiteQuery("pragma wal_checkpoint(full)"))
        wallpaperDao().checkpoint(SimpleSQLiteQuery("pragma wal_checkpoint(full)"))
        folderDao().checkpoint(SimpleSQLiteQuery("pragma wal_checkpoint(full)"))
        smartspacerDao().checkpoint(SimpleSQLiteQuery("pragma wal_checkpoint(full)"))
    }

    fun checkpointSync() {
        runBlocking {
            checkpoint()
        }
    }

    companion object {
        val MIGRATION_1_3 = object : Migration(1, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS `Wallpapers` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `imagePath` TEXT NOT NULL,
                `rank` INTEGER NOT NULL,
                `timestamp` INTEGER NOT NULL,
                `checksum` TEXT
            )
                    """.trimIndent(),
                )

                database.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS `Folders` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `hide` INTEGER NOT NULL,
                `rank` INTEGER NOT NULL,
                `timestamp` INTEGER NOT NULL
            )
                    """.trimIndent(),
                )

                database.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS `FolderItems` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `folderId` INTEGER NOT NULL,
                `rank` INTEGER NOT NULL,
                `item_info` TEXT,
                `timestamp` INTEGER NOT NULL,
                FOREIGN KEY(`folderId`) REFERENCES `Folders`(`id`) ON UPDATE CASCADE ON DELETE CASCADE
            )
                    """.trimIndent(),
                )

                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_FolderItems_folderId` ON `FolderItems` (`folderId`)",
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE INDEX IF NOT EXISTS index_FolderItems_folderId ON FolderItems(folderId)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `SmartspacerTargets` (" +
                        "`id` TEXT NOT NULL PRIMARY KEY, `authority` TEXT NOT NULL, `packageName` TEXT NOT NULL, " +
                        "`label` TEXT NOT NULL, `configurationJson` TEXT NOT NULL, `enabled` INTEGER NOT NULL, " +
                        "`rank` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `SmartspacerComplications` (" +
                        "`id` TEXT NOT NULL PRIMARY KEY, `authority` TEXT NOT NULL, `packageName` TEXT NOT NULL, " +
                        "`label` TEXT NOT NULL, `configurationJson` TEXT NOT NULL, `enabled` INTEGER NOT NULL, " +
                        "`rank` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `SmartspacerRequirements` (" +
                        "`id` TEXT NOT NULL PRIMARY KEY, `authority` TEXT NOT NULL, `targetId` TEXT NOT NULL, " +
                        "`requirementType` TEXT NOT NULL, `configurationJson` TEXT NOT NULL, `enabled` INTEGER NOT NULL)",
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `SmartspacerPlugins` (" +
                        "`packageName` TEXT NOT NULL PRIMARY KEY, `authorityPrefix` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, `compatibilityJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_SmartspacerRequirements_authority_targetId` " +
                        "ON `SmartspacerRequirements` (`authority`, `targetId`)",
                )
            }
        }

        val INSTANCE = MainThreadInitializedObject { context ->
            Room.databaseBuilder(
                context,
                AppDatabase::class.java,
                "preferences",
            ).addMigrations(MIGRATION_1_3, MIGRATION_2_3, MIGRATION_3_4).build()
        }
    }
}
