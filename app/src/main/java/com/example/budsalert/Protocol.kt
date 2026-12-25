package com.example.budsalert

import java.io.DataInputStream

data class Level(val percent: Int, val charging: Boolean)

class Frame(val command: Int, val payload: List<Int>)

object Protocol {
    fun frame(command: Int, seq: Int, vararg payload: Int): ByteArray =
        (listOf(0xAA, 7 + payload.size, 0, 0, command and 0xFF, command shr 8, seq and 0xFF, payload.size, 0) +
            payload.toList()).map { it.toByte() }.toByteArray()

    fun read(input: DataInputStream): Frame? {
        while (input.readUnsignedByte() != 0xAA) Unit
        var length = 0
        var shift = 0
        do {
            val b = input.readUnsignedByte()
            length = length or ((b and 0x7F) shl shift)
            shift += 7
        } while (b >= 0x80 && shift < 21)
        if (length !in 7..2048) return null
        val f = ByteArray(length).also { input.readFully(it) }.map { it.toInt() and 0xFF }
        return Frame(f[2] or (f[3] shl 8), f.drop(7))
    }

    /** id -> level: 1 left, 2 right, 3 case. Pairs start after two header bytes. */
    fun battery(p: List<Int>) = p.drop(2).chunked(2).take(p[1]).filter { it.size == 2 }
        .associate { (id, v) -> id to Level(v and 0x7F, v >= 0x80) }
}
