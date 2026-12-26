package net.seilent.funekit.fake

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Disconnected
import net.seilent.funekit.api.LyricCopy
import net.seilent.funekit.api.LyricFind
import net.seilent.funekit.api.LyricHit
import net.seilent.funekit.api.LyricPicked
import net.seilent.funekit.api.LyricRound
import net.seilent.funekit.api.LyricSearch
import net.seilent.funekit.api.Lyrics
import net.seilent.funekit.core.Lrc
import net.seilent.funekit.core.write

class FakeLyrics internal constructor(private val set: FakeSet, private val latencyMs: Long, private val carried: Boolean) : Lyrics {
    private val offsets = ArrayList<Pair<Long, Int>>()
    private val offsetLock = SynchronizedObject()
    private val picks = HashMap<Long, String>()
    private val pickLock = SynchronizedObject()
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

    override fun search(track: Long): LyricSearch? {
        if (set == FakeSet.Empty) return null
        val t = Fixture.shelf(set).albums.firstNotNullOfOrNull { a -> a.tracks.firstOrNull { it.id == track } } ?: return null
        val text = stored(track) ?: return null
        if (Lrc.parse(text.encodeToByteArray()).lines.isEmpty()) return null
        return Hand(track, t.title, t.credit)
    }

    private inner class Hand(private val track: Long, override val title: String, override val artist: String) : LyricSearch {
        override fun search(title: String, artist: String): Flow<LyricFind> = flow {
            emit(LyricFind(emptyList(), LyricRound.Loading))
            delay(latencyMs)
            when (title) {
                NOTHING -> emit(LyricFind(emptyList(), LyricRound.Done))
                OFFLINE -> emit(LyricFind(emptyList(), LyricRound.Offline))
                DISCONNECTED -> throw Disconnected()
                BUSY -> throw Busy()
                else -> {
                    emit(LyricFind(HITS.take(FIRST), LyricRound.Loading))
                    delay(latencyMs)
                    emit(LyricFind(HITS, LyricRound.Done))
                }
            }
        }

        override suspend fun store(hit: LyricHit): LyricPicked {
            delay(latencyMs)
            return when (hit.key) {
                EMPTY -> LyricPicked.Empty
                OFFLINE -> LyricPicked.Offline
                TOAST -> LyricPicked.Toast(CARD_GONE)
                else -> {
                    synchronized(pickLock) { picks[track] = PICKED }
                    _revision.update { it + 1 }
                    LyricPicked.Done
                }
            }
        }
    }

    private fun stored(track: Long): String? = synchronized(pickLock) { picks[track] } ?: if (set == FakeSet.Empty) null else Fixture.shelf(set).lyrics[track]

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
        const val FIRST = 12
        const val NOTHING = "nothing"
        const val OFFLINE = "offline"
        const val DISCONNECTED = "disconnected"
        const val BUSY = "busy"
        const val EMPTY = "empty"
        const val TOAST = "toast"
        const val CARD_GONE = "card not available"
        const val PICKED = "[00:06.00]<00:06.00>the <00:06.30>lantern <00:07.10>hums <00:07.70>on <00:08.00>the <00:08.30>corner<00:09.40>\n" +
            "[00:12.00]<00:12.00>rain <00:12.60>on <00:12.90>the <00:13.20>tram <00:13.70>lines<00:14.60>\n" +
            "[00:18.00]<00:18.00>walking <00:18.80>home <00:19.50>the <00:19.80>long <00:20.50>way<00:21.60>"

        val HITS = listOf(
            LyricHit("Lantern Street", "Ada Merrow", 201_000, "hit1"),
            LyricHit("Lantern Street (acoustic)", "Ada Merrow", 187_000, EMPTY),
            LyricHit("Lantern Street", "Ada Merrow and the Quiet Hours", 205_000, OFFLINE),
            LyricHit("ランタン通り", "ゆうなぎ", 198_000, TOAST),
            LyricHit("Lantern Street (live at the Old Mill Hall on the second night of the long tour)", "Ada Merrow", 312_000, "hit5"),
            LyricHit("Lantern Street", "Pell Okafor", 233_000, "hit6"),
            LyricHit("Night Lantern", "Ada Merrow", 176_000, "hit7"),
            LyricHit("灯りの道", "みなと楽団", 244_000, "hit8"),
            LyricHit("Lantern Street (demo)", "Ada Merrow", 162_000, "hit9"),
            LyricHit("Lanterns", "The Paper Boats", 219_000, "hit10"),
            LyricHit("Lantern Street", "Ada Merrow with the Harbour Strings and the Evening Bell Choir", 207_000, "hit11"),
            LyricHit("Street Lanterns", "Ilse Brandt", 190_000, "hit12"),
            LyricHit("ランタンストリート", "アダ・メロウ", 201_000, "hit13"),
            LyricHit("Lantern Street", "Ada Merrow", 202_000, "hit14"),
            LyricHit("Lantern Street (remix)", "Kito Rhee", 254_000, "hit15"),
            LyricHit("提灯の街", "かもめ座", 188_000, "hit16"),
            LyricHit("Lantern Street (radio edit)", "Ada Merrow", 171_000, "hit17"),
            LyricHit("Lampenstraße", "Jens Holm", 209_000, "hit18"),
            LyricHit("Lantern Street", "Cove Ensemble", 226_000, "hit19"),
            LyricHit("Lantern Street (instrumental reprise)", "Ada Merrow", 143_000, "hit20"),
        )
    }
}
