package nl.sandergrootendorst.lightpod

import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Een gewone SQLite voor de unittests, met hetzelfde schema en dezelfde instellingen als op de telefoon. */
class JdbcSql(file: File? = null) : Sql, AutoCloseable {
    private val connection: Connection =
        DriverManager.getConnection("jdbc:sqlite:" + (file?.absolutePath ?: ":memory:"))

    init {
        connection.createStatement().use { statement ->
            statement.execute("PRAGMA foreign_keys=ON")
            EpisodeArchive.SCHEMA.forEach(statement::execute)
        }
    }

    override fun execute(sql: String, args: List<String?>): Int =
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, value -> statement.setString(index + 1, value) }
            statement.executeUpdate()
        }

    override fun <T> query(sql: String, args: List<String>, read: (SqlRow) -> T): List<T> =
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, value -> statement.setString(index + 1, value) }
            statement.executeQuery().use { results ->
                val row = object : SqlRow {
                    override fun text(index: Int): String? = results.getString(index + 1)
                    override fun long(index: Int): Long = results.getLong(index + 1)
                }
                val list = ArrayList<T>()
                while (results.next()) list.add(read(row))
                list
            }
        }

    override fun <T> transaction(work: () -> T): T {
        connection.autoCommit = false
        try {
            val result = work()
            connection.commit()
            return result
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = true
        }
    }

    override fun close() = connection.close()
}
