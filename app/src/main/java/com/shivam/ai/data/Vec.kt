package com.shivam.ai.data

import java.nio.ByteBuffer
import kotlin.math.sqrt

object Vec {
    fun pack(v: FloatArray): ByteArray {
        val bb = ByteBuffer.allocate(v.size * 4); v.forEach { bb.putFloat(it) }; return bb.array()
    }
    fun unpack(b: ByteArray): FloatArray {
        val fb = ByteBuffer.wrap(b).asFloatBuffer(); return FloatArray(fb.remaining()).also { fb.get(it) }
    }
    fun cosine(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
    }
}
