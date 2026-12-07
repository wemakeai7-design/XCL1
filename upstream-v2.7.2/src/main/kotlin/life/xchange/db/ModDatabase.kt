package life.xchange.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import com.zaxxer.hikari.pool.HikariPool
import life.xchange.crashOut
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

interface HasMod {
  val mod: UnpackedMod
}

interface ManuallyCreated {
  val isManual: Boolean
}

sealed class DBTable(name: String) : IntIdTable(name) {
  companion object {
    const val STUPID_BIG = 1_000_000
  }
}

object ModDatabase {
  fun init(dbPath: String, fileTrace: Int = 0, outTrace: Int = 0) {
    try {
      Database.connect(hikari(dbPath, fileTrace, outTrace))
    } catch (e: HikariPool.PoolInitializationException) {
      crashOut { """
        An error occurred while initializing the database: ${e.message}
        
        This typically happens when you already have an instance of the mod loader running. Use that one, or close it to open the new one.
      """.trimIndent() }
    }

    val tables = DBTable::class.sealedSubclasses.mapNotNull { it.objectInstance }.toTypedArray()

    transaction {
      @Suppress("DEPRECATION")
      // Yeah, this is for a simple user-side database, not production high-throughput critical infrastructure.
      // Worst case they delete their .db file and try again, no biggie.
      SchemaUtils.createMissingTablesAndColumns(*tables)
    }
  }

  private fun hikari(dbPath: String, fileTrace: Int, outTrace: Int): HikariDataSource = HikariDataSource(HikariConfig().apply {
    driverClassName = "org.h2.Driver"
    jdbcUrl = listOf("jdbc:h2:$dbPath", "TRACE_LEVEL_SYSTEM_OUT=$outTrace", "TRACE_LEVEL_FILE=$fileTrace").joinToString(";")
    maximumPoolSize = 5
    isAutoCommit = false
    transactionIsolation = "TRANSACTION_REPEATABLE_READ"
    validate()
  })
}