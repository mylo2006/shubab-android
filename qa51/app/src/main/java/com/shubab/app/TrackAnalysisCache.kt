package com.shubab.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Private, bounded cache of source-time analysis. Source PCM and presets are never stored here. */
internal class TrackAnalysisCache(private val dir: File) {
    data class Entry(val music: MusicResult, val map: FollowMap)
    companion object {
        private const val FORMAT = 14
        private const val MAX_ITEMS = 200_000
        private const val MAX_BYTES = 24L * 1024 * 1024
        private const val MAX_FILES = 12
    }

    // Fingerprint the actual decoded content, rather than trusting a reused URI, filename or duration.
    fun key(melody: AudioData, harmony: AudioData, hasRhythm: Boolean, check: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val block = ByteBuffer.allocate(64 * 1024)
        fun flush() { digest.update(block.array(), 0, block.position()); block.clear() }
        fun put(value: Int) { if (block.remaining() < 4) flush(); block.putInt(value) }
        fun audio(data: AudioData) {
            put(data.sampleRate); put(data.channels)
            for (channel in data.samples) {
                put(channel.size)
                for (i in channel.indices) {
                    if (i % 32768 == 0) check()
                    put(channel[i].toRawBits())
                }
            }
        }
        put(FORMAT); put(if (hasRhythm) 1 else 0); audio(melody)
        put(if (melody === harmony) 1 else 0)
        if (melody !== harmony) audio(harmony)
        flush()
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun get(key: String): Entry? {
        val file = File(dir, "$key.map")
        if (file.length() !in 1..MAX_BYTES) return null
        return try {
            val value = DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != FORMAT || input.readUTF() != key) throw IOException("Invalid analysis cache")
                val music = input.music()
                val tracks = Array(4) { input.strikes() }
                val beats = input.beats()
                val result = Entry(music, FollowMap(tracks, beats, input.strikes(), input.strikes(),
                    input.optionalInt(), input.optionalInt()))
                if (input.read() != -1) throw IOException("Unexpected analysis cache content")
                result
            }
            file.setLastModified(System.currentTimeMillis())
            value
        } catch (_: IOException) {
            file.delete()
            null
        }
    }

    fun put(key: String, value: Entry, check: () -> Unit) {
        var temp: File? = null
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return
            temp = File.createTempFile("pending-", ".tmp", dir)
            val map = value.map
            DataOutputStream(temp.outputStream().buffered()).use { out ->
                out.writeInt(FORMAT); out.writeUTF(key); out.music(value.music)
                for (track in map.tracks) { check(); out.strikes(track) }
                out.beats(map.beats); out.strikes(map.roots); out.strikes(map.kicks)
                out.optionalInt(map.downbeatIndex); out.optionalInt(map.beatsPerBar)
            }
            check()
            if (temp.length() <= MAX_BYTES && temp.renameTo(File(dir, "$key.map"))) {
                var retained = 0L
                dir.listFiles { file -> file.name.endsWith(".map") }?.sortedByDescending { it.lastModified() }
                    ?.forEachIndexed { index, file ->
                        retained += file.length()
                        if (index >= MAX_FILES || retained > MAX_BYTES) file.delete()
                    }
            }
        } catch (_: IOException) {
            // Storage pressure or a broken cache never prevents analysis/playback.
        } finally {
            temp?.delete()
        }
    }

    private fun DataInputStream.count(max: Int = MAX_ITEMS): Int = readInt().also {
        if (it !in 0..max) throw IOException("Invalid analysis item count")
    }
    private fun DataInputStream.finite() = readDouble().also { if (!it.isFinite()) throw IOException("Invalid number") }
    private fun DataInputStream.number() = readFloat().also { if (!it.isFinite()) throw IOException("Invalid number") }
    private fun DataInputStream.optionalInt() = readInt().takeUnless { it == -1 }
    private fun DataOutputStream.optionalInt(value: Int?) = writeInt(value ?: -1)
    private fun DataInputStream.beats(): DoubleArray = DoubleArray(count()) { finite() }.also {
        for (i in 1 until it.size) if (it[i] <= it[i-1]) throw IOException("Unsorted beat map")
    }
    private fun DataOutputStream.beats(value: DoubleArray) { writeInt(value.size); value.forEach(::writeDouble) }
    private fun DataOutputStream.pulse(value: PulseEstimate?) {
        writeBoolean(value != null)
        value?.let { beats(it.beats.toDoubleArray()); writeDouble(it.confidence); optionalInt(it.beatsPerBar); optionalInt(it.downbeatIndex) }
    }
    private fun DataInputStream.pulse(): PulseEstimate? = if (readBoolean())
        PulseEstimate(beats().asList(), finite(), optionalInt(), optionalInt()) else null
    private fun DataOutputStream.music(value: MusicResult) {
        writeInt(value.notes.size)
        for (n in value.notes) { writeInt(n.midi); writeDouble(n.start); writeDouble(n.end) }
        writeInt(value.chords.size)
        for (c in value.chords) { writeUTF(c.name); writeDouble(c.start) }
        optionalInt(value.bpm); writeUTF(value.key.orEmpty()); pulse(value.pulse)
        writeBoolean(value.rhythmClockAnalyzed)
        val rhythm = value.rhythmPulse
        writeBoolean(rhythm != null)
        rhythm?.let {
            writeInt(it.bpm); beats(it.beats.toDoubleArray()); writeDouble(it.confidence)
            optionalInt(it.beatsPerBar); optionalInt(it.downbeatIndex); writeBoolean(it.varying)
        }
    }
    private fun DataInputStream.music(): MusicResult {
        val notes = List(count()) { MelodyNote(readInt(), finite(), finite()) }
        val chords = List(count()) { ChordSpan(readUTF(), finite()) }
        val bpm = optionalInt(); val key = readUTF().ifEmpty { null }; val legacy = pulse()
        val analyzed = readBoolean()
        val rhythm = if (readBoolean()) {
            val tempo = readInt()
            RhythmPulse(beats().asList(), tempo, finite(), optionalInt(), optionalInt(), readBoolean())
        } else null
        return MusicResult(notes, chords, bpm, key, legacy, rhythm, analyzed)
    }
    private fun DataOutputStream.strikes(events: List<Strike>) {
        writeInt(events.size)
        for (e in events) {
            writeDouble(e.time); writeFloat(e.level); writeInt(e.note); writeDouble(e.duration)
            val curve = e.contour
            writeInt(curve?.size ?: 0); curve?.forEach(::writeDouble); writeDouble(e.contourStep)
            val color = e.color
            writeBoolean(color != null)
            if (color != null) {
                writeBoolean(color.room != null); color.room?.let(::writeFloat)
                writeFloat(color.tone); writeFloat(color.width)
            }
        }
    }
    private fun DataInputStream.strikes(): List<Strike> = List(count()) {
        val time = finite(); val level = number(); val note = readInt(); val duration = finite()
        val length = count(24000)
        if (length == 1) throw IOException("Invalid contour")
        val curve = if (length == 0) null else DoubleArray(length) { finite() }
        val step = finite()
        if (time < 0 || duration < 0 || step <= 0 || note !in 0..127) throw IOException("Invalid event")
        val color = if (readBoolean()) StrikeColor(if (readBoolean()) number() else null, number(), number()) else null
        Strike(time, level, note, duration, curve, color, step)
    }.also { events ->
        for (j in 1 until events.size) if (events[j].time < events[j-1].time) throw IOException("Unsorted event map")
    }
}
