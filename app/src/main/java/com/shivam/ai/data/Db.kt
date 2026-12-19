package com.shivam.ai.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val role: String,          // user | assistant
    val content: String,
    val origin: String,        // e.g. "online:<model>" (empty for user messages)
    val sources: String,       // newline-separated file paths used as context
    val createdAt: Long
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,     // project id or "global"
    val category: String,      // global | project | temporary
    val text: String,
    val sourceFile: String?,
    val provenance: String,    // user | model-approved
    val createdAt: Long
)

@Entity(tableName = "chunks", indices = [Index("projectId", "path")])
data class ChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val path: String,
    val ordinal: Int,
    val text: String,
    val indexedAt: Long,
    val embedding: ByteArray? = null   // packed floats; null until the user builds the semantic index
)

@Entity(tableName = "searches")
data class SearchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val query: String,
    val results: String,       // JSON array of {title,url,snippet}
    val createdAt: Long
)

@Dao
interface MessageDao {
    @Insert suspend fun insert(m: MessageEntity): Long
    @Query("SELECT * FROM messages WHERE projectId = :p ORDER BY id ASC") fun observe(p: String): Flow<List<MessageEntity>>
    @Query("SELECT * FROM messages WHERE projectId = :p ORDER BY id DESC LIMIT :n") suspend fun last(p: String, n: Int): List<MessageEntity>
    @Query("DELETE FROM messages WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM messages WHERE projectId = :p") suspend fun clear(p: String)
}

@Dao
interface MemoryDao {
    @Insert suspend fun insert(m: MemoryEntity): Long
    @Update suspend fun update(m: MemoryEntity)
    @Query("DELETE FROM memories WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM memories WHERE projectId = :p OR projectId = 'global' ORDER BY createdAt DESC") fun observe(p: String): Flow<List<MemoryEntity>>
    @Query("SELECT * FROM memories WHERE projectId = :p OR projectId = 'global'") suspend fun all(p: String): List<MemoryEntity>
    @Query("SELECT * FROM memories WHERE projectId = :p AND category = :c ORDER BY id DESC LIMIT 1") suspend fun firstByCategory(p: String, c: String): MemoryEntity?
}

@Dao
interface ChunkDao {
    @Insert suspend fun insertAll(list: List<ChunkEntity>)
    @Query("DELETE FROM chunks WHERE projectId = :p AND path = :path") suspend fun deleteFile(p: String, path: String)
    @Query("DELETE FROM chunks WHERE projectId = :p") suspend fun deleteProject(p: String)
    @Query("SELECT * FROM chunks WHERE projectId = :p") suspend fun all(p: String): List<ChunkEntity>
    @Query("SELECT COUNT(DISTINCT path) FROM chunks WHERE projectId = :p") suspend fun fileCount(p: String): Int
    @Query("SELECT * FROM chunks WHERE projectId = :p AND embedding IS NULL LIMIT :n") suspend fun unembedded(p: String, n: Int): List<ChunkEntity>
    @Query("UPDATE chunks SET embedding = :e WHERE id = :id") suspend fun setEmbedding(id: Long, e: ByteArray)
    @Query("SELECT COUNT(*) FROM chunks WHERE projectId = :p AND embedding IS NOT NULL") suspend fun embeddedCount(p: String): Int
}

@Dao
interface SearchDao {
    @Insert suspend fun insert(s: SearchEntity): Long
    @Query("SELECT * FROM searches WHERE projectId = :p ORDER BY id DESC LIMIT 50") fun observe(p: String): Flow<List<SearchEntity>>
    @Query("DELETE FROM searches WHERE projectId = :p") suspend fun clear(p: String)
}

@Database(entities = [MessageEntity::class, MemoryEntity::class, ChunkEntity::class, SearchEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun messages(): MessageDao
    abstract fun memories(): MemoryDao
    abstract fun chunks(): ChunkDao
    abstract fun searches(): SearchDao
}
