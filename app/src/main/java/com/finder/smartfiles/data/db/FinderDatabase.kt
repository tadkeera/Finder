package com.finder.smartfiles.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.osmerion.android.database.sqlite.OsmerionSQLiteOpenHelperFactory

/**
 * Room database. The FTS5 virtual table is created in [FtsCallback] because Room's
 * schema tooling does not model virtual tables; all access goes through raw queries
 * in [SearchDao].
 *
 * Schema:
 *  - files: every scanned file/folder
 *  - documents: extracted full text (feeds FTS5 + TF-IDF)
 *  - search_fts: FTS5(name, path, content) with bm25 ranking + snippets
 *  - content_terms / corpus_stats: local TF-IDF semantic index
 */
@Database(
    entities = [
        FileEntity::class, DocumentEntity::class, ContentTermEntity::class,
        CorpusStatsEntity::class, IndexStateEntity::class, RecentQueryEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class FinderDatabase : RoomDatabase() {

    abstract fun fileDao(): FileDao
    abstract fun searchDao(): SearchDao
    abstract fun indexStateDao(): IndexStateDao

    class FtsCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            // unicode61 with diacritic removal handles Arabic + Latin uniformly.
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS search_fts USING fts5(
                    fileId UNINDEXED,
                    name,
                    path,
                    content,
                    tokenize = 'unicode61 remove_diacritics 2'
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_terms_term ON content_terms(term)")
        }
    }

    companion object {
        @Volatile
        private var instance: FinderDatabase? = null

        fun get(context: Context): FinderDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        private fun build(context: Context): FinderDatabase =
            Room.databaseBuilder(context, FinderDatabase::class.java, "finder.db")
                // Bundled SQLite (FTS5 always available — framework SQLite lacks it on
                // some OEM ROMs such as Xiaomi/MIUI, which crashed v1.0.0 at startup).
                .openHelperFactory(OsmerionSQLiteOpenHelperFactory())
                .addCallback(FtsCallback())
                // Wipe-and-rebuild indexing data on schema upgrades is acceptable:
                // the source of truth is the file system and content can be re-extracted.
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}
