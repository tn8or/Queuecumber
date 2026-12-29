// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * One SQLite connection, used by one thread at a time: the Kotlin
 * counterpart of GRDB's DatabaseQueue on iOS. Every read and write runs
 * in a transaction, so a read sees one consistent state and a write is
 * all or nothing.
 */
class Database private constructor(private val connection: SQLiteConnection) : AutoCloseable {
    private val lock = ReentrantLock()

    /** Runs [body] in a transaction that only reads. */
    fun <T> read(body: (Db) -> T): T = transaction("BEGIN DEFERRED", body)

    /** Runs [body] in a write transaction, rolled back if it throws. */
    fun <T> write(body: (Db) -> T): T = transaction("BEGIN IMMEDIATE", body)

    private fun <T> transaction(begin: String, body: (Db) -> T): T = lock.withLock {
        // A nested call joins the transaction already open on this thread.
        if (connection.inTransaction()) return body(Db(connection))
        connection.execSQL(begin)
        try {
            val result = body(Db(connection))
            connection.execSQL("COMMIT")
            result
        } catch (error: Throwable) {
            connection.execSQL("ROLLBACK")
            throw error
        }
    }

    override fun close() = lock.withLock { connection.close() }

    companion object {
        /** Opens the database file at [path], creating it if needed. */
        fun open(path: String): Database = Database(BundledSQLiteDriver().open(path)).apply {
            lock.withLock {
                connection.execSQL("PRAGMA journal_mode = WAL")
                connection.execSQL("PRAGMA foreign_keys = ON")
            }
        }

        /** An empty database in memory, for tests and previews. */
        fun inMemory(): Database = Database(BundledSQLiteDriver().open(":memory:")).apply {
            lock.withLock { connection.execSQL("PRAGMA foreign_keys = ON") }
        }
    }
}

/** The database inside one transaction. */
class Db internal constructor(private val connection: SQLiteConnection) {
    /** Runs one statement. */
    fun execute(sql: String, vararg arguments: Any?) {
        connection.prepare(sql).use { statement ->
            statement.bindAll(arguments)
            statement.step()
        }
    }

    /** Runs a query, reading each row with [read]. */
    fun <T> query(sql: String, vararg arguments: Any?, read: (Row) -> T): List<T> =
        connection.prepare(sql).use { statement ->
            statement.bindAll(arguments)
            val row = Row(statement)
            val result = mutableListOf<T>()
            while (statement.step()) result += read(row)
            result
        }

    fun <T> queryOne(sql: String, vararg arguments: Any?, read: (Row) -> T): T? =
        query(sql, *arguments, read = read).firstOrNull()

    fun count(sql: String, vararg arguments: Any?): Long = queryOne(sql, *arguments) { it.long(0) } ?: 0

    /** Changes made by the last statement. */
    fun changes(): Long = count("SELECT changes()")

    private fun SQLiteStatement.bindAll(arguments: Array<out Any?>) {
        arguments.forEachIndexed { offset, value ->
            val index = offset + 1
            when (value) {
                null -> bindNull(index)
                is String -> bindText(index, value)
                is Int -> bindLong(index, value.toLong())
                is Long -> bindLong(index, value)
                is Double -> bindDouble(index, value)
                is Boolean -> bindLong(index, if (value) 1 else 0)
                is Instant -> bindText(index, DateColumn.format(value))
                is DbEnum -> bindText(index, value.raw)
                is ByteArray -> bindBlob(index, value)
                else -> throw IllegalArgumentException("Can't store ${value::class}")
            }
        }
    }
}

/** The current row of a query, read by column name or index. */
class Row internal constructor(private val statement: SQLiteStatement) {
    private val columns: Map<String, Int> by lazy {
        (0 until statement.getColumnCount()).associateBy { statement.getColumnName(it) }
    }

    private fun index(name: String): Int = columns[name] ?: throw IllegalArgumentException("No column $name")

    fun isNull(name: String): Boolean = statement.isNull(index(name))

    fun long(index: Int): Long = statement.getLong(index)
    fun text(index: Int): String = statement.getText(index)
    fun textOrNull(index: Int): String? = if (statement.isNull(index)) null else statement.getText(index)

    fun text(name: String): String = statement.getText(index(name))
    fun textOrNull(name: String): String? = if (isNull(name)) null else text(name)
    fun long(name: String): Long = statement.getLong(index(name))
    fun longOrNull(name: String): Long? = if (isNull(name)) null else long(name)
    fun int(name: String): Int = long(name).toInt()
    fun intOrNull(name: String): Int? = longOrNull(name)?.toInt()
    fun double(name: String): Double = statement.getDouble(index(name))
    fun doubleOrNull(name: String): Double? = if (isNull(name)) null else double(name)
    fun bool(name: String): Boolean = long(name) != 0L
    fun instant(name: String): Instant = DateColumn.parse(text(name))
    fun instantOrNull(name: String): Instant? = textOrNull(name)?.let(DateColumn::parse)
    fun blob(name: String): ByteArray = statement.getBlob(index(name))
}

/** A value stored as its raw string, like the Swift enums' raw values. */
interface DbEnum {
    val raw: String
}

inline fun <reified E> enumOf(raw: String): E where E : Enum<E>, E : DbEnum =
    enumValues<E>().firstOrNull { it.raw == raw } ?: throw IllegalArgumentException("Unknown ${E::class.simpleName} $raw")

/**
 * Dates are stored as GRDB stores them on iOS: UTC text with milliseconds,
 * "2026-12-15 14:39:41.000". It sorts as text and matches the triggers'
 * strftime('%Y-%m-%d %H:%M:%f', 'now').
 */
object DateColumn {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC)

    fun format(instant: Instant): String = formatter.format(instant)

    fun parse(text: String): Instant {
        // GRDB also reads dates written without milliseconds, or with a "T".
        val normalised = text.replace('T', ' ').removeSuffix("Z")
        val withMillis = when {
            normalised.length == 19 -> "$normalised.000"
            normalised.length > 23 -> normalised.substring(0, 23)
            normalised.length in 21..22 -> normalised.padEnd(23, '0')
            else -> normalised
        }
        return Instant.from(formatter.parse(withMillis))
    }
}
