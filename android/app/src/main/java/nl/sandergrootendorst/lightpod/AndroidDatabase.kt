package nl.sandergrootendorst.lightpod

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Androids ingebouwde SQLite, rechtstreeks: één bestand Lightpod.sqlite in de opslag van de app. */
class AndroidDatabase(context: Context) : Sql {
    private val helper = object : SQLiteOpenHelper(context.applicationContext, "Lightpod.sqlite", null, 5) {
        override fun onConfigure(db: SQLiteDatabase) {
            // Zoals de PRAGMA's in EpisodeArchive.swift: WAL en foreign keys.
            db.setForeignKeyConstraintsEnabled(true)
            db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            EpisodeArchive.SCHEMA.forEach(db::execSQL)
        }

        // Versie 2 (iOS 21645f8): de tabel hidden_recent. Versie 3 (iOS b29ff40): de tabel next_pick voor "Play next".
        // Versie 4 (iOS 66903e2): de tabel recent_plays voor "Recently played".
        // Versie 5 (iOS 4a16bcc): de tabel migration, voor het eenmalig in de playlist zetten van de downloads.
        // Alle opdrachten in SCHEMA zijn "IF NOT EXISTS",
        // dus opnieuw uitvoeren voegt alleen toe wat ontbreekt, net als iOS bij elke start.
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            EpisodeArchive.SCHEMA.forEach(db::execSQL)
        }
    }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    override fun execute(sql: String, args: List<String?>): Int =
        db.compileStatement(sql).use { statement ->
            args.forEachIndexed { index, value ->
                if (value == null) statement.bindNull(index + 1) else statement.bindString(index + 1, value)
            }
            statement.executeUpdateDelete()
        }

    override fun <T> query(sql: String, args: List<String>, read: (SqlRow) -> T): List<T> =
        db.rawQuery(sql, args.toTypedArray()).use { cursor ->
            val row = object : SqlRow {
                override fun text(index: Int): String? = if (cursor.isNull(index)) null else cursor.getString(index)
                override fun long(index: Int): Long = cursor.getLong(index)
            }
            val result = ArrayList<T>()
            while (cursor.moveToNext()) result.add(read(row))
            result
        }

    override fun <T> transaction(work: () -> T): T {
        val database = db
        database.beginTransactionNonExclusive()
        try {
            val result = work()
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }
}
