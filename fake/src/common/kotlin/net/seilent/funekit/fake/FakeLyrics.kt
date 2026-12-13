package net.seilent.funekit.fake

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.seilent.funekit.api.LyricCopy
import net.seilent.funekit.api.Lyrics
import net.seilent.funekit.core.Lrc
import net.seilent.funekit.core.write

class FakeLyrics internal constructor(private val set: FakeSet, private val latencyMs: Long, private val carried: Boolean) : Lyrics {
    private val offsets = ArrayList<Pair<Long, Int>>()
    private val offsetLock = SynchronizedObject()
    private val _fetch = MutableStateFlow(false)
    private val _revision = MutableStateFlow(0L)

    override val fetch: StateFlow<Boolean> = _fetch.asStateFlow()

    override val revision: StateFlow<Long> = _revision.asStateFlow()

    override suspend fun setFetch(on: Boolean) {
        _fetch.value = on
    }

    override suspend fun lyrics(track: Long): String? {
        delay(latencyMs)
        return if (carried) served(track)?.text else stored(track)
    }

    override suspend fun copy(track: Long): LyricCopy? {
        if (!carried) return super.copy(track)
        delay(latencyMs)
        return served(track)
    }

    override suspend fun offsetMs(track: Long): Int {
        delay(latencyMs)
        return synchronized(offsetLock) { offsetOf(track) }
    }

    override suspend fun setOffset(track: Long, ms: Int) {
        delay(latencyMs)
        setNow(track, ms)
        if (carried) _revision.update { it + 1 }
    }

    private fun stored(track: Long): String? = if (set == FakeSet.Empty) null else Fixture.shelf(set).lyrics[track]

    private fun served(track: Long): LyricCopy? {
        val text = stored(track) ?: return null
        val ms = synchronized(offsetLock) { offsetOf(track) }
        val lines = Lrc.parse(text.encodeToByteArray()).lines
        if (lines.isEmpty()) return LyricCopy(text, ms)
        return LyricCopy(Lrc.write(Lrc.shift(lines, ms.toLong())) ?: error("FakeLyrics: fixture lyrics of track $track refused by Lrc.write"), ms)
    }

    private fun offsetOf(track: Long): Int = offsets.firstOrNull { it.first == track }?.second ?: 0

    private fun setNow(track: Long, ms: Int) = synchronized(offsetLock) {
        offsets.removeAll { it.first == track }
        if (ms != 0) offsets += track to ms
        if (offsets.size > CAP) offsets.removeAt(0)
        Unit
    }

    private companion object {
        const val CAP = 4096
    }
}
