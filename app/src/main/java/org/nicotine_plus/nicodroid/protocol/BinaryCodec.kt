package org.nicotine_plus.nicodroid.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.Inflater

class SlskWriter {
    private val out = ByteArrayOutputStream()

    fun writeUInt8(v: Int) {
        out.write(v and 0xFF)
    }

    fun writeBool(v: Boolean) {
        out.write(if (v) 1 else 0)
    }

    fun writeUInt32(v: Long) {
        val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(v.toInt())
        out.write(buf.array())
    }

    fun writeUInt32(v: Int) = writeUInt32(v.toLong())

    fun writeUInt64(v: Long) {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(v)
        out.write(buf.array())
    }

    fun writeString(s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        writeUInt32(bytes.size)
        out.write(bytes)
    }

    fun writeBytes(b: ByteArray) {
        out.write(b)
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    fun frame(code: Int): ByteArray {
        val body = out.toByteArray()
        val totalLen = 4 + body.size
        val framed = ByteArray(4 + totalLen)
        val hdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        hdr.putInt(totalLen)
        hdr.putInt(code)
        System.arraycopy(hdr.array(), 0, framed, 0, 8)
        System.arraycopy(body, 0, framed, 8, body.size)
        return framed
    }

    fun framePeerInit(code: Int): ByteArray {
        val body = out.toByteArray()
        val totalLen = 1 + body.size
        val framed = ByteArray(4 + totalLen)
        val hdr = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        hdr.putInt(totalLen)
        System.arraycopy(hdr.array(), 0, framed, 0, 4)
        framed[4] = (code and 0xFF).toByte()
        System.arraycopy(body, 0, framed, 5, body.size)
        return framed
    }
}

class SlskReader(private val data: ByteArray, startOffset: Int = 0) {
    var offset: Int = startOffset
        private set

    val remaining: Int
        get() = (data.size - offset).coerceAtLeast(0)

    fun readUInt8(): Int {
        if (offset >= data.size) return 0
        return data[offset++].toInt() and 0xFF
    }

    fun readBool(): Boolean = readUInt8() != 0

    fun readUInt32(): Long {
        if (remaining < 4) {
            offset = data.size
            return 0L
        }
        val v = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
        offset += 4
        return v.toLong() and 0xFFFFFFFFL
    }

    fun readInt32(): Int {
        if (remaining < 4) {
            offset = data.size
            return 0
        }
        val v = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
        offset += 4
        return v
    }

    fun readUInt64(): Long {
        if (remaining < 8) {
            offset = data.size
            return 0L
        }
        val v = ByteBuffer.wrap(data, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long
        offset += 8
        return v
    }

    fun readString(): String {
        val len = readInt32()
        if (len <= 0 || len > remaining) {
            if (len > remaining) offset = data.size
            return ""
        }
        val s = String(data, offset, len, Charsets.UTF_8)
        offset += len
        return s
    }

    fun readBytes(len: Int): ByteArray {
        val safeLen = len.coerceIn(0, remaining)
        val out = data.copyOfRange(offset, offset + safeLen)
        offset += safeLen
        return out
    }

    fun readRemainingBytes(): ByteArray = readBytes(remaining)

    fun readIpAddress(): String {
        if (remaining < 4) {
            offset = data.size
            return "0.0.0.0"
        }
        val b0 = data[offset++].toInt() and 0xFF
        val b1 = data[offset++].toInt() and 0xFF
        val b2 = data[offset++].toInt() and 0xFF
        val b3 = data[offset++].toInt() and 0xFF
        return "$b3.$b2.$b1.$b0"
    }

    companion object {
        fun inflateZlib(compressed: ByteArray): ByteArray {
            val inflater = Inflater()
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            try {
                while (!inflater.finished()) {
                    val count = inflater.inflate(buf)
                    if (count == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                    } else {
                        out.write(buf, 0, count)
                    }
                }
            } finally {
                inflater.end()
            }
            return out.toByteArray()
        }

        fun deflateZlib(raw: ByteArray): ByteArray {
            val deflater = Deflater()
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            try {
                while (!deflater.finished()) {
                    val count = deflater.deflate(buf)
                    if (count > 0) out.write(buf, 0, count)
                }
            } finally {
                deflater.end()
            }
            return out.toByteArray()
        }
    }
}
