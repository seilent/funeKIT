package net.seilent.funekit.screens.host

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.seilent.funekit.kit.stack.PadPress
import net.seilent.funekit.screens.eq.EqPage
import net.seilent.funekit.screens.eq.EqScreen
import net.seilent.funekit.screens.music.nowplaying.LyricsStyle
import net.seilent.funekit.screens.music.nowplaying.NoSynced
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.OffsetEdit
import net.seilent.funekit.screens.music.nowplaying.PhoneLyrics
import net.seilent.funekit.screens.music.nowplaying.PhoneRepeat
import net.seilent.funekit.screens.music.nowplaying.PhoneTrack
import net.seilent.funekit.screens.music.overlay.SheetDelete
import net.seilent.funekit.screens.music.overlay.SheetExtra
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.settings.ArtBrowseScreen
import net.seilent.funekit.screens.settings.ArtPickScreen
import net.seilent.funekit.screens.settings.RescanScreen
import net.seilent.funekit.screens.settings.SettingsPage
import net.seilent.funekit.screens.settings.SettingsScreen

class PhoneSession(
    val track: PhoneTrack,
    val toggle: () -> Unit,
    val shuffle: ((Boolean) -> Unit)? = null,
    val repeat: ((PhoneRepeat) -> Unit)? = null,
    val skip: (Int) -> Unit,
)

private val noBackdrop: StateFlow<NpPicture?> = MutableStateFlow<NpPicture?>(null).asStateFlow()

interface MusicApp<S : Any> {
    fun music(s: S): MusicEntry?

    fun screen(e: MusicEntry): S

    fun homeHas(word: String): Boolean

    fun homeItem(word: String): Int

    fun homeBusy(now: Long): Boolean

    fun homeLand()

    fun homeFront(): Boolean

    val bottomBand: Boolean get() = true

    fun cancel(top: S?)

    val phone: StateFlow<PhoneSession?>

    val backdrop: StateFlow<NpPicture?> get() = noBackdrop

    fun backdropCurrent(track: Long?, shown: NpPicture): Boolean = true

    fun backdropWanted(track: Long?): Boolean = true

    val lyricsView: Boolean get() = false

    val lyricsMode: Boolean get() = false

    fun lyricsModeChanged(on: Boolean) {}

    val lyricsStyle: LyricsStyle get() = LyricsStyle.Text

    val mvOffered: Boolean get() = true

    val noSynced: NoSynced get() = NoSynced.Saver

    val idleReturn: Boolean get() = true

    val padFocus: Boolean get() = false

    fun pagePad(s: S, p: PadPress, now: Long): Boolean = false

    fun homePad(p: PadPress, now: Long): Boolean = false

    fun npArtHold(): Boolean = false

    fun npSongArtShown() {}

    fun offset(track: Long): OffsetEdit? = null

    suspend fun sheetDelete(t: SheetTarget): SheetDelete? = null

    suspend fun deleting(t: SheetTarget): Boolean = false

    fun sheetExtras(t: SheetTarget): List<SheetExtra> = emptyList()

    val phoneLyrics: PhoneLyrics? get() = null

    fun log(line: String) {}

    fun settings(s: S): SettingsScreen? = null

    val settingsPages: List<SettingsPage> get() = emptyList()

    fun eq(s: S): EqScreen? = null

    val eqPages: List<EqPage> get() = emptyList()

    fun rescan(s: S): RescanScreen? = null

    fun artBrowse(s: S): ArtBrowseScreen? = null

    fun artPick(s: S): ArtPickScreen? = null

    fun npKeyArt(): List<NpKeyVerb> = emptyList()
}

interface VolumeLevel {
    fun percent(): Int

    fun stepPct(): Int

    suspend fun step(detents: Int)

    suspend fun set(pct: Int)

    fun maxPct(): Int? = null
}
