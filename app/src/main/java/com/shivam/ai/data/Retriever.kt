package com.shivam.ai.data

import com.shivam.ai.ai.OpenAiClient
import kotlinx.coroutines.CancellationException

data class Hit(val path: String, val text: String, val score: Double)

/** Lexical retrieval (always available, works offline) + optional semantic re-ranking. */
object Retriever {
    private val STOP = setOf("the", "and", "for", "with", "that", "this", "from", "are", "you", "how", "what", "why", "can", "not")

    fun tokens(q: String): List<String> =
        Regex("[A-Za-z0-9_]{2,}").findAll(q.lowercase()).map { it.value }.filter { it !in STOP }.distinct().toList()

    private fun count(hay: String, needle: String): Int {
        var i = 0; var n = 0
        while (true) { i = hay.indexOf(needle, i); if (i < 0) return n; n++; i += needle.length }
    }

    fun lexScore(toks: List<String>, c: ChunkEntity): Double {
        val t = c.text.lowercase(); val p = c.path.lowercase()
        return toks.sumOf { tk -> minOf(count(t, tk), 5) + (if (p.contains(tk)) 3 else 0) }.toDouble()
    }

    fun rank(query: String, chunks: List<ChunkEntity>, k: Int): List<Hit> {
        val toks = tokens(query)
        if (toks.isEmpty()) return emptyList()
        return chunks.map { Hit(it.path, it.text, lexScore(toks, it)) }
            .filter { it.score > 0 }.sortedByDescending { it.score }.distinctBy { it.path + it.text.hashCode() }.take(k)
    }

    fun rankMemories(query: String, mems: List<MemoryEntity>, k: Int): List<MemoryEntity> {
        val toks = tokens(query)
        return mems.map { m -> m to toks.sumOf { count(m.text.lowercase(), it) } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(k).map { it.first }
    }
}

/** Builds/uses embeddings via the provider's /embeddings endpoint. Content is sent to the provider ONLY when the user taps Build. */
class SemanticIndex(private val client: OpenAiClient, private val chunks: ChunkDao, private val settings: Settings) {
    fun enabled() = settings.embeddingModel.isNotBlank() && settings.sendFilesToModel

    suspend fun build(project: String, maxChunks: Int = 1500, onProgress: (Int) -> Unit = {}): Int {
        var done = 0
        while (done < maxChunks) {
            val batch = chunks.unembedded(project, 16)
            if (batch.isEmpty()) break
            val vecs = client.embed(batch.map { it.text.take(2000) })
            batch.zip(vecs).forEach { (c, v) -> chunks.setEmbedding(c.id, Vec.pack(v)) }
            done += batch.size; onProgress(done)
        }
        return done
    }

    suspend fun queryVec(q: String): FloatArray? = try { client.embed(listOf(q)).firstOrNull() }
    catch (e: CancellationException) { throw e } catch (e: Exception) { null }
}

class MemoryStore(
    private val dao: MemoryDao, private val chunks: ChunkDao, private val settings: Settings,
    private val semantic: SemanticIndex? = null
) {
    /** Returns null when memory is disabled for the project or the text looks like a secret. */
    suspend fun add(project: String, category: String, text: String, sourceFile: String?, provenance: String): Long? {
        if (project != "global" && !settings.isMemoryEnabled(project)) return null
        if (com.shivam.ai.security.SecretScanner.containsSecret(text)) return null
        return dao.insert(MemoryEntity(projectId = project, category = category, text = text.take(4000),
            sourceFile = sourceFile, provenance = provenance, createdAt = System.currentTimeMillis()))
    }

    suspend fun searchMemories(project: String, q: String, k: Int = 5): List<MemoryEntity> =
        if (!settings.isMemoryEnabled(project)) emptyList() else Retriever.rankMemories(q, dao.all(project), k)

    /** Hybrid ranking when embeddings exist and can be fetched; otherwise (offline, error, not built) pure keyword ranking. */
    suspend fun searchChunks(project: String, q: String, k: Int = 5): List<Hit> {
        if (!settings.isMemoryEnabled(project)) return emptyList()
        val all = chunks.all(project)
        val qv = if (semantic?.enabled() == true && all.any { it.embedding != null }) semantic.queryVec(q) else null
        if (qv == null) return Retriever.rank(q, all, k)
        val toks = Retriever.tokens(q)
        val lex = all.map { Retriever.lexScore(toks, it) }
        val maxLex = (lex.maxOrNull() ?: 0.0).let { if (it <= 0.0) 1.0 else it }
        return all.indices.map { i ->
            val c = all[i]
            val cos = c.embedding?.let { Vec.cosine(qv, Vec.unpack(it)) } ?: 0.0
            Hit(c.path, c.text, 0.4 * (lex[i] / maxLex) + 0.6 * maxOf(cos, 0.0))
        }.filter { it.score > 0.08 }.sortedByDescending { it.score }.distinctBy { it.path + it.text.hashCode() }.take(k)
    }
}
