package com.noisefit.halo.controller.proto

import java.io.ByteArrayOutputStream

data class ProtoNode(
    val fields: Map<Int, List<Any>> = emptyMap()
) {
    fun getInt(field: Int): Long? = (fields[field]?.firstOrNull() as? Long)
    fun getIntOrNull(field: Int): Int? = getInt(field)?.toInt()
    fun getStr(field: Int): String? {
        val v = fields[field]?.firstOrNull() ?: return null
        return when (v) {
            is String -> v
            is ByteArray -> v.toString(Charsets.UTF_8)
            else -> v.toString()
        }
    }
    fun getBytes(field: Int): ByteArray? = fields[field]?.firstOrNull() as? ByteArray
    fun getMsg(field: Int): ProtoNode? {
        val raw = getBytes(field) ?: return null
        return SEWearCodec.decode(raw)
    }
    fun getMsgList(field: Int): List<ProtoNode> =
        fields[field].orEmpty().mapNotNull { (it as? ByteArray)?.let(SEWearCodec::decode) }
}

object SEWearCodec {

    fun encodeVarint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
        return out.toByteArray()
    }

    fun varintField(fieldNum: Int, value: Int): ByteArray = varintField(fieldNum, value.toLong() and 0xFFFFFFFFL)

    fun varintField(fieldNum: Int, value: Long): ByteArray {
        return encodeVarint(((fieldNum shl 3) or 0).toLong()) + encodeVarint(value)
    }

    fun bytesField(fieldNum: Int, data: ByteArray): ByteArray {
        return encodeVarint(((fieldNum shl 3) or 2).toLong()) + encodeVarint(data.size.toLong()) + data
    }

    fun stringField(fieldNum: Int, text: String): ByteArray {
        return bytesField(fieldNum, text.toByteArray(Charsets.UTF_8))
    }

    fun concat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val res = ByteArray(total)
        var off = 0
        for (p in parts) {
            System.arraycopy(p, 0, res, off, p.size)
            off += p.size
        }
        return res
    }

    fun decode(buf: ByteArray): ProtoNode {
        val map = linkedMapOf<Int, MutableList<Any>>()
        var i = 0

        fun readVarint(): Long {
            var res = 0L
            var shift = 0
            while (i < buf.size) {
                val b = buf[i++].toInt() and 0xFF
                res = res or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return res
                shift += 7
            }
            return res
        }

        try {
            while (i < buf.size) {
                val tag = readVarint().toInt()
                val field = tag ushr 3
                val wire = tag and 7
                if (field == 0) break
                val valObj: Any = when (wire) {
                    0 -> readVarint()
                    2 -> {
                        val len = readVarint().toInt().coerceAtMost(buf.size - i)
                        val sub = buf.copyOfRange(i, i + len)
                        i += len
                        sub
                    }
                    5 -> {
                        val sub = buf.copyOfRange(i, (i + 4).coerceAtMost(buf.size))
                        i += 4
                        sub
                    }
                    1 -> {
                        val sub = buf.copyOfRange(i, (i + 8).coerceAtMost(buf.size))
                        i += 8
                        sub
                    }
                    else -> break
                }
                map.getOrPut(field) { mutableListOf() }.add(valObj)
            }
        } catch (_: Exception) {
        }
        return ProtoNode(map)
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02x".format(it) }

    fun parseHex(hex: String): ByteArray {
        val clean = hex.trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        return ByteArray(clean.size) { clean[it].toInt(16).toByte() }
    }
}
