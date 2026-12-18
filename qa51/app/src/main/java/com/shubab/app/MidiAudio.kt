package com.shubab.app

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.*

class MidiPitch private constructor(private val notes: List<MelodyNote>) {
    fun noteAt(second: Double): MelodyNote? {
        val index = notes.binarySearchBy(second) { it.start }
        return notes.getOrNull(if (index >= 0) index else -index - 2)?.takeIf { second < it.end }
    }

    companion object {
        fun from(notes: List<MelodyNote>): MidiPitch {
            val ordered = notes.sortedBy { it.start }
            require(ordered.isNotEmpty() && ordered.zipWithNext().none { (a, b) -> a.end > b.start }) {
                "보코더 제어에는 겹치는 음표가 없는 단선율 MIDI가 필요합니다."
            }
            return MidiPitch(ordered)
        }
    }
}

internal object MidiAudio {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_NOTES = 20_000
    private data class TimedNote(val pitch: Int, val start: Long, val end: Long,val velocity:Int)
    private data class Tempo(val tick: Long, val micros: Int)

    fun read(input: InputStream, check: () -> Unit = {}): List<MelodyNote> = readPart(input,false,null,check)
    fun readPart(input:InputStream,drums:Boolean,velocities:MutableList<Int>?=null,check:()->Unit={}):List<MelodyNote> {
        val source = DataInputStream(input)
        require(source.readInt() == 0x4D546864 && source.readInt() == 6) { "올바른 MIDI 헤더가 필요합니다." }
        val format = source.readUnsignedShort()
        val tracks = source.readUnsignedShort()
        val division = source.readUnsignedShort()
        require(format in 0..1 && tracks in 1..128 && (format != 0 || tracks == 1) && division in 1..32767) {
            "표준 MIDI 형식 0·1과 박자 기반 시간만 지원합니다."
        }
        val notes = mutableListOf<TimedNote>()
        val tempos = mutableListOf(Tempo(0, 500_000))
        var remaining = MAX_BYTES
        repeat(tracks) {
            check()
            require(source.readInt() == 0x4D54726B) { "MIDI 트랙을 읽을 수 없습니다." }
            val size = source.readInt()
            require(size in 1..remaining) { "MIDI 파일이 너무 크거나 손상되었습니다." }
            remaining -= size
            val reader = DataInputStream(source.readNBytesCompat(size).inputStream())
            val active = mutableMapOf<Int, ArrayDeque<Pair<Long,Int>>>()
            var tick = 0L
            var running = 0
            var end = false
            while (reader.available() > 0 && !end) {
                check()
                tick += reader.variable()
                val first = reader.readUnsignedByte()
                val event = if (first >= 128) first else running
                when {
                    event == 0xff -> {
                        running = 0
                        val type = reader.readUnsignedByte()
                        val length = reader.variable()
                        require(length <= reader.available())
                        if (type == 0x51 && length == 3) {
                            val tempo = reader.readUnsignedByte() shl 16 or
                                (reader.readUnsignedByte() shl 8) or reader.readUnsignedByte()
                            require(tempo > 0)
                            tempos.add(Tempo(tick, tempo))
                        } else reader.skipBytes(length)
                        end = type == 0x2f
                    }
                    event == 0xf0 || event == 0xf7 -> {
                        running = 0
                        val length = reader.variable()
                        require(length <= reader.available())
                        reader.skipBytes(length)
                    }
                    event in 0x80..0xef -> {
                        running = event
                        val command = event and 0xf0
                        val key = if (first < 128) first else reader.readUnsignedByte()
                        val value = if (command == 0xc0 || command == 0xd0) 0 else reader.readUnsignedByte()
                        require(key < 128 && value < 128)
                        val channel = event and 15
                        val id = channel * 128 + key
                        if ((channel == 9)==drums && (command == 0x80 || command == 0x90)) {
                            if (command == 0x90 && value > 0) active.getOrPut(id) { ArrayDeque() }.addLast(tick to value)
                            else active[id]?.removeFirstOrNull()?.let { (start,velocity) ->
                                if (start < tick) notes.add(TimedNote(key,start,tick,velocity))
                                require(notes.size <= MAX_NOTES) { "MIDI 음표가 너무 많습니다." }
                            }
                        }
                    }
                    else -> error("지원하지 않는 MIDI 이벤트입니다.")
                }
            }
        }
        val changes = tempos.sortedBy { it.tick }.distinctLastTick()
        val seconds = DoubleArray(changes.size)
        for (i in 1 until changes.size) {
            seconds[i] = seconds[i-1] + (changes[i].tick - changes[i-1].tick) *
                changes[i-1].micros.toDouble() / (division * 1e6)
        }
        fun time(tick: Long): Double {
            val position = changes.binarySearchBy(tick) { it.tick }
            val index = if (position >= 0) position else -position - 2
            return seconds[index] + (tick - changes[index].tick) * changes[index].micros.toDouble() / (division * 1e6)
        }
        return notes.sortedBy{it.start}.map { velocities?.add(it.velocity); MelodyNote(it.pitch, time(it.start), time(it.end)) }
    }

    private fun List<Tempo>.distinctLastTick(): List<Tempo> =
        asReversed().distinctBy { it.tick }.asReversed()

    private fun DataInputStream.readNBytesCompat(size: Int): ByteArray = ByteArray(size).also { readFully(it) }

    private fun DataInputStream.variable(): Int {
        var total = 0
        repeat(4) {
            val byte = readUnsignedByte()
            total = (total shl 7) or (byte and 127)
            if (byte < 128) return total
        }
        error("MIDI 시간 값이 손상되었습니다.")
    }

    /** Preview handles overlapping notes. Carrier control uses MidiPitch's monophonic constraint. */
    fun synthesize(notes: List<MelodyNote>, check: () -> Unit = {}): AudioData {
        val rate = 24000
        val end = notes.maxOfOrNull { it.end } ?: 0.0
        require(end > 0 && end <= 600 && notes.size <= MAX_NOTES && notes.sumOf { it.end - it.start } <= 1800) {
            "MIDI 전체 듣기는 최대 10분, 합산 음표 길이 30분까지 지원합니다."
        }
        val output = FloatArray(ceil(end * rate).toInt() + rate / 20)
        for (note in notes) {
            check()
            val start = (note.start * rate).roundToInt()
            val count = ((note.end - note.start) * rate).roundToInt()
            val step = 2 * PI * noteFrequency(note.midi) / rate
            for (i in 0 until count) {
                val envelope = min(1.0, min(i / (rate * .012), (count - i) / (rate * .04)))
                val phase = i * step
                output[start+i] += ((sin(phase) + .22*sin(phase*2) + .09*sin(phase*3)) * envelope * .19).toFloat()
            }
        }
        for (i in output.indices) { if (i % 65536 == 0) check(); output[i] = tanh(output[i]) }
        return AudioData(arrayOf(output),rate)
    }
}

internal fun noteFrequency(midi: Int): Double = 440 * 2.0.pow((midi - 69) / 12.0)
