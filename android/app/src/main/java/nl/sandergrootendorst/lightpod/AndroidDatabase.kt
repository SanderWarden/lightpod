package nl.sandergrootendorst.lightpod

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Androids ingebouwde SQLite, rechtstreeks: één bestand Lightpod.sqlite in de opslag van de app. */
class AndroidDatabase(context: Context) : Sql {
    private val helper = object : SQLiteOpenHelper(context.applicationContext, "Lightpod.sqlite", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            // Zoals de PRAGMA's in EpisodeArchive.swift: WAL en foreign keys.
            db.setForeignKeyConstraintsEnabled(true)
            db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            EpisodeArchive.SCHEMA.forEach(db::execSQL)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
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
