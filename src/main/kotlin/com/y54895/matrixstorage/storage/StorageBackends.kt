package com.y54895.matrixstorage.storage

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.y54895.matrixstorage.MatrixStoragePlatform
import com.y54895.matrixstorage.model.DatabaseSettings
import com.y54895.matrixstorage.model.StorageSnapshot
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.bukkit.configuration.file.YamlConfiguration
import redis.clients.jedis.DefaultJedisClientConfig
import redis.clients.jedis.HostAndPort
import redis.clients.jedis.JedisPool
import java.io.Closeable
import java.sql.Connection
import java.sql.DriverManager

interface StorageBackend : Closeable {
    val description: String
    fun load(): StorageSnapshot
    fun save(snapshot: StorageSnapshot)
    override fun close() {}
}

object StorageJson {
    val gson: Gson = GsonBuilder()
        .disableHtmlEscaping()
        .create()
}

class YamlStorageBackend(private val filePath: String) : StorageBackend {

    override val description: String
        get() = "YAML($filePath)"

    override fun load(): StorageSnapshot {
        val file = MatrixStoragePlatform.dataFile(filePath)
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            return StorageSnapshot()
        }
        val yaml = YamlConfiguration.loadConfiguration(file)
        val payload = yaml.getString("payload").orEmpty()
        return if (payload.isBlank()) StorageSnapshot() else StorageJson.gson.fromJson(payload, StorageSnapshot::class.java)
    }

    override fun save(snapshot: StorageSnapshot) {
        val file = MatrixStoragePlatform.dataFile(filePath)
        file.parentFile?.mkdirs()
        val yaml = YamlConfiguration()
        yaml.set("payload", StorageJson.gson.toJson(snapshot))
        yaml.save(file)
    }
}

abstract class JdbcStorageBackend(
    private val settings: DatabaseSettings,
    private val tableName: String = "matrixstorage_state"
) : StorageBackend {

    protected abstract fun createDataSource(): HikariDataSource

    private val dataSource: HikariDataSource by lazy { createDataSource() }

    override fun load(): StorageSnapshot {
        var snapshot: StorageSnapshot? = null
        useConnection { connection ->
            ensureTable(connection)
            connection.prepareStatement("SELECT payload FROM $tableName WHERE id = ?").use { statement ->
                statement.setString(1, "main")
                statement.executeQuery().use { resultSet ->
                    if (resultSet.next()) {
                        val payload = resultSet.getString("payload").orEmpty()
                        if (payload.isNotBlank()) {
                            snapshot = StorageJson.gson.fromJson(payload, StorageSnapshot::class.java)
                        }
                    }
                }
            }
        }
        return snapshot ?: StorageSnapshot()
    }

    override fun save(snapshot: StorageSnapshot) {
        val payload = StorageJson.gson.toJson(snapshot)
        useConnection { connection ->
            ensureTable(connection)
            connection.prepareStatement(
                "INSERT INTO $tableName (id, payload, updated_at) VALUES (?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE payload = VALUES(payload), updated_at = VALUES(updated_at)"
            ).use { statement ->
                statement.setString(1, "main")
                statement.setString(2, payload)
                statement.setLong(3, System.currentTimeMillis())
                statement.executeUpdate()
            }
        }
    }

    protected fun useConnection(block: (Connection) -> Unit) {
        dataSource.connection.use(block)
    }

    protected open fun ensureTable(connection: Connection) {
        connection.createStatement().use { statement ->
            statement.execute(
                "CREATE TABLE IF NOT EXISTS $tableName (" +
                    "id VARCHAR(32) PRIMARY KEY," +
                    "payload LONGTEXT NOT NULL," +
                    "updated_at BIGINT NOT NULL" +
                    ")"
            )
        }
    }

    override fun close() {
        dataSource.close()
    }
}

class MysqlStorageBackend(private val settings: DatabaseSettings) : JdbcStorageBackend(settings) {

    override val description: String
        get() = "MySQL(${settings.mysqlHost}:${settings.mysqlPort}/${settings.mysqlDatabase})"

    override fun createDataSource(): HikariDataSource {
        val config = HikariConfig().apply {
            jdbcUrl = "jdbc:mysql://${settings.mysqlHost}:${settings.mysqlPort}/${settings.mysqlDatabase}?${settings.mysqlParams}"
            username = settings.mysqlUsername
            password = settings.mysqlPassword
            maximumPoolSize = 4
            driverClassName = "com.mysql.cj.jdbc.Driver"
        }
        return HikariDataSource(config)
    }
}

class SqliteStorageBackend(private val settings: DatabaseSettings) : JdbcStorageBackend(settings) {

    override val description: String
        get() = "SQLite(${settings.sqliteFile})"

    override fun createDataSource(): HikariDataSource {
        val file = MatrixStoragePlatform.dataFile(settings.sqliteFile)
        file.parentFile?.mkdirs()
        val config = HikariConfig().apply {
            jdbcUrl = "jdbc:sqlite:${file.absolutePath}"
            maximumPoolSize = 1
            driverClassName = "org.sqlite.JDBC"
        }
        return HikariDataSource(config)
    }

    override fun ensureTable(connection: Connection) {
        connection.createStatement().use { statement ->
            statement.execute(
                "CREATE TABLE IF NOT EXISTS matrixstorage_state (" +
                    "id TEXT PRIMARY KEY," +
                    "payload TEXT NOT NULL," +
                    "updated_at INTEGER NOT NULL" +
                    ")"
            )
        }
    }

    override fun save(snapshot: StorageSnapshot) {
        val payload = StorageJson.gson.toJson(snapshot)
        useConnection { connection ->
            ensureTable(connection)
            connection.prepareStatement(
                "INSERT OR REPLACE INTO matrixstorage_state (id, payload, updated_at) VALUES (?, ?, ?)"
            ).use { statement ->
                statement.setString(1, "main")
                statement.setString(2, payload)
                statement.setLong(3, System.currentTimeMillis())
                statement.executeUpdate()
            }
        }
    }
}

class RedisStorageBackend(private val settings: DatabaseSettings) : StorageBackend {

    private val pool: JedisPool by lazy {
        val clientConfig = DefaultJedisClientConfig.builder()
            .user(settings.redisUsername.ifBlank { null })
            .password(settings.redisPassword.ifBlank { null })
            .database(settings.redisDatabase)
            .timeoutMillis(settings.redisTimeout)
            .build()
        JedisPool(HostAndPort(settings.redisHost, settings.redisPort), clientConfig)
    }

    override val description: String
        get() = "Redis(${settings.redisHost}:${settings.redisPort}/${settings.redisDatabase})"

    override fun load(): StorageSnapshot {
        pool.resource.use { jedis ->
            val payload = jedis.get(settings.redisKey).orEmpty()
            return if (payload.isBlank()) StorageSnapshot() else StorageJson.gson.fromJson(payload, StorageSnapshot::class.java)
        }
    }

    override fun save(snapshot: StorageSnapshot) {
        pool.resource.use { jedis ->
            jedis.set(settings.redisKey, StorageJson.gson.toJson(snapshot))
        }
    }

    override fun close() {
        pool.close()
    }
}

object StorageBackendFactory {

    fun create(settings: DatabaseSettings): StorageBackend {
        return when (settings.type.lowercase()) {
            "sqlite" -> SqliteStorageBackend(settings)
            "mysql" -> MysqlStorageBackend(settings)
            "redis" -> RedisStorageBackend(settings)
            "yaml" -> YamlStorageBackend(settings.yamlFile)
            else -> YamlStorageBackend(settings.yamlFile)
        }
    }
}
