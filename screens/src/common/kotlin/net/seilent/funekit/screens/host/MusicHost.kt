package net.seilent.funekit.screens.host

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.Case
import net.seilent.funekit.Insets
import net.seilent.funekit.Kit
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.fxU
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Card
import net.seilent.funekit.api.Disconnected
import net.seilent.funekit.api.EngineEvent
import net.seilent.funekit.api.Expired
import net.seilent.funekit.api.FailFast
import net.seilent.funekit.api.Kind as ApiKind
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.LyricFind
import net.seilent.funekit.api.LyricHit
import net.seilent.funekit.api.LyricPicked
import net.seilent.funekit.api.LyricRound
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.NoCard
import net.seilent.funekit.api.NoSpace
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Refused
import net.seilent.funekit.api.Renamed
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.ScanProgress
import net.seilent.funekit.api.Stale
import net.seilent.funekit.core.AutoEq
import net.seilent.funekit.core.PlaylistName
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Jump
import net.seilent.funekit.kit.JumpGrid
import net.seilent.funekit.kit.JumpGridOverlay
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.MenuOverlay
import net.seilent.funekit.kit.NavGround
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.StatusState
import net.seilent.funekit.kit.Toast
import net.seilent.funekit.kit.ToastStrip
import net.seilent.funekit.kit.keyInto
import net.seilent.funekit.kit.keyPage
import net.seilent.funekit.kit.keyStep
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.NpForm
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.motion.rememberOverlayFrame
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.npStatus
import net.seilent.funekit.kit.overlay.VolumeDrawn
import net.seilent.funekit.kit.overlay.VolumeHud
import net.seilent.funekit.kit.overlay.VolumeLayer
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberChrome
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.rememberStatusInk
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverPositionAt
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.Worker
import net.seilent.funekit.kit.saver.mv.MvFrame
import net.seilent.funekit.kit.saver.mv.SaverMv
import net.seilent.funekit.kit.saver.mv.saverMv
import net.seilent.funekit.kit.saver.mv.saverMvGround
import net.seilent.funekit.kit.saver.mv.saverMvRest
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.kit.saver.t16Scale
import net.seilent.funekit.kit.statusRow
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.stack.KeyPress
import net.seilent.funekit.kit.stack.MovePaint
import net.seilent.funekit.kit.stack.NO_ALBUM
import net.seilent.funekit.kit.stack.PadKey
import net.seilent.funekit.kit.stack.PadKind
import net.seilent.funekit.kit.stack.PadPress
import net.seilent.funekit.kit.stack.PadRepeat
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.PageStack
import net.seilent.funekit.kit.stack.PageStackClock
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.kit.stack.PlayOpen
import net.seilent.funekit.kit.stack.Turn
import net.seilent.funekit.kit.stack.padDead
import net.seilent.funekit.kit.stack.padKeyOf
import net.seilent.funekit.kit.textWidth
import net.seilent.funekit.kit.toastLineFits
import net.seilent.funekit.kit.toastPlace
import net.seilent.funekit.kit.toastSurface
import net.seilent.funekit.kit.touch.BlockBelow
import net.seilent.funekit.kit.touch.Gesture
import net.seilent.funekit.kit.touch.Pan
import net.seilent.funekit.kit.touch.Swipe
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.px
import net.seilent.funekit.screens.Screens
import net.seilent.funekit.screens.eq.EqActs
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqLayer
import net.seilent.funekit.screens.eq.EqLine
import net.seilent.funekit.screens.eq.EqModel
import net.seilent.funekit.screens.eq.EqPage
import net.seilent.funekit.screens.eq.EqRowsPane
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.PageModels
import net.seilent.funekit.screens.music.PivotPage
import net.seilent.funekit.screens.music.albcol.AlbumColModel
import net.seilent.funekit.screens.music.album.AlbumModel
import net.seilent.funekit.screens.music.artist.ArtistModel
import net.seilent.funekit.screens.music.artist.RINGS
import net.seilent.funekit.screens.music.artist.RING_ADD
import net.seilent.funekit.screens.music.artist.RING_SHUFFLE
import net.seilent.funekit.screens.music.artist.artistPlay
import net.seilent.funekit.screens.music.hub.HUB_ARTISTS
import net.seilent.funekit.screens.music.hub.HUB_FOLDERS
import net.seilent.funekit.screens.music.hub.HUB_PLAYLISTS
import net.seilent.funekit.screens.music.hub.HubMap
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.hub.HubPane
import net.seilent.funekit.screens.music.hub.HubSet
import net.seilent.funekit.screens.music.hub.LibraryMark
import net.seilent.funekit.screens.music.hub.NOW_PLAYING
import net.seilent.funekit.screens.music.hub.SEARCH_ALBUMS
import net.seilent.funekit.screens.music.hub.hubPickAtDrop
import net.seilent.funekit.screens.music.hub.hubPicked
import net.seilent.funekit.screens.music.hub.statusWord
import net.seilent.funekit.screens.music.lists.HistoryModel
import net.seilent.funekit.screens.music.lists.ListPane
import net.seilent.funekit.screens.music.lists.ListViewModel
import net.seilent.funekit.screens.music.lists.PlaylistsModel
import net.seilent.funekit.screens.music.nowplaying.AdjustHit
import net.seilent.funekit.screens.music.nowplaying.AdjustHud
import net.seilent.funekit.screens.music.nowplaying.AdjustLayer
import net.seilent.funekit.screens.music.nowplaying.AdjustSource
import net.seilent.funekit.screens.music.nowplaying.NowPlayingLayer
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpAct
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.speedFace
import net.seilent.funekit.screens.music.nowplaying.LyricsForm
import net.seilent.funekit.screens.music.nowplaying.NOTHING_FOUND
import net.seilent.funekit.screens.music.nowplaying.NOT_CONNECTED
import net.seilent.funekit.screens.music.nowplaying.NO_NETWORK
import net.seilent.funekit.screens.music.nowplaying.PICK_ARTIST
import net.seilent.funekit.screens.music.nowplaying.PICK_RESULTS
import net.seilent.funekit.screens.music.nowplaying.PICK_TITLE
import net.seilent.funekit.screens.music.nowplaying.PickStage
import net.seilent.funekit.screens.music.nowplaying.PickStep
import net.seilent.funekit.screens.music.nowplaying.RESULTS_MAX
import net.seilent.funekit.screens.music.nowplaying.SEARCH_ITEMS
import net.seilent.funekit.screens.music.nowplaying.SEARCH_LYRICS
import net.seilent.funekit.screens.music.nowplaying.SEARCH_TYPED
import net.seilent.funekit.screens.music.nowplaying.hitLine
import net.seilent.funekit.screens.music.nowplaying.hitTime
import net.seilent.funekit.screens.music.nowplaying.LyricsStyle
import net.seilent.funekit.screens.music.nowplaying.NoSynced
import net.seilent.funekit.screens.music.nowplaying.NpDrawn
import net.seilent.funekit.screens.music.nowplaying.NpFeed
import net.seilent.funekit.screens.music.nowplaying.NpHalf
import net.seilent.funekit.screens.music.nowplaying.NpInks
import net.seilent.funekit.screens.music.nowplaying.NpMeasure
import net.seilent.funekit.screens.music.nowplaying.NpPaint
import net.seilent.funekit.screens.music.nowplaying.NpPart
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.NpShown
import net.seilent.funekit.screens.music.nowplaying.NpSplit
import net.seilent.funekit.screens.music.nowplaying.NpStill
import net.seilent.funekit.screens.music.nowplaying.OffsetSheet
import net.seilent.funekit.screens.music.nowplaying.Variant
import net.seilent.funekit.screens.music.nowplaying.holding
import net.seilent.funekit.screens.music.nowplaying.npHalf
import net.seilent.funekit.screens.music.nowplaying.npStatusAlpha
import net.seilent.funekit.screens.music.nowplaying.npFlat
import net.seilent.funekit.screens.music.nowplaying.npNanosAt
import net.seilent.funekit.screens.music.nowplaying.shifted
import net.seilent.funekit.screens.music.overlay.ADD
import net.seilent.funekit.screens.music.overlay.ADD_TO_PLAYLIST
import net.seilent.funekit.screens.music.overlay.CARD_GONE
import net.seilent.funekit.screens.music.overlay.DELETE
import net.seilent.funekit.screens.music.overlay.DELETE_ASK
import net.seilent.funekit.screens.music.overlay.DELETE_PLAYLIST
import net.seilent.funekit.screens.music.overlay.DeleteDone
import net.seilent.funekit.screens.music.overlay.GO_TO_ALBUM
import net.seilent.funekit.screens.music.overlay.GO_TO_ARTIST
import net.seilent.funekit.screens.music.overlay.INFO
import net.seilent.funekit.screens.music.overlay.MOVE_DOWN
import net.seilent.funekit.screens.music.overlay.MOVE_UP
import net.seilent.funekit.screens.music.overlay.NAME_NOT_ALLOWED
import net.seilent.funekit.screens.music.overlay.NAME_TAKEN
import net.seilent.funekit.screens.music.overlay.NO
import net.seilent.funekit.screens.music.overlay.NOT_RENAMED
import net.seilent.funekit.screens.music.overlay.OPEN_ALBUM
import net.seilent.funekit.screens.music.overlay.OPEN_BOOK
import net.seilent.funekit.screens.music.overlay.OPEN_PLAYLIST
import net.seilent.funekit.screens.music.overlay.PLAY
import net.seilent.funekit.screens.music.overlay.REMOVE
import net.seilent.funekit.screens.music.overlay.RENAME_PLAYLIST
import net.seilent.funekit.screens.music.overlay.SHUFFLE
import net.seilent.funekit.screens.music.overlay.START_OVER
import net.seilent.funekit.screens.music.overlay.SheetDelete
import net.seilent.funekit.screens.music.overlay.SheetDone
import net.seilent.funekit.screens.music.overlay.SheetExtra
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.overlay.YES
import net.seilent.funekit.screens.music.overlay.artistRows
import net.seilent.funekit.screens.music.overlay.confirmDelete
import net.seilent.funekit.screens.music.overlay.deleteAsk
import net.seilent.funekit.screens.music.overlay.deleteToast
import net.seilent.funekit.screens.music.overlay.infoLines
import net.seilent.funekit.screens.music.overlay.infoMax64
import net.seilent.funekit.screens.music.overlay.infoOf
import net.seilent.funekit.screens.music.overlay.listEdit
import net.seilent.funekit.screens.music.overlay.picker
import net.seilent.funekit.screens.music.overlay.runEntry
import net.seilent.funekit.screens.music.overlay.runPick
import net.seilent.funekit.screens.music.overlay.runSheet
import net.seilent.funekit.screens.music.overlay.sheetItems
import net.seilent.funekit.screens.music.overlay.sheetWords
import net.seilent.funekit.screens.music.overlay.word
import net.seilent.funekit.screens.music.pivotBy
import net.seilent.funekit.screens.music.pivotDrop
import net.seilent.funekit.screens.music.pivotLand
import net.seilent.funekit.screens.music.pivotSwitch
import net.seilent.funekit.screens.music.queue.QueueModel
import net.seilent.funekit.screens.music.search.ImeInsets
import net.seilent.funekit.screens.music.search.SearchQuery
import net.seilent.funekit.screens.music.search.rememberIme
import net.seilent.funekit.screens.music.search.searchBytes
import net.seilent.funekit.screens.saver.GROUND_LEAD_MS
import net.seilent.funekit.screens.saver.SaverFeeds
import net.seilent.funekit.screens.saver.SaverMvGroundFeed
import net.seilent.funekit.screens.saver.SaverParts
import net.seilent.funekit.screens.saver.SaverTrackFeeds
import net.seilent.funekit.screens.saver.SaverGate
import net.seilent.funekit.screens.saver.SAVER_HZ
import net.seilent.funekit.screens.saver.SaverRun
import net.seilent.funekit.screens.saver.frame
import net.seilent.funekit.screens.saver.gateArms
import net.seilent.funekit.screens.saver.iludeAt
import net.seilent.funekit.screens.saver.keeps
import net.seilent.funekit.screens.saver.npZoomOps
import net.seilent.funekit.screens.saver.offRefuses
import net.seilent.funekit.screens.saver.rememberSaverParts
import net.seilent.funekit.screens.saver.saverDue
import net.seilent.funekit.screens.saver.saverGround
import net.seilent.funekit.screens.saver.saverPositionAt
import net.seilent.funekit.screens.saver.saverScene
import net.seilent.funekit.screens.saver.saverStrip
import net.seilent.funekit.screens.saver.settle
import net.seilent.funekit.screens.saver.wakeOps
import net.seilent.funekit.screens.settings.AimKind
import net.seilent.funekit.screens.settings.ArtBrowseLayer
import net.seilent.funekit.screens.settings.ArtBrowseModel
import net.seilent.funekit.screens.settings.ArtPickId
import net.seilent.funekit.screens.settings.ArtPickLayer
import net.seilent.funekit.screens.settings.ArtPickModel
import net.seilent.funekit.screens.settings.FieldPress
import net.seilent.funekit.screens.settings.LOADING
import net.seilent.funekit.screens.settings.FieldSheet
import net.seilent.funekit.screens.settings.HeaderLook
import net.seilent.funekit.screens.settings.RESCAN_HEADER
import net.seilent.funekit.screens.settings.RangeAdjust
import net.seilent.funekit.screens.settings.RescanLayer
import net.seilent.funekit.screens.settings.RescanModel
import net.seilent.funekit.screens.settings.RowAdjust
import net.seilent.funekit.screens.settings.RowPivot
import net.seilent.funekit.screens.settings.RowsPage
import net.seilent.funekit.screens.settings.SettingKind
import net.seilent.funekit.screens.settings.SettingPivot
import net.seilent.funekit.screens.settings.SettingRow
import net.seilent.funekit.screens.settings.SettingSheet
import net.seilent.funekit.screens.settings.SettingsId
import net.seilent.funekit.screens.settings.SettingsLayer
import net.seilent.funekit.screens.settings.SettingsModel
import net.seilent.funekit.screens.settings.SettingsPage
import net.seilent.funekit.screens.settings.SettingsRows
import net.seilent.funekit.screens.settings.pivotNames
import net.seilent.funekit.screens.settings.settingsChrome
import net.seilent.funekit.screens.settings.valueSheet
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.reflect.KClass

private const val OVER = 1
private const val ENTRY = OVER + 1
private const val SAVER_OVER = 3
private const val DISCARD_ASK = "discard text?"
private const val LEAD_MS = 17L
private const val MS_PER_S = 1000f
private const val MODE_ON = "lyrics on"
private const val MODE_OFF = "lyrics off"

data class Shown(val visible: Boolean, val frozen: Boolean)

fun displayLead(hz: Float?): Long = if (hz == null || hz <= 0f) LEAD_MS else roundHalfUp(MS_PER_S / hz).toLong()

fun <S : Any> toastAtTurn(t: Turn<S>, toast: Toast) {
    if (t.kind != MoveKind.T8) toast.hide()
}

fun <S : Any> pageThumbsAtTurn(t: Turn<S>, thumb: (S) -> PageThumb?) {
    for (sc in listOfNotNull(t.from, t.to).distinct()) {
        thumb(sc)?.let { p ->
            p.fade.track(p.on, false, t.at)
            p.poke()
        }
    }
}

fun <S : Any> pageThumbAtSwap(top: S, at: Long, thumb: (S) -> PageThumb?) {
    thumb(top)?.let {
        it.fade.show(at)
        it.poke()
    }
}

private fun scaleKey(s: Scale): List<Any> = listOf(s.ppu, s.stdPpu, s.widthPx, s.heightPx, s.stdContentBottom, s.headerDrop)

internal data class PlayDone(val sent: Boolean, val refused: Boolean = false, val word: String? = null)

private data class LiftKey<T>(val o: Overlay?, val panel: Int, val drop: Int, val top: T?, val moving: Boolean)

internal suspend fun played(block: suspend () -> Boolean): PlayDone = try {
    PlayDone(block())
} catch (_: NoCard) {
    PlayDone(false, true, CARD_GONE)
} catch (_: Busy) {
    PlayDone(false, true, CARD_GONE)
} catch (e: Refused) {
    PlayDone(false, true, e.text.takeIf { it.isNotBlank() })
} catch (_: Disconnected) {
    PlayDone(false)
} catch (_: Stale) {
    PlayDone(false)
} catch (_: Expired) {
    PlayDone(false)
}

private suspend fun deleteDone(act: suspend () -> DeleteDone): DeleteDone = try {
    act()
} catch (_: NoCard) {
    DeleteDone.NoCard
} catch (_: Refused) {
    DeleteDone.Refused
} catch (_: Expired) {
    DeleteDone.Refused
} catch (_: Busy) {
    DeleteDone.Refused
}

internal suspend fun <T> acted(log: (String) -> Unit, what: String, met: Set<KClass<out Exception>>, block: suspend () -> T): T? = try {
    block()
} catch (e: Exception) {
    if (met.none { it.isInstance(e) }) throw e
    log("$what: ${e.message}")
    null
}

internal suspend fun <T> carded(log: (String) -> Unit, toast: Toast, now: () -> Long, what: String, block: suspend () -> T): T? = acted(log, what, PLAYING) {
    try {
        block()
    } catch (e: NoCard) {
        toast.show(now(), CARD_GONE, "")
        throw e
    }
}

internal val PLAYING: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Refused::class, NoCard::class)

internal val LEVEL: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Refused::class)

internal val READ: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class)

internal val READ_AT: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Expired::class)

internal val QUEUE: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Refused::class, NoCard::class, Stale::class)

internal val ENQUEUE: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Refused::class, NoCard::class, Stale::class, Expired::class)

internal val SHEET: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Refused::class, NoCard::class, NoSpace::class, Stale::class, Expired::class)

private const val SCAN_FAILED = "scan failed"

private const val SPEED = "speed"

private const val SPEED_NOT_CHANGED = "speed not changed"

internal val PICK: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Stale::class, Expired::class)

internal val DROP: Set<KClass<out Exception>> = setOf(Disconnected::class, Stale::class)

internal val HEART: Set<KClass<out Exception>> = setOf(Disconnected::class, Busy::class, Refused::class, NoCard::class, Stale::class)

private class OwedExit(val album: Long, val artist: Long?, val book: Boolean = false)

private suspend fun albumListed(v: LibraryView, s: MusicSource, album: Long, book: Boolean = false): Boolean {
    val l = if (book) Listing.Books else Listing.Albums
    return if (s.library.caps.indexOf(l)) v.indexOf(l, ApiKind.Album, album) != null else v.page(Listing.AlbumTracks(album), 0, 0).total > 0
}

private suspend fun exitRead(e: OwedExit, s: MusicSource): List<Long>? = s.viewed { v ->
    if (albumListed(v, s, e.album, e.book)) null else listOfNotNull(e.artist?.takeIf { v.page(Listing.ArtistAlbums(it), 0, 0).total == 0 })
}

private suspend fun pageListed(v: LibraryView, s: MusicSource, p: MusicPage): Boolean = when (p) {
    is MusicPage.Album -> albumListed(v, s, p.id, v.page(Listing.AlbumTracks(p.id), 0, 1).rows.firstOrNull()?.book ?: p.book)
    is MusicPage.Artist -> v.artist(p.id) != null
    else -> true
}

class MusicHost<S : Any> internal constructor(
    private val music: MusicModels,
    private val models: PageModels,
    internal val toast: Toast,
    private val jump: Overlay,
    private val menuHost: MenuHost,
    private val movePaint: MovePaint,
    internal val scope: CoroutineScope,
    app0: MusicApp<S>,
    env0: MusicEnv,
    src0: MusicSource?,
    volume0: VolumeLevel,
    types0: MusicTypes,
    npGeo0: NpLayout,
    npHalves0: List<NpHalf>,
    npHalfInks0: List<NpInks>,
    navGround0: NavGround,
    split0: NpSplit?,
    private var hz: () -> Float?,
    private val idle: IdleClock?,
) : MusicActs {
    lateinit var stack: PageStack<S>
    private var app: MusicApp<S> = app0
    private var lyricsStyle by mutableStateOf(app0.lyricsStyle)
    private var noSynced by mutableStateOf(app0.noSynced)
    private var mvOffered by mutableStateOf(app0.mvOffered)
    private var idleReturn by mutableStateOf(app0.idleReturn)
    private var env by mutableStateOf(env0)
    internal var src by mutableStateOf(src0)
        private set
    private var volume by mutableStateOf(volume0)
    internal var types by mutableStateOf(types0)
        private set
    private var npGeo by mutableStateOf(npGeo0)
    internal var npHalves by mutableStateOf(npHalves0)
        private set
    private var npHalfInks by mutableStateOf(npHalfInks0)
    private var npSongArt = false
    private var npCoverShown: Any? = null
    private var navGround by mutableStateOf(navGround0)
    private var split by mutableStateOf(split0)
    private var grow by mutableStateOf(Bleed())
    private var saverGrow by mutableStateOf(Bleed())
    private var sceneTail by mutableStateOf(false)
    private var groundSeen by mutableStateOf(false to false)
    private var hideReady by mutableStateOf(false)
    private var hideHeld = false
    private var coverAsked = false
    private val saverCover = SaverCover()
    private val sceneNow = derivedStateOf { saverShown || sceneTail }
    private var scaleAt: List<Any> = scaleKey(env.page)
    private var splitAt: NpSplit? = split
    private var phone: PhoneSession? = null
    private var appPop: (Turn<S>) -> MoveKind = { MoveKind.T4n }
    private var npHides = true
    private var npStatusShown: StatusInk? by mutableStateOf(null, referentialEqualityPolicy())
    private var npPrimed: Long? = null
    internal var jumpOwner: S? by mutableStateOf(null)
    internal var colFireAt: S? by mutableStateOf(null)
    private var speedOf: Pair<Overlay, Long>? by mutableStateOf(null)
    internal var searchAt: S? by mutableStateOf(null)
    private val fails = FailToast()
    private var scanSeen = -1L
    private var scanOwed by mutableStateOf(false)
    private var mounts = 0
    private var trackOwed = false
    private var wakeIds: List<Long> = emptyList()
    internal var volDue by mutableStateOf(false)
    var feed: NpFeed? = null
        private set
    var opened: PlayOpen? = null
        private set
    private var opens = 0
    private var resumeFrom: PlayerState? = null
    private var returnAsked = false
    private var returnStarts = false
    private var owed by mutableLongStateOf(0L)
    internal val saver = SaverRun { np.stepTo(now(), false) }
    val hud = VolumeHud(env.np.board, env.np.w, env.np.h, env.np.canvasW, env.np.landscape)
    var volDrawn: VolumeDrawn? by mutableStateOf(null)
    var npDrawn: NpDrawn? by mutableStateOf(null)
    var plateLog: ((PlateMove) -> Unit)? = null
    private val seekHold = SeekHold(scope, hud, { app.log(it) }, { now() }, np::seek) { d, t, u -> np.keySeek(d, t, u) }
    private var seekLoop: Job? = null
    private val volumeOverlay = Overlay(OverKind.Volume, hud) { if (hud.pendingSeek() != null) volSeek() }
    private val menuOvers = ArrayList<Overlay>()
    private val libraryOvers = ArrayList<Overlay>()
    private var libraryCloses = 0
    private val valueOvers = ArrayList<Overlay>()
    private val rowOvers = ArrayList<Overlay>()
    private val previews = ArrayList<Preview>()
    private val exits = ArrayList<OwedExit>()
    private var exitEpoch = 0
    private var lost = emptySet<MusicPage>()
    private var lostAt = -1L
    private var shownAlbum: Long? = null
    private var shownArtist: Long? = null
    private val backdrop = NpBackdrop()
    private var fieldRun by mutableStateOf<FieldRun?>(null)
    private var mvDropped by mutableStateOf(false)
    internal var entry by mutableStateOf<TypedRun?>(null)
        private set
    private var padRepeat: PadRepeat? = null
    private var keyKnob = false
    private var padSeekTrack: Long? = null
    private var padSeekPos = 0L
    private var padSeeking = false
    private var backPress: (() -> Unit)? = null
    private var jumpGrids: (S) -> JumpGrid? = { null }
    private var jumpPicks: (S, Int) -> Unit = { _, _ -> }
    private val volSets = mutableListOf<Int>()
    private var settingsRead: Map<SettingsId, List<SettingPivot>> = emptyMap()
    private var eqRead: Map<EqId, List<RowPivot<EqLine>>> = emptyMap()
    private val eqActs = HashMap<EqModel, PaneActs>()
    private val eqSheets = ArrayList<EqSheet>()
    private var menuOpens = 0
    private var edit: Pair<Overlay, RowsPage<*>>? = null
    private var editWords: Pair<Overlay, List<String>>? = null
    private var instantOver: Overlay? = null
    private var instantPick: Overlay? = null
    private var editGone: Overlay? = null
    private var liftOver: Overlay? = null
    private var liftDue: Overlay? = null
    private val rangeHud = AdjustHud()
    private var range by mutableStateOf<Pair<Overlay, RowAdjust>?>(null)
    private val rangeSource = object : AdjustSource {
        override val hud: AdjustHud get() = rangeHud

        override fun tap(h: AdjustHit) {
            range?.second?.tap(h)
        }

        override fun back() {
            range?.second?.back()
        }

        override fun number(side: Int): Boolean = range?.second?.number(side) == true
    }
    private var pickOver: Overlay? = null
    private var listsOff by mutableStateOf(false)
    private var historyOff by mutableStateOf(false)
    private var liftModel: RowsPage<*>? = null
    private val infoRole = Role(Roles.dialogItem.size, Roles.dialogItem.weight, Case.Mixed, Roles.dialogItem.alpha, Roles.dialogItem.tracking)
    val popKind: (Turn<S>) -> MoveKind = { t ->
        types.fit(modelOf(t.to))
        pop(t) ?: appPop(t)
    }
    val homeKind: (Turn<S>) -> MoveKind = { t -> if (t.from?.let(::isNp) == true) npClose(t) else MoveKind.T4n }

    val chromes: MusicChromes get() = types.chromes

    val settingsChromes: Map<SettingsId, Chrome> get() = types.settings.chromes

    val eqChromes: Map<EqId, Chrome> get() = types.eq.chromes

    internal val np: NowPlayingModel get() = music.np

    private val npArtHalf: NpHalf get() = npHalves.holding(NpPart.Art)

    private val npSeekHalf: NpHalf get() = npHalves.holding(NpPart.Times)
    internal val npX: Int get() = env.npX

    internal fun npPlaced(now: Long): List<NpHalf> {
        if (!stack.moving) npHalfInks.forEach { it.ink(now) }
        return npHalves.zip(npHalfInks) { h, k -> k.placed(h, now) }
    }

    internal fun update(
        app: MusicApp<S>,
        env: MusicEnv,
        src: MusicSource?,
        volume: VolumeLevel,
        types: MusicTypes,
        phone: PhoneSession?,
        feed: NpFeed?,
        npGeo: NpLayout,
        npHalves: List<NpHalf>,
        npHalfInks: List<NpInks>,
        navGround: NavGround,
        split: NpSplit?,
        hz: () -> Float?,
        settingsRead: Map<SettingsId, List<SettingPivot>>,
        eqRead: Map<EqId, List<RowPivot<EqLine>>>,
        grow: Bleed,
        saverGrow: Bleed,
    ) {
        this.grow = grow
        this.saverGrow = saverGrow
        this.app = app
        lyricsStyle = app.lyricsStyle
        noSynced = app.noSynced
        mvOffered = app.mvOffered
        idleReturn = app.idleReturn
        this.env = env
        if (src !== this.src) dropExits()
        this.src = src
        this.volume = volume
        this.types = types
        this.phone = phone
        np.phoneShuffle = phone?.shuffle != null
        np.phoneRepeat = phone?.repeat != null
        this.feed = feed
        saver.playing = playOf(feed) == Play.Playing
        val lead = leadOf(np)
        val title = np.shown.title
        Snapshot.withoutReadObservation { hud.setTrack(playOf(feed) == Play.Playing, lead, title, now()) }
        this.npGeo = npGeo
        this.npHalves = npHalves
        this.npHalfInks = npHalfInks
        this.navGround = navGround
        this.split = split
        this.hz = hz
        this.settingsRead = settingsRead
        this.eqRead = eqRead
        hud.board = env.np.board
        hud.w = env.np.w
        hud.h = env.np.h
        hud.canvasW = env.np.canvasW
        hud.landscape = env.np.landscape
        np.lyrics.phoneLyrics = app.phoneLyrics != null
    }

    fun applied() {
        types.retain(models)
        val at = now()
        for (e in models.entries) {
            val m = models[e] as? SettingsModel ?: continue
            m.pivots = settingsRead.listed(m.id)
            settingsChromes[m.id]?.let { if (it.active != m.pivot && !it.moving(at)) it.select(m.pivot) }
        }
        eqActs.keys.retainAll { models[it.entry] === it }
        for (e in models.entries) {
            val m = models[e] as? EqModel ?: continue
            val was = m.rows(m.pivot)
            m.pivots = eqRead.listed(m.id)
            eqChromes[m.id]?.let { if (it.active != m.pivot && !it.moving(at)) it.select(m.pivot) }
            wire(m)
            m.leave()
            val now = m.rows(m.pivot)
            if (m.move != null || (now != was && now.size == was.size)) m.poke()
        }
        editEnd()
        rangeLanded()
        val key = scaleKey(env.page)
        if (scaleAt != key) {
            scaleAt = key
            saver.land(now())
            stack.touch()
            env.a.cancel()
            np.seekCancel()
            stack.overlay?.takeIf { it.kind == OverKind.Sheet || it.kind == OverKind.Dlg }?.let { frameMenu(menuHost.menu, env.box) }
            entry?.takeIf { it.asking }?.let { frameMenu(it.menu, env.box) }
        }
        if (splitAt !== split) {
            splitAt = split
            stack.touch()
            env.a.cancel()
            np.seekCancel()
            np.slideLand(now(), npArtHalf.g.s.w)
        }
    }

    internal fun now(): Long = env.now()

    internal fun entryOf(s: S?): MusicEntry? = s?.let(app::music)

    private fun pageEntry(s: S?): Long? = s?.let { entryOf(it)?.entry ?: app.settings(it)?.entry ?: app.eq(it)?.entry ?: app.rescan(it)?.entry ?: app.artBrowse(it)?.entry ?: app.artPick(it)?.entry }

    internal fun modelOf(s: S?): PageModel? = pageEntry(s)?.let { models[it] }

    private fun pageArtist(): Long? = (modelOf(stack.top) as? ArtistModel)?.id

    private fun paused(): Boolean {
        val st = src?.player?.state?.value ?: return false
        return !st.playing && st !== resumeFrom
    }

    private fun settingsOf(s: S?): SettingsModel? = s?.let(app::settings)?.let { models[it.entry] as? SettingsModel }

    private fun eqOf(s: S?): EqModel? = s?.let(app::eq)?.let { models[it.entry] as? EqModel }

    private fun rescanOf(s: S?): RescanModel? = s?.let(app::rescan)?.let { models[it.entry] as? RescanModel }

    internal fun browseOf(s: S?): ArtBrowseModel? = s?.let(app::artBrowse)?.let { models[it.entry] as? ArtBrowseModel }

    private fun pickOf(s: S?): ArtPickModel? = s?.let(app::artPick)?.let { models[it.entry] as? ArtPickModel }

    private fun rowsOf(s: S?): RowsPage<*>? = settingsOf(s) ?: eqOf(s)

    private fun <T> Map<SettingsId, T>.listed(id: SettingsId): T = requireNotNull(this[id]) { "a settings model takes the rows of a listed page" }

    private fun <T> Map<EqId, T>.listed(id: EqId): T = requireNotNull(this[id]) { "an eq model takes the rows of a listed page" }

    private fun settingsPage(id: SettingsId): SettingsPage = requireNotNull(app.settingsPages.firstOrNull { it.id == id }) { "a settings screen names a listed page" }

    private fun eqPage(id: EqId): EqPage = requireNotNull(app.eqPages.firstOrNull { it.id == id }) { "an eq screen names a listed page" }

    internal fun hubOf(s: S?): HubModel? = modelOf(s) as? HubModel

    private fun queueOf(s: S?): QueueModel? = modelOf(s) as? QueueModel

    private fun colOf(s: S?): AlbumColModel? = modelOf(s) as? AlbumColModel

    private fun playlistsOf(s: S?): PlaylistsModel? = modelOf(s) as? PlaylistsModel

    internal var home: HomeState? = null

    private fun homeBusy(t: Long, key: Boolean = false): Boolean = stack.top == null && app.homeBusy(t) && !(key && home?.quickplay?.pan?.dragged == true)

    private fun at(page: MusicPage, kind: MoveKind, row: Int = -1, head: Row? = null): S = app.screen(musicEntry(stack.entry(), page, kind, entryOf(stack.top), models, row, head))

    fun isNp(s: S): Boolean = entryOf(s)?.page == MusicPage.NowPlaying

    private fun cardRun(s: S): Boolean = when (entryOf(s)?.page) {
        is MusicPage.Artist, is MusicPage.Album, is MusicPage.AlbumCol, is MusicPage.ListView, is MusicPage.Search -> true
        else -> false
    }

    private fun cardGone(s: MusicSource) {
        for (e in models.entries) (models[e] as? HubModel)?.colPick = -1
        colFireAt = null
        stack.leave({ p -> s.library.state.value.let { st -> statusWord(st.seenCard, st.down) }.isNotEmpty() && p in stack.pages.takeLastWhile(::cardRun) }, popKind)
    }

    private fun npReady(): Boolean {
        if (opened?.state != PlayOpen.State.Released) return true
        val cur = src?.player?.state?.value?.track ?: return false
        return np.shown.track == cur && npPrimed == cur
    }

    private fun thumbOf(s: S): PageThumb? = types.thumb(modelOf(s))

    private fun pop(t: Turn<S>): MoveKind? {
        t.from?.let { s -> app.settings(s)?.id?.header ?: app.eq(s)?.id?.header ?: app.rescan(s)?.id?.header ?: app.artBrowse(s)?.id?.header ?: app.artPick(s)?.let { "" } }?.let { h -> return if (t.to != null) MoveKind.T4 else if (app.homeHas(h)) MoveKind.T4h else MoveKind.T4n }
        return musicPopKind(t, app::music, models, app::homeHas)?.let { if (it == MoveKind.T8) npClose(t) else it }
    }

    private fun npClose(t: Turn<S>): MoveKind = MoveKind.T8.also { movePaint.npForm = npCloseForm(t.to == null, app.homeFront()) }

    fun ready(s: S): Boolean? {
        val e = entryOf(s) ?: return pageEntry(s)?.let { models[it]?.ready ?: true }
        return if (e.page == MusicPage.NowPlaying) npReady() else models[e.entry]?.ready ?: true
    }

    fun enter(s: S) {
        val e = entryOf(s)
        if (e != null) {
            if (e.page == MusicPage.NowPlaying) {
                np.lyrics.open(np.shown.track, np.variant, paused())
                resumeFrom = null
            }
            val m = models.enter(e.entry, e.page)
            albumSong?.takeIf { it.first == e.entry }?.let {
                albumSong = null
                (m as? AlbumModel)?.song = it.second
            }
            searchCarry?.takeIf { it.first == e.entry }?.let {
                searchCarry = null
                (m as? HubModel)?.openOn(it.second)
            }
            src?.library?.state?.value?.let {
                m.card = it.seenCard
                m.down = it.down
            }
            types.enter(m, e)
            shown(e, false)
            return
        }
        val sc = app.settings(s) ?: return enterEq(s)
        val page = settingsPage(sc.id)
        val was = models[sc.entry]
        val m = models.enter(sc.entry, sc.id)
        require(m is SettingsModel) { "a settings page takes a settings model, pageModels builds one" }
        m.pivots = page.rows.pivots.value
        if (m !== was) sc.pivot?.let { m.openAt(it) }
    }

    private fun enterEq(s: S) {
        val sc = app.eq(s) ?: return enterRescan(s)
        val page = eqPage(sc.id)
        val was = models[sc.entry]
        val m = models.enter(sc.entry, sc.id)
        require(m is EqModel) { "an eq page takes an eq model, pageModels builds one" }
        m.pivots = page.pane.pivots.value
        wire(m)
        if (m !== was) {
            sc.pivot?.let { m.openAt(it) }
            page.pane.opened()
        }
    }

    private fun enterRescan(s: S) {
        val sc = app.rescan(s) ?: return enterArt(s)
        val was = models[sc.entry]
        val m = models.enter(sc.entry, sc.id)
        require(m is RescanModel) { "a rescan page takes a rescan model, pageModels builds one" }
        if (m === was) return
        m.frame(now(), src?.library?.scan?.value?.found ?: 0)
        m.pause()
        owed = sc.ticket
    }

    private fun enterArt(s: S) {
        val b = app.artBrowse(s)
        if (b != null) {
            val m = models.enter(b.entry, b.id)
            require(m is ArtBrowseModel) { "a browse page takes a browse model, pageModels builds one" }
            m.view = b.view.value
            return
        }
        val p = app.artPick(s) ?: return
        val m = models.enter(p.entry, ArtPickId)
        require(m is ArtPickModel) { "a pick page takes a pick model, pageModels builds one" }
        m.views = p.views
    }

    private fun wire(m: EqModel) {
        val pane = eqPage(m.id).pane
        m.left = pane::left
        m.clock = ::now
        m.covered = ::eqCovered
        m.turns = { name, rows -> (pane as? EqRowsPane)?.turn(name, rows)?.takeIf { eqOf(stack.top) === m && stack.phase == Phase.Rest } }
    }

    private fun eqCovered(): Boolean = fieldRun != null || stack.overlay?.kind.let { it == OverKind.Sheet || it == OverKind.Dlg || it == OverKind.Keyboard }

    fun drop(s: S) {
        if (isNp(s) && stack.pages.none(::isNp)) np.lyrics.close()
        if (fieldRun?.owner == s) fieldEnd()
        pageEntry(s)?.let { models.drop(it) }
    }

    fun kind(s: S): PageKind? = pageEntry(s)?.let { models[it]?.kind ?: PageKind.Plain }

    fun pageBack(s: S): Boolean = entryOf(s) != null && ((isNp(s) && npBack()) || types.back(modelOf(s)))

    fun retargets(s: S): Boolean = !isNp(s)

    private fun keyRetargets(s: S): Boolean = retargets(s) && (modelOf(s) as? HubModel)?.let { it.role(it.pivot) == HUB_FOLDERS } != true

    fun albumOf(s: S): Long = (entryOf(s)?.page as? MusicPage.Album)?.id ?: NO_ALBUM

    fun found(s: S): Boolean {
        val e = entryOf(s) ?: return true
        val g = src?.library?.generation?.value
        val gone = when (val m = models[e.entry]) {
            is AlbumModel -> m.gone && m.gen == g
            is ArtistModel -> m.gone && m.gen == g
            else -> false
        }
        return !gone && (g != lostAt || e.page !in lost)
    }

    private fun shown(e: MusicEntry, reopen: Boolean) {
        when (e.page) {
            is MusicPage.Album -> {
                if (reopen && shownAlbum != null && shownAlbum != e.entry) (models[e.entry] as? AlbumModel)?.reopen()
                shownAlbum = e.entry
            }
            is MusicPage.Artist -> {
                if (reopen && shownArtist != null && shownArtist != e.entry) (models[e.entry] as? ArtistModel)?.reopen(now())
                shownArtist = e.entry
            }
            else -> Unit
        }
    }

    fun started(t: Turn<S>) {
        if (returnStarts) {
            returnStarts = false
            returnAsked = false
            idle?.returnedAt(now())
        }
        npHides = t.kind == MoveKind.T7 || t.kind == MoveKind.T8
        if (t.popping) entryOf(t.to)?.let { shown(it, true) }
        toastAtTurn(t, toast)
        npHalfInks.forEach { k -> npAtTurn(t, k, ::isNp) }
        if (listOfNotNull(t.from, t.to).any(::isNp)) npPrimed = np.shown.track
        if (t.to?.let(::isNp) == true) np.bare = if (np.shownArt == null) np.shown.track else null
        pageThumbsAtTurn(t, ::thumbOf)
        if (t.kind == MoveKind.T8) t.to?.let { swapped(it, t.at) }
    }

    fun starting(t: Turn<S>) {
        if (t.from?.let(::isNp) == true) {
            if (t.kind != MoveKind.T8) np.cancelTouch()
            np.lyrics.plainList?.cancel()
        }
        modelOf(t.to)?.lists?.forEach { it.land() }
        modelOf(t.from)?.lists?.forEach { it.park() }
        modelOf(t.from)?.aimsLeave()
        modelOf(t.to)?.aimsLand()
        if (edit?.second?.let { it === modelOf(t.from) } == true && rangeLeft()) rangeHud.dismiss()
        if (t.kind == MoveKind.T7 && t.to?.let(::isNp) == true) npPressCut(t)
    }

    private fun aimsRest() {
        for (s in stack.pages) {
            val m = modelOf(s) ?: continue
            val top = s == stack.top
            if (top) m.aimsBack() else m.aimsLand()
            m.lists.forEach { it.unpark(top) }
        }
    }

    private fun npPressCut(t: Turn<S>) {
        val from = t.from ?: return
        if (entryOf(from) == null || isNp(from)) return
        val artist = modelOf(from) as? ArtistModel
        val pin = artist?.let { if (it.onRings) it.rings else it.pane.press }?.takeIf { it.on.p.acted(t.at.toFloat()) }
        pin?.pin()
        for (s in stack.pages) {
            when (val m = modelOf(s)) {
                is HubModel -> m.resetPresses()
                is AlbumColModel -> m.resetPresses()
                is ArtistModel -> m.resetPresses(pin)
                is AlbumModel -> m.resetPresses()
                is QueueModel -> m.pane.resetPresses()
                is PlaylistsModel -> m.pane.resetPresses()
                is ListViewModel -> m.pane.resetPresses()
                is HistoryModel -> m.panes.forEach { it.resetPresses() }
                else -> Unit
            }
        }
        if (artist == null || pin == null) return
        scope.launch(FailFast) {
            do {
                withFrameMillis { }
            } while (stack.turn === t)
            artist.resetPresses()
        }
    }

    fun swapped(s: S, at: Long) = pageThumbAtSwap(s, at, ::thumbOf)

    fun dropped(s: S, at: Long) {
        if (hubOf(s)?.colPick?.let { it >= 0 } == true) colFireAt = s
        hubPickAtDrop(hubOf(s), at)
        swapped(s, at)
    }

    fun side(s: S): PagePaint? {
        if (entryOf(s)?.page == MusicPage.NowPlaying) return npPaint()
        return types.side(modelOf(s))
    }

    fun pivot(s: S?): Pair<PivotPage, Chrome>? = types.pivot(modelOf(s))

    fun heldTarget(from: S?, o: Offset): Boolean? {
        val e = entryOf(from)
        val m = modelOf(from) ?: return null
        if (e?.page == MusicPage.NowPlaying) return npHalves.holding(NpPart.Back).let { h ->
            val x = o.x - npX
            (h.holds(x, o.y) || h.ringHolds(x, o.y)) && h.g.backHit(h.ux(x), h.uy(o.y))
        }
        val c = types.chrome(m)
        val b: Edges? = c?.headerBox(if (m is AlbumColModel) null else c.headerRight)
        val d = c?.scale?.headerDrop ?: 0
        val y = o.y - d
        return b != null && o.x >= b.x0 && o.x < b.x1 && y >= b.y0 - d && y < b.y1
    }

    fun warm() {
        hubOf(stack.top)?.jumpPick = -1
        hubOf(stack.top)?.colPick = -1
    }

    fun home() {
        warm()
        if (stack.top != null) music.hub.home = true
    }

    fun down() {
        volDue = false
        np.bottomBand = app.bottomBand
        if (saver.hiding) saver.land(now())
        saver.wakeLand()
        if (stack.overlay == null) rowsLand()
    }

    private fun rowsLand() {
        val m = rowsOf(stack.top) ?: return
        m.downMove()
        if (m.aimKind != AimKind.Lift) m.landAim()
    }

    private fun npSeekLive(): Boolean = stack.phase == Phase.Rest && stack.top?.let(::isNp) == true

    private suspend fun <T> act(what: String, met: Set<KClass<out Exception>>, block: suspend () -> T): T? = acted(app::log, what, met, block)

    private fun seekTo(ms: Long, s: MusicSource?) {
        val p = s?.player ?: return
        scope.launch(FailFast, CoroutineStart.UNDISPATCHED) { act("seek", PLAYING) { np.seek(p, ms) } }
    }

    private fun skipBy(d: Int, s: MusicSource?) {
        scope.launch(FailFast) { carded(app::log, toast, ::now, "skip") { npSkip(d, np, s, phone) } }
    }

    fun up(t: Long, upX: Float?) {
        if (np.seeking) np.seekUp(npSeekHalf.g, upX?.let { npSeekHalf.ux(it - npX) } ?: np.seekX)?.let { ms -> if (npSeekLive()) seekTo(ms, src) }
        np.gestureUp()
        hubOf(stack.top)?.let {
            it.fade.release(t)
            it.jump.fade.release(t)
        }
        queueOf(stack.top)?.fade?.release(t)
        rowsOf(stack.top)?.fade?.release(t)
        menuHost.menu.lift(t)
        for (e in models.entries) (models[e] as? PivotPage)?.dropUnpress()
    }

    fun skip(s: Swipe) {
        if (s == Swipe.Up) {
            if (!np.lyricsShown()) openQueue()
            return
        }
        if (!np.slide.touch && (s == Swipe.Left || s == Swipe.Right)) skipBy(pivotBy(s), src)
    }

    val npLyricsShown: Boolean get() = np.lyricsShown()

    val npPan = object : Pan {
        override fun begin(x: Float, origin: Float, down: Offset): Boolean {
            if (stack.phase != Phase.Rest || env.a.gesture.edge != Gesture.Edge.None) return false
            if (np.seeking) return true
            val ok = np.slideLock(npArtHalf.ux(x - npX), npNanosAt(now()))
            if (ok) {
                env.poke()
                src?.let { s -> for (n in np.slide.sides) if (n.art == null) scope.launch(FailFast) { npSideRead(np, s, n, app::log) } }
            }
            return ok
        }

        override fun drag(x: Float) {
            if (np.seeking) np.seekMove(npSeekHalf.g, npSeekHalf.ux(x - npX)) else np.slideDrag(npArtHalf.ux(x - npX), npArtHalf.g.s.w)
        }

        override fun end(s: Swipe) {
            if (np.seeking) {
                np.seekUp(npSeekHalf.g, np.seekX)?.let { ms -> if (npSeekLive()) seekTo(ms, src) }
                return
            }
            val d = when (s) {
                Swipe.Left -> 1
                Swipe.Right -> -1
                else -> 0
            }
            val t = now()
            val queued = src?.library?.state?.value?.queueOk() == true
            if (np.slideUp(t, if (queued) d else 0, npArtHalf.g.s.w, npNanosAt(t))) scope.launch(FailFast) { act("slide", PLAYING) { if (d > 0) src?.player?.next() else src?.player?.prev() } }
        }

        override fun cancel() = np.cancelTouch()
    }

    fun openMenu(
        form: MenuForm,
        title: String,
        items: List<String>,
        readOnly: Boolean,
        mixedRow: Int,
        lead: Int,
        confirm: Boolean,
        act: (Int) -> Boolean,
        hold: ((Int) -> Boolean)? = null,
        scrim: () -> Boolean = { false },
        mixedTitle: Boolean = false,
        kind: String = "",
        keys: List<String> = emptyList(),
        unprompted: Boolean = false,
        setup: (Menu) -> Unit = {},
    ): Overlay? {
        if (holding()) return null
        val menu = menuHost.menu
        stack.overlay?.let { if (it === volumeOverlay) stack.cutOverlay(it) else stack.accept() }
        menu.open(form, title, items, now(), readOnly, mixedRow, mixedTitle, lead = lead, confirm = confirm, kind = kind, keys = keys)
        setup(menu)
        frameMenu(menu, env.box)
        menuHost.act = act
        menuHost.hold = hold
        menuHost.scrim = scrim
        menuHost.status = null
        val o = Overlay(if (form == MenuForm.Sheet) OverKind.Sheet else OverKind.Dlg)
        menuOvers.retainAll { it === stack.overlay }
        menuOvers += o
        menuOpens++
        stack.open(o, unprompted = unprompted && app.padFocus, onOpen = {
            liftDue = o.takeIf { form == MenuForm.Sheet }
            opened(true)
        })
        return o
    }

    internal val stackSet: Boolean get() = ::stack.isInitialized

    val menuOpen: MenuForm?
        get() = if (!stackSet) null else stack.overlay?.takeIf { o -> !o.closing && menuOvers.any { it === o } }?.let { menuHost.menu.form }

    val pivotMoving: Boolean
        get() = stackSet && ((modelOf(stack.top) as? PivotPage)?.motionActive(now()) == true || rowsOf(stack.top)?.moving == true)

    fun openSheet(sheet: SettingSheet, pick: (Int) -> Boolean): Overlay? = openSheet(sheet, false, pick)

    fun openSheet(sheet: SettingSheet, unprompted: Boolean, pick: (Int) -> Boolean): Overlay? {
        val o = openMenu(sheet.form, sheet.title, sheet.items, sheet.readOnly, sheet.mixedRow, sheet.lead, sheet.confirm, pick, mixedTitle = sheet.mixedTitle, kind = sheet.kind, keys = sheet.keys, unprompted = unprompted) { menu ->
            if (sheet.splits.isNotEmpty()) menu.splitRows(sheet.splits)
            if (sheet.focus >= 0 && !menu.splitSheet) menu.value(sheet.focus, sheet.mark, sheet.wrap, now())
            if (sheet.focus >= 0 && menu.splitSheet) {
                menu.focus.set(sheet.focus.coerceIn(menu.lead, maxOf(menu.lead, sheet.items.lastIndex)), sheet.items.size, now(), false)
                if (sheet.mark in sheet.items.indices) menu.mark(sheet.mark)
            }
            if (sheet.values.isNotEmpty() || sheet.mixed.isNotEmpty()) menu.cells(sheet.values, sheet.mixed, -1)
            if (sheet.swatches.isNotEmpty()) menu.swatches(sheet.swatches)
            if (sheet.wrapLead) menu.wrapLead()
            if (sheet.readLead) menu.readLead()
        } ?: return null
        rowOvers.retainAll { v -> menuOvers.any { it === v } }
        if (sheet.rows) rowOvers += o
        val m = rowsOf(stack.top)
        m?.edit(sheet.edit?.takeIf { sheet.focus >= 0 }, sheet.lift)
        edit = m?.let { o to it }
        return o
    }

    fun reopenSheet(o: Overlay, sheet: SettingSheet, pick: (Int) -> Boolean): Boolean {
        if (stack.overlay !== o || o.closing || menuOvers.none { it === o }) return false
        val menu = menuHost.menu
        val lead = menu.lead
        val focus = menu.focus.row
        val mark = menu.mark
        val value = menu.valueSheet
        val first = menu.first
        val free = menu.freeView
        val t = now()
        env.a.cancel()
        menu.open(sheet.form, sheet.title, sheet.items, t, sheet.readOnly, sheet.mixedRow, sheet.mixedTitle, lead = sheet.lead, confirm = sheet.confirm, kind = sheet.kind, keys = sheet.keys)
        val f = if (sheet.focus >= 0) sheet.focus else menu.lead + focus - lead
        val k = if (sheet.mark >= 0) sheet.mark else if (mark >= 0) menu.lead + mark - lead else -1
        if (sheet.splits.isNotEmpty()) menu.splitRows(sheet.splits)
        if ((value || sheet.focus >= 0) && !menu.splitSheet) {
            menu.value(f, k, sheet.wrap, t)
        } else {
            menu.focus.set(f.coerceIn(menu.lead, maxOf(menu.lead, sheet.items.lastIndex)), sheet.items.size, t, false)
            if (k in sheet.items.indices) menu.mark(k)
        }
        if (sheet.values.isNotEmpty() || sheet.mixed.isNotEmpty()) menu.cells(sheet.values, sheet.mixed, -1)
        if (sheet.swatches.isNotEmpty()) menu.swatches(sheet.swatches)
        if (sheet.wrapLead) menu.wrapLead()
        if (sheet.readLead) menu.readLead()
        frameMenu(menu, env.box)
        if (free) menu.viewAt(first, true)
        menuHost.act = pick
        return true
    }

    private fun holding(): Boolean = stack.overlay == null && stack.taken

    fun typed(ask: TypedAsk, unprompted: Boolean = false): Overlay? {
        stack.overlay?.let { if (it === volumeOverlay) stack.cutOverlay(it) else stack.accept() }
        val o = Overlay(OverKind.Keyboard)
        val r = TypedRun(ask, o)
        o.back = {
            entryBack(r)
            true
        }
        val opens = stack.open(o, unprompted = unprompted && app.padFocus) {
            opened(true)
            r.up = true
        }
        if (!opens) return null
        entry?.let(::entryGone)
        entry = r
        return o
    }

    fun endTyped(o: Overlay) {
        entry?.takeIf { it.over === o }?.let(::entryBack)
    }

    fun leaveEntry(then: () -> Unit, kept: () -> Unit = {}) {
        val r = entry?.takeIf { !it.ended && (!it.up || stack.overlay === it.over) }
        when {
            r == null -> then()
            r.asking -> {
                val was = r.kept
                r.leave = then
                r.kept = kept
                was?.invoke()
            }
            r.up && r.edited -> {
                r.leave = then
                r.kept = kept
                entryAsk(r)
            }
            else -> {
                entryCut(r)
                then()
            }
        }
    }

    private fun entryStamp() {
        idle?.stamp(now())
    }

    private fun entryDone(r: TypedRun) {
        if (!r.live || stack.overlay !== r.over) return
        entryStamp()
        val t = r.text
        if (searchBytes(t) < r.ask.min) return
        val no = r.ask.refusal(t)
        if (no != null) {
            toast.show(now(), r.ask.title, no)
            return
        }
        val edited = r.ask.edited(t)
        entryClose(r)
        if (r.ask.text || edited) r.ask.done(t)
    }

    private fun entryBack(r: TypedRun) {
        if (r.ended || stack.overlay !== r.over) return
        entryStamp()
        when {
            r.asking -> entryDismiss(r)
            r.edited -> entryAsk(r)
            else -> entryClose(r)
        }
    }

    private fun entryAsk(r: TypedRun) {
        val t = now()
        r.asking = true
        r.hides++
        r.menu.open(MenuForm.Dlg, DISCARD_ASK, listOf(YES, NO), t, confirm = true)
        r.menu.value(1, -1, false, t)
        frameMenu(r.menu, env.box)
        r.dlg.open(t)
    }

    private fun entryKeep(r: TypedRun) {
        if (!r.asking || r.ended) return
        entryStamp()
        val k = r.kept
        r.asking = false
        r.leave = null
        r.kept = null
        r.shows++
        k?.invoke()
    }

    private fun entryDismiss(r: TypedRun) {
        if (!r.asking || r.ended || r.dlg.closing) return
        entryStamp()
        r.dlg.close(now())
    }

    private fun entryGone(r: TypedRun) {
        r.ended = true
        if (entry === r) entry = null
        val k = r.kept ?: return
        r.leave = null
        r.kept = null
        k()
    }

    internal fun entryPick(i: Int) {
        val r = entry?.takeIf { stack.overlay === it.over } ?: return
        if (i == 0) entryDiscard(r) else entryKeep(r)
    }

    private fun entryDiscard(r: TypedRun) {
        if (!r.asking || r.ended) return
        val then = r.leave
        r.asking = false
        entryCut(r)
        then?.invoke()
    }

    private fun entryCut(r: TypedRun) {
        entryStamp()
        r.ended = true
        r.leave = null
        r.kept = null
        r.hides++
        stack.cutOverlay(r.over)
        if (r.ask.reopen) fieldReturn(r.ask.adjust)
    }

    private fun entryClose(r: TypedRun) {
        r.ended = true
        r.hides++
        stack.close()
        if (r.ask.reopen) fieldReturn(r.ask.adjust)
    }

    fun closing(o: Overlay) {
        gone(o)
        val picked = o === instantPick
        if (picked) instantPick = null
        if (o === range?.first) rangeLeft()
        if (o !== liftOver) return
        liftModel?.drop(if (picked) 0f else minOf(o.dur().toFloat(), Tok.motion_scroll))
        liftModel?.poke()
    }

    private fun liftAbove(sm: RowsPage<*>, panel: Int): Boolean {
        val pg = env.page
        return sm.lift(px(pg.board.page_contentTop, pg.ppu), panel - pg.headerDrop - px(Tok.gutter, pg.ppu))
    }

    private fun liftLanded(o: Overlay) {
        val m = liftModel ?: return
        if (o !== liftOver) return
        if (o.closing) m.drop(0f) else if (m.aimKind == AimKind.Lift) m.snapAim()
        m.poke()
    }

    internal fun settingsHold(m: SettingsModel, row: SettingRow): Boolean = settingsLive(m) && settingsPage(m.id).rows.hold(row)

    private fun settingsLive(m: SettingsModel): Boolean = settingsOf(stack.top) === m && stack.phase == Phase.Rest && stack.overlay == null && !stack.moving && fieldRun?.entry != true

    internal fun settingsTap(m: SettingsModel, row: SettingRow): Boolean {
        val rows = settingsPage(m.id).rows
        val i = m.rows(m.pivot).indexOf(row)
        if (stack.fromRow(if (types.settings.sideOf(m)?.rowSide(i) != null) i else -1) { rows.open(row) }) return true
        if (row.kind == SettingKind.Action) {
            rows.action(row.key)
            return true
        }
        if (!row.editable) return false
        if (row.kind == SettingKind.Range && row.swatches.isEmpty()) return openAdjust(m, RangeAdjust(row, rows, m, rangeHud, row.level, ::rangeEnd, scope))
        if (row.words.isEmpty()) return false
        val o = openSheet(valueSheet(row)) { i ->
            val v = rowValue(row, i) ?: return@openSheet true
            if (!m.holds(row.key)) return@openSheet true
            val opens = menuOpens
            previews.firstOrNull { it.row === row }?.kept = true
            if (row.kind == SettingKind.Draft) rows.draft(row.key, v) else scope.launch(FailFast, CoroutineStart.UNDISPATCHED) { rows.set(row.key, v) }
            menuOpens == opens
        } ?: return false
        editWords = o to row.words
        instantOver = o.takeIf { row.instant }
        valueOvers.retainAll { v -> menuOvers.any { it === v } }
        valueOvers += o
        if (row.preview && row.kind != SettingKind.Draft) row.values.getOrNull(row.at)?.let { previews += Preview(o, m, rows, row, it) }
        return true
    }

    private fun rowValue(row: SettingRow, i: Int): String? = row.values.getOrNull(if (row.kind == SettingKind.Steps) row.values.size - 1 - i else i)

    fun gone(o: Overlay) {
        val p = previews.firstOrNull { it.over === o } ?: return
        previews.remove(p)
        if (!p.kept && p.moved) previewSet(p, p.found)
    }

    private fun previewSet(p: Preview, v: String, context: CoroutineContext = FailFast) {
        val was = p.job
        p.job = scope.launch(context, CoroutineStart.UNDISPATCHED) {
            was?.join()
            p.rows.set(p.row.key, v)
        }
    }

    fun screenOff() {
        rowsOf(stack.top)?.endMove()
        volDue = false
        tabUp = false
        tabDown = false
        padRepeat?.stop()
        padSeekEnd()
        offRange()
        val shown = stack.overlay?.takeIf(::offCloses)
        val queued = menuOvers.firstOrNull { stack.holds(it) && offCloses(it) }
        if (shown != null) offShown(shown)
        if (queued != null) offQueued(queued)
        fieldRun?.takeIf { it.entry }?.dropped = true
        if (stack.overlay === volumeOverlay) stack.dropNow(volumeOverlay) else if (stack.holds(volumeOverlay)) stack.cutOverlay(volumeOverlay)
        stack.landAll(stack.clock)
        toast.hide()
        fails.tick(toast, true, false, mounts, now(), failFits())
    }

    private fun offRange() {
        val (o, src) = range ?: return
        val shown = stack.overlay === o
        if (!shown && !stack.holds(o)) return
        rangeKeep(o, src)
        range = null
        if (shown) stack.dropNow(o) else stack.cutOverlay(o)
    }

    private fun offCloses(o: Overlay): Boolean =
        valueOvers.any { it === o } || rowOvers.any { it === o } || eqSheets.any { it.over === o && it.card } || fieldRun?.over === o

    private fun offOwner(o: Overlay) {
        previews.firstOrNull { it.over === o }?.kept = true
        if (menuOvers.lastOrNull() !== o) return
        menuHost.act = { false }
        menuHost.hold = null
        menuHost.scrim = { false }
    }

    private fun offShown(o: Overlay) {
        offOwner(o)
        if (liftOver === o) liftModel?.drop(0f)
        eqSheets.firstOrNull { it.over === o }?.let { e ->
            eqSheets -= e
            if (!e.picked) e.closed()
        }
        val r = fieldRun
        if (r != null && r.over === o) {
            if (r.sheet.hud.shown) r.sheet.tap(AdjustHit.Exit)
            fieldRun = null
            runEnd(r)
        }
        edit?.takeIf { it.first === o }?.let { (_, m) ->
            m.endEdit()
            edit = null
        }
        stack.dropNow(o)
    }

    private fun offQueued(o: Overlay) {
        offOwner(o)
        cardEnd(o)
        stack.cutOverlay(o)
    }

    private fun editEnd() {
        val (o, m) = edit ?: return
        val k = m.editing ?: return
        val words = editWords?.takeIf { it.first === o }?.second
        if (m.holds(k) && (words == null || (m as? SettingsModel)?.rows(m.pivot)?.firstOrNull { it.key == k }?.words == words)) return
        edit = null
        editWords = null
        if (o.kind == OverKind.Adjust) {
            m.endEdit()
            range?.second?.finish()
            range = null
            stack.cut()
        } else if (stack.overlay === o) {
            stack.close()
        } else if (menuOvers.any { it === o }) {
            editGone = o
        }
    }

    private fun openAdjust(m: RowsPage<*>, src: RowAdjust): Boolean {
        require(src.hud === rangeHud) { "a row adjust shows on the host's hud" }
        if (stack.taken) return false
        if (!src.open(now())) return false
        val o = Overlay(OverKind.Adjust, src.hud)
        stack.open(o, onOpen = { opened(true) })
        m.edit(src.key, false)
        edit = o to m
        range = o to src
        return true
    }

    private fun rangeEnd(typed: Boolean) {
        val (o, src) = range ?: return
        rangeKeep(o, src)
        if (typed) {
            range = null
            stack.cut()
        } else {
            stack.close()
        }
    }

    private fun rangeKeep(o: Overlay, src: RowAdjust) {
        src.finish()
        edit?.takeIf { it.first === o }?.let { (_, m) ->
            m.endEdit()
            edit = null
        }
    }

    private fun rangeLeft(): Boolean {
        val (o, src) = range ?: return false
        val (eo, m) = edit ?: return false
        if (eo !== o) return false
        src.revert()
        src.finish()
        m.endEdit()
        edit = null
        return true
    }

    private fun rangeLanded() {
        val (o, src) = range ?: return
        val (eo, _) = edit ?: return
        if (eo !== o) return
        src.landed()
    }

    fun openJump(owner: S) {
        jumpOwner = owner
        jump.lead = displayLead(hz())
        stack.open(jump, onOpen = { opened(true) })
    }

    fun openPage(page: MusicPage) {
        if (src == null) return
        app.homeLand()
        env.poke()
        stack.push(at(page, MoveKind.T2), MoveKind.T2)
    }

    fun openNp(form: NpForm, knob: Boolean = false) {
        val key = knob || keyKnob
        if (!npPushes(key)) return
        npPushed(form, now(), key)
        stack.push(at(MusicPage.NowPlaying, MoveKind.T7), MoveKind.T7)
    }

    private fun npPushes(key: Boolean = false): Boolean {
        if (!npHasTrack(np) || stack.phase != Phase.Rest || stack.overlay != null) return false
        if (stack.pages.any(::isNp)) return false
        return !homeBusy(now(), key)
    }

    private fun npPushed(form: NpForm, t: Long, knob: Boolean = false) {
        opens++
        movePaint.npForm = form
        np.sync(np.shown, t)
        np.resetFocus(t)
        if (knob) np.knobOn(t)
        env.poke()
    }

    internal fun openNp(form: NpForm, resume: suspend () -> Unit) {
        val from = src?.player?.state?.value
        resumeFrom = from
        scope.launch(FailFast) {
            if (carded(app::log, toast, ::now, "resume") { resume() } == null && resumeFrom === from) resumeFrom = null
        }
        val asked = opens
        openNp(form)
        if (opens == asked) resumeFrom = null
    }

    fun resetNp(under: List<S>) {
        require(under.none(::isNp)) { "a reset under now playing takes no now playing page" }
        val t = now()
        np.sync(np.shown, t)
        np.resetFocus(t)
        env.poke()
        stack.reset(under + app.screen(musicEntry(stack.entry(), MusicPage.NowPlaying, MoveKind.T7, entryOf(under.lastOrNull()), models)))
    }

    private fun npFading(t: Long): Boolean = stack.overlay == null && stack.top?.let(::isNp) == true && (np.lyrics.fading(t) || np.variantFading(t))

    private fun npVariantDue(t: Long, held: Boolean): Boolean {
        if (stack.turn?.let { listOfNotNull(it.from, it.to).any(::isNp) } == true) return false
        if (npFading(t)) return false
        if (opened?.state == PlayOpen.State.Pending || stack.armed) return false
        return !held || !homeBusy(t)
    }

    init {
        np.variantDue = ::npVariantDue
    }

    fun openVolume(t: Long) {
        val k = stack.turn?.kind
        if ((stack.phase != Phase.Rest && (k == MoveKind.T7 || k == MoveKind.T8)) || homeBusy(t) || npFading(t)) {
            volDue = true
            return
        }
        if (stack.held != null) return
        val o = stack.overlay
        if (o === volumeOverlay) {
            if (stack.phase != Phase.Rest) stack.touch()
            volShow(t)
            return
        }
        val rest = stack.phase == Phase.Rest
        if (rest && o != null && !(o.hud == null && o.closing)) {
            if (o.hud == null && o.moving(t)) stack.touch()
            return
        }
        if (!rest || o != null) stack.touch()
        stack.open(volumeOverlay, hides = false, covers = false) { at ->
            opened(false)
            volShow(at)
        }
    }

    private fun volShow(at: Long) {
        val artist = leadOf(np)
        hud.show(at, volume.percent(), playOf(feed) == Play.Playing, artist, np.shown.title)
    }

    private fun opened(presses: Boolean) {
        volDue = false
        val top = stack.top
        if (top?.let(::isNp) == true) np.cancelTouch()
        env.a.take()
        if (pageEntry(top) == null) app.cancel(top)
        if (!presses) return
        hubOf(top)?.resetPresses()
        colOf(top)?.resetPresses()
    }

    fun volPress(d: Int) {
        if (returning() != null) return
        val o = stack.overlay
        if (o != null && o !== volumeOverlay && (o.hud != null || !o.closing)) {
            openVolume(now())
            return
        }
        if (holding() && !stack.holds(volumeOverlay)) return
        val t = now()
        if (stack.phase == Phase.Rest && stack.top?.let(::isNp) == true) np.keyed(t)
        volStep(d, true)
    }

    private fun volStep(d: Int, key: Boolean = false) {
        if (key) plateKey(PlateKind.Key, d)
        openVolume(now())
        scope.launch(FailFast) {
            val stepped = act("volume step", LEVEL) { volume.step(d) } != null
            if (stepped && key) hud.anchor(volume.percent())
            if (stepped && stack.overlay === volumeOverlay) volShow(now())
            if (key) plateKey(PlateKind.Step, d, stepped)
        }
    }

    private var tabUp = false
    private var tabDown = false

    fun volumeDown(d: Int, repeat: Boolean, nav: Boolean) {
        val o = stack.overlay
        val f = fieldRun?.takeIf { o != null && it.over === o && it.sheet.hud.shown }
        val adjust = o != null && (range?.first === o || f != null)
        if (repeat) {
            if (!(if (d > 0) tabUp else tabDown) && !adjust) volPress(d)
            return
        }
        val tab = nav && o != null && adjust && !o.closing && !(f?.sheet?.hud ?: rangeHud).hiding
        if (d > 0) tabUp = tab else tabDown = tab
        if (!adjust) volPress(d)
    }

    fun volumeUp(d: Int, heldMs: Long, canceled: Boolean) {
        val tab = if (d > 0) tabUp else tabDown
        if (d > 0) tabUp = false else tabDown = false
        if (tab && !canceled && heldMs < Tok.input_volumeHoldMs.toLong()) fieldKey(d)
    }

    private fun plateTouched() {
        if (stack.phase == Phase.Rest && stack.top?.let(::isNp) == true) np.touched(now())
    }

    private fun plateKey(kind: PlateKind, d: Int, stepped: Boolean? = null) {
        plateLog?.invoke(PlateMove(kind, now(), volume.percent(), hud.number, hud.percent, hud.keep(), plateDrag(), volSets.size, d = d, stepped = stepped))
    }

    private fun plateDrag(): String = when {
        hud.holding -> DRAG_HOLD
        hud.keep() >= 0 -> DRAG_VOLUME
        hud.pendingSeek() != null -> DRAG_SEEK
        else -> DRAG_NONE
    }

    internal fun volSeekDue(): Boolean {
        val s = src ?: return false
        return hud.seekMoved() && s.player.state.value.track == hud.seekTrack()
    }

    private fun volSeek() {
        val s = src ?: return
        if (!volSeekDue()) return
        val ms = hud.seekTo
        seekTo(ms, s)
    }

    private fun posOf(st: PlayerState): Long = np.askedMs(st.track) ?: st.anchor.ms(Kit.host.elapsedNs())

    private fun seekTick(t: Long) {
        val st = src?.player?.state?.value
        if (st == null) {
            seekHold.end(false, t)
            return
        }
        if (stack.top?.let(::isNp) == true) np.touched(t)
        seekHold.tick(t, st, posOf(st), np.variant, stack.overlay === volumeOverlay && hud.visible(t))
    }

    private fun seekStart(dir: Int, h: Hold, t: Long, held: () -> Boolean, open: () -> Boolean) {
        val s = src ?: return
        val st = s.player.state.value
        if (!seekHold.start(dir, h, t, s.player, st, posOf(st), Refuse(np.variant, s.library.state.value.queueOk()), held, open)) return
        if (seekLoop?.isActive != true) {
            seekLoop = scope.launch(FailFast) {
                while (seekHold.on) {
                    val f = withFrameMillis { it }
                    seekTick(f)
                    if (seekHold.on) seekHold.idle(f)
                }
            }
        }
        seekTick(t)
    }

    private fun glyphHold(d: Int, t: Long): Boolean {
        seekStart(d, Hold.Glyph, t, { false }) { false }
        return seekHold.holds(Hold.Glyph) || np.variant
    }

    fun seekKey(dir: Int, held: () -> Boolean) {
        val t = now()
        seekStart(dir, Hold.Key, t, held) {
            val o = stack.overlay
            val open = stack.phase == Phase.Rest && stack.top?.let(::isNp) == true && (o == null || o === volumeOverlay) && !holding() && !saver.up
            if (open) openVolume(t)
            open && o == null
        }
    }

    internal fun seekStop() = seekHold.end(false, now())

    internal val npStatus: StatusInk? get() = npStatusShown

    internal val seekOn: Boolean get() = seekHold.on

    private fun volAct(a: VolumeHud.Act) {
        val s = src
        when (a) {
            VolumeHud.Act.Plus -> volStep(1)
            VolumeHud.Act.Minus -> volStep(-1)
            VolumeHud.Act.Prev, VolumeHud.Act.Next -> skipBy(if (a == VolumeHud.Act.Next) 1 else -1, s)
            VolumeHud.Act.Ring -> npToggle("ring")
            VolumeHud.Act.Volume -> {
                val n = volume.maxPct()?.let { minOf(hud.number, it) } ?: hud.number
                volSets += n
                scope.launch(FailFast) {
                    val done = try {
                        act("volume set", LEVEL) { volume.set(n) }
                    } finally {
                        volSets.remove(n)
                    }
                    done ?: return@launch
                    val p = volume.percent()
                    hud.took(p)
                    if (p != hud.percent && stack.overlay === volumeOverlay) volShow(now())
                }
            }
            VolumeHud.Act.Seek -> volSeek()
            VolumeHud.Act.SeekEnd -> seekHold.endHold(Hold.Glyph, now())
            else -> Unit
        }
    }

    private fun npToggle(label: String) {
        val s = src
        scope.launch(FailFast) {
            carded(app::log, toast, ::now, label) {
                val p = phone
                if (np.variant && p != null) p.toggle() else s?.player?.toggle()
            }
        }
    }

    private fun volPos(): VolumeHud.Pos {
        val st = src?.player?.state?.value ?: return VolumeHud.Pos()
        val track = st.track ?: return VolumeHud.Pos()
        val dur = st.anchor.durationMs
        return VolumeHud.Pos(!np.variant && dur > 0, posOf(st), dur, track)
    }

    fun goNp(knob: Boolean = false) {
        val form = npGoes() ?: return
        val kept = stack.pages.lastOrNull(::isNp)
        if (kept == null) {
            openNp(form, knob)
            return
        }
        val t = now()
        npKept(form, t, knob)
        val h = stack.popToNp(kept, t, NowPlayingModel.HOLD_CAP)
        opened = h
        h.done()
    }

    private fun npGoes(): NpForm? {
        val top = stack.top
        if (!npHasTrack(np) || stack.phase != Phase.Rest || stack.overlay != null || (top != null && isNp(top))) return null
        return npOpenForm(top == null, app.homeFront())
    }

    private fun npKept(form: NpForm, t: Long, knob: Boolean = false) {
        opens++
        movePaint.npForm = form
        np.resetFocus(t)
        if (knob) np.knobOn(t)
        np.lyrics.open(np.shown.track, np.variant, paused())
        env.poke()
    }

    private fun returnNp(ok: () -> Boolean): Boolean {
        val form = npGoes() ?: return false
        val kept = stack.pages.lastOrNull(::isNp)
        if (kept == null) {
            if (!npPushes()) return false
            stack.push(at(MusicPage.NowPlaying, MoveKind.T7), MoveKind.T7, ok = {
                returnStarts = ok()
                if (returnStarts) npPushed(form, now())
                returnStarts
            })
            return true
        }
        val h = stack.popToNp(kept, now(), NowPlayingModel.HOLD_CAP, ok = {
            returnStarts = ok()
            if (returnStarts) npKept(form, now())
            returnStarts
        })
        opened = h
        h.done()
        return true
    }

    private fun returnArmed(c: IdleClock): Boolean {
        val top = stack.top
        return !c.away && !c.held && !c.spent && !stack.backing && hubOf(top)?.search?.open != true && browseOf(top)?.query?.open != true && fieldRun == null &&
            !stack.armed && !stack.taken && idleReturn && npHasTrack(np) && (saver.playing || npShowsTrack(np)) && stack.phase == Phase.Rest &&
            stack.overlay == null && top?.let(::isNp) != true && top?.let(app::rescan) == null && top?.let(app::artPick) == null && seekHold.dir == 0
    }

    private fun returnInputs(c: IdleClock): List<Any?> {
        val top = stack.top
        return listOf(c.away, c.held, c.spent, stack.backing, hubOf(top)?.search?.open, browseOf(top)?.query?.open, fieldRun, stack.armed, stack.taken, idleReturn, np.shown.track, saver.playing, npShowsTrack(np), stack.phase, stack.overlay, top, seekHold.dir)
    }

    private suspend fun npReturn(c: IdleClock) {
        while (true) {
            if (!returnArmed(c)) {
                snapshotFlow { returnArmed(c) }.first { it }
                continue
            }
            val left = c.last + RETURN_MS - now()
            if (left > 0) {
                withTimeoutOrNull(left) { snapshotFlow { returnInputs(c) }.drop(1).first() }
                continue
            }
            while (homeBusy(now())) withFrameMillis { }
            if (!returnArmed(c) || now() - c.last < RETURN_MS) continue
            val seen = returnInputs(c)
            returnAsked = true
            val asked = returnNp { !homeBusy(now()) && returnArmed(c) && now() - c.last >= RETURN_MS }
            while (returnAsked && stack.moving) withFrameMillis { }
            val refused = asked && returnAsked
            returnAsked = false
            if (refused) continue
            if (!c.spent) snapshotFlow { returnInputs(c) }.first { it != seen }
        }
    }

    fun openNowPlaying(): Boolean {
        if (!npHasTrack(np)) return false
        openNp(NpForm.Page)
        return true
    }

    override fun playOpen(form: NpForm, keep: Boolean, cut: Boolean, refused: () -> Unit, play: suspend (MusicSource) -> Boolean): Boolean {
        val s = src ?: return false
        if (s.library.generation.value <= 0) return false
        val t = now()
        val seq = ++opens
        val kept = if (keep) stack.pages.lastOrNull(::isNp) else null
        val h = if (homeBusy(t, keyKnob) || (kept == null && stack.pages.any(::isNp))) {
            null
        } else {
            movePaint.npForm = form
            np.resetFocus(t)
            if (keyKnob) np.knobOn(t)
            env.poke()
            when {
                kept != null -> stack.popToNp(kept, t, NowPlayingModel.HOLD_CAP)
                cut || stack.overlay === volumeOverlay -> stack.cutThenPush(at(MusicPage.NowPlaying, MoveKind.T7), t, NowPlayingModel.HOLD_CAP)
                else -> stack.pushOpen(at(MusicPage.NowPlaying, MoveKind.T7), t, NowPlayingModel.HOLD_CAP)
            }
        }
        if (h != null) opened = h
        scope.launch(FailFast) {
            val d = played { play(s) }
            val ok = d.sent && s.player.state.value.let { it.track != null || it.service != null }
            if (ok) {
                h?.done()
                if (h != null) np.lyrics.open(s.player.state.value.track, np.variant)
            } else {
                h?.fail()
            }
            if (d.refused) refused()
            if (d.word != null) {
                snapshotFlow { stack.phase == Phase.Rest && !stack.armed }.first { it }
                if (seq == opens) toast.show(now(), d.word, "")
            }
        }
        return true
    }

    private fun failFits(): (String) -> Boolean {
        val w = textWidth(Roles.toastLine, roleStyle(Roles.toastLine, env.page, env.density, Ink.white), env.fonts, env.density, env.covers, env.page.board.fontHanMinPx)
        return { t -> toastLineFits(w(t), env.page) }
    }

    private fun trackToast() {
        toast.show(now(), leadOf(np), np.shown.title, track = true)
    }

    private fun screenWoke(on: Boolean) {
        rowsOf(stack.top)?.endMove()
        if (!on) {
            wakeIds = emptyList()
            return
        }
        val s = src
        val own = s?.player?.state?.value
        val ph = app.phone.value?.track
        val pick = Variant.pick(if (s != null) own else null, ph)
        val held = when {
            (pick is NpFeed.Phone) == np.variant -> null
            np.variant -> ph?.let { NpShown.of(it).track }
            s != null -> own?.track
            else -> null
        }
        val picked = when (pick) {
            is NpFeed.Own -> pick.state.track
            is NpFeed.Phone -> NpShown.of(pick.track).track
            null -> null
        }
        wakeIds = listOfNotNull(held, picked).filter { it != np.shown.track }.distinct()
    }

    private fun failTick(fits: (String) -> Boolean) {
        val t = now()
        val kind = stack.overlay?.kind
        val blocked = kind == OverKind.Dlg || kind == OverKind.Jump || kind == OverKind.Volume || idle?.lit == false
        fails.tick(toast, blocked, !blocked && stack.phase == Phase.Rest && !homeBusy(t), mounts, t, fits)
        if (!trackOwed) return
        if (listOfNotNull(stack.top, stack.turn?.to).any(::isNp)) {
            trackOwed = false
        } else if (idle?.lit != false && wakeIds.isEmpty() && !fails.busy(toast, t)) {
            trackOwed = false
            if (np.shown.track != null) trackToast()
        }
    }

    private fun infoWidth(): (String) -> Int {
        val w = textWidth(infoRole, roleStyle(infoRole, env.page, env.density, Ink.white), env.fonts, env.density, env.covers, env.page.board.fontHanMinPx)
        return { t -> pen64(w(t)) }
    }

    private fun openInfo(title: String, kind: SheetKind, d: SheetDone.Info, swap: Boolean) {
        val s = src ?: return
        val over = stack.overlay
        scope.launch(FailFast) {
            val info = act("info", READ_AT) { infoOf(d, s) } ?: return@launch
            val lines = infoLines(info, infoMax64(env.page), infoWidth())
            if (swap) {
                val o = stack.overlay
                if (o == null || o !== over || o.closing) return@launch
                stack.swapMenu(over) { t -> menuHost.menu.open(MenuForm.Sheet, title, lines.lines, t, true, lines.pathRow, true, kind = kind.word) }
                menuHost.act = { true }
            } else {
                if (stack.phase != Phase.Rest || stack.overlay != null) return@launch
                openMenu(MenuForm.Sheet, title, lines.lines, true, lines.pathRow, 0, false, { true }, mixedTitle = true, kind = kind.word)?.let(::libraryOver)
            }
        }
    }

    private fun refuse(over: Overlay?) {
        if (over != null && stack.overlay === over) stack.accept()
    }

    private fun sheetPush(page: MusicPage, kind: MoveKind, row: Int, album: Long, head: Row?, over: Overlay? = stack.overlay, song: Long? = null) {
        val to = at(page, kind, row, head)
        albumSong = song?.let { t -> entryOf(to)?.entry?.let { it to t } }
        stack.cutPush(to, kind, row, album)
        scope.launch {
            withFrameMillis {}
            withFrameMillis {}
            if (stack.turn == null) refuse(over)
        }
    }

    private fun sourceRow(t: SheetTarget): Int = when (t.from) {
        SheetFrom.Playlists -> playlistsOf(stack.top)?.let { playlistsRowAt(it, types.playlists.drawOf(it), it.pane.focus.row) } ?: -1
        SheetFrom.Hub -> hubOf(stack.top)?.let { hubRowAt(it, types.hub.drawOf(it), it.panes[it.pivot].focus.row) } ?: -1
        else -> -1
    }

    private fun openPicker(t: SheetTarget, s: MusicSource) {
        val over = stack.overlay
        scope.launch(FailFast) {
            val p = act("picker", READ) { picker(s, t.listing) } ?: return@launch refuse(over)
            stack.swapMenu(over) { at ->
                pickOver = over
                menuHost.menu.open(MenuForm.Sheet, t.title, p.items, at, mixedTitle = true, kind = t.kind.word)
                menuHost.act = { k ->
                    menuHost.act = { false }
                    scope.launch(FailFast) {
                        when (val d = act("pick", PICK) { runPick(k, p, t, s) }) {
                            is SheetDone.Toast -> toast.show(now(), d.line, d.title, typed = d.typed)
                            else -> Unit
                        }
                        if (over != null && stack.overlay === over && !over.closing) stack.accept()
                    }
                    false
                }
            }
        }
    }

    private var albumSong: Pair<Long, Long>? = null

    private var searchCarry: Pair<Long, Int>? = null

    private fun goAlbum(generation: Long, s: MusicSource, song: Long?, book: Boolean = false, album: suspend (LibraryView) -> Long?) {
        val over = stack.overlay
        val l = if (book) Listing.Books else Listing.Albums
        scope.launch(FailFast) {
            val row = act("album", READ_AT) {
                val v = s.library.view(generation)
                val a = album(v) ?: return@act null
                val at = v.indexOf(l, ApiKind.Album, a) ?: return@act null
                v.page(l, at, 1).rows.firstOrNull()
            }
            if (stack.overlay !== over || over?.closing == true) return@launch
            if (row == null) return@launch refuse(over)
            sheetPush(MusicPage.Album(row.id, row.book), albumPushKind(entryOf(stack.top), models, row, false), -1, row.id, row, over, song)
        }
    }

    private fun goArtist(t: SheetTarget, s: MusicSource) {
        val over = stack.overlay
        scope.launch(FailFast) {
            val rows = act("artist", READ_AT) { artistRows(t, s, pageArtist()) }
            if (stack.overlay !== over || over?.closing == true) return@launch
            if (rows.isNullOrEmpty()) return@launch refuse(over)
            if (rows.size == 1) return@launch sheetPush(MusicPage.Artist(rows[0].id), MoveKind.T3, -1, NO_ALBUM, null, over)
            val names = rows.map { it.title }
            stack.swapMenu(over) { at ->
                menuHost.menu.open(MenuForm.Sheet, t.title, names, at, mixedTitle = true, kind = t.kind.word)
                menuHost.act = { k ->
                    menuHost.act = { false }
                    rows.getOrNull(k)?.let { r -> sheetPush(MusicPage.Artist(r.id), MoveKind.T3, -1, NO_ALBUM, null, over) }
                    false
                }
            }
        }
    }

    private fun pickMusic(t: SheetTarget, words: List<String>, i: Int, sheetSrc: MusicSource, del: SheetDelete?, extras: List<SheetExtra>): Boolean {
        val word = words.getOrNull(i) ?: return true
        val kit = words.size - extras.size
        if (i >= kit) {
            val sheet = extras[i - kit].act(now()) ?: return true
            val over = stack.overlay
            stack.swapMenu(over) { at ->
                menuHost.menu.open(MenuForm.Sheet, sheet.title, sheet.items, at, mixedTitle = true, kind = t.kind.word)
                menuHost.act = sheet.pick
            }
            return false
        }
        val s = src ?: return true
        if (word == ADD_TO_PLAYLIST) {
            openPicker(t, s)
            return false
        }
        if (word == OPEN_PLAYLIST) {
            val l = t.listing ?: return true
            val head = listHead(t)
            val over = stack.overlay
            val row = sourceRow(t)
            scope.launch(FailFast) {
                val id = (l as? Listing.PlaylistTracks)?.playlist
                val gone = id != null && act("open playlist", READ) { s.viewed { v -> v.indexOf(Listing.Playlists, ApiKind.Playlist, id) } } == null
                if (stack.overlay !== over || over?.closing == true) return@launch
                if (gone) return@launch refuse(over)
                sheetPush(MusicPage.ListView(l), MoveKind.T3, row, NO_ALBUM, head, over)
            }
            return false
        }
        if (word == GO_TO_ALBUM) {
            val track = t.track ?: return true
            goAlbum(t.generation, s, track) { v -> v.trackIds(track)?.album }
            return false
        }
        if (word == OPEN_ALBUM) {
            goAlbum(t.generation, s, null) { t.id }
            return false
        }
        if (word == OPEN_BOOK) {
            goAlbum(t.generation, s, null, book = true) { t.id }
            return false
        }
        if (word == GO_TO_ARTIST) {
            goArtist(t, s)
            return false
        }
        if (word == DELETE) {
            val d = del ?: return true
            val a = deleteAsk(t, d.songs, d.files, d.file, d.chapters)
            openMenu(MenuForm.Dlg, a.title, a.items, false, 0, a.lead, true, { k ->
                if (k == a.lead) deleteYes(t, d, sheetSrc)
                true
            }) { menu -> menu.focus.set(a.focus, a.items.size, now(), false) }?.let(::libraryOver)
            return false
        }
        if (t.kind == SheetKind.Entry && (word == REMOVE || word == MOVE_UP || word == MOVE_DOWN)) {
            val v = modelOf(stack.top) as? ListViewModel
            scope.launch(FailFast) {
                when (val d = act("entry", READ) { runEntry(word, t, v, s, now()) }) {
                    is SheetDone.Toast -> toast.show(now(), d.line, d.title, typed = d.typed)
                    else -> Unit
                }
            }
            return true
        }
        if (t.kind == SheetKind.Queue && word != INFO) {
            val q = queueOf(stack.top) ?: return true
            scope.launch(FailFast) {
                act("queue", QUEUE) {
                    try {
                        q.verb(word, t.slot, t.revision, s, now())
                    } catch (e: Refused) {
                        if (e.text.isNotBlank()) toast.show(now(), e.text, e.title)
                        throw e
                    }
                }
            }
            return true
        }
        if (word == RENAME_PLAYLIST) {
            val over = stack.overlay ?: return true
            scope.launch(FailFast) {
                val rows = act("rename playlist", READ) { s.viewed { v -> v.page(Listing.Playlists, 0, v.page(Listing.Playlists, 0, 0).total).rows } }
                if (rows == null || stack.overlay !== over || over.closing) return@launch
                stack.cutOverlay(over, closes = false)
                renameAsk(t, rows, t.title, s)
            }
            return false
        }
        if (word == DELETE_PLAYLIST) {
            val ask = listOf(YES, NO)
            openMenu(MenuForm.Dlg, DELETE_ASK, ask, false, -1, 0, true, { k ->
                if (k == 0) scope.launch(FailFast) {
                    when (val d = act("delete playlist", DROP) { confirmDelete(DELETE_PLAYLIST, t.id, s) }) {
                        is SheetDone.Toast -> toast.show(now(), d.line, d.title, typed = d.typed)
                        else -> Unit
                    }
                }
                true
            }) { menu -> menu.focus.set(ask.lastIndex, ask.size, now(), false) }?.let(::libraryOver)
            return false
        }
        if (word == INFO) {
            val track = t.track ?: return true
            openInfo(t.title, t.kind, SheetDone.Info(track, t.listing == Listing.Queue, t.generation), true)
            return false
        }
        if (word == PLAY || word == SHUFFLE || word == START_OVER) {
            playOpen(npOpenForm(stack.top == null, app.homeFront()), cut = true) {
                runSheet(word, t, it)
                t.listing != null || (word == PLAY && t.track != null)
            }
            return true
        }
        scope.launch(FailFast) {
            when (val d = act("sheet", SHEET) { runSheet(word, t, s) }) {
                is SheetDone.Toast -> toast.show(now(), d.line, d.title, typed = d.typed)
                else -> Unit
            }
        }
        return true
    }

    private fun renameAsk(t: SheetTarget, rows: List<Row>, start: String, s: MusicSource) {
        if (listsOff) return
        val refusal = { n: String ->
            when {
                n == t.title -> null
                !PlaylistName.ok(n) -> NAME_NOT_ALLOWED
                rows.any { it.id != t.id && AutoEq.foldKey(it.title) == AutoEq.foldKey(n) } -> NAME_TAKEN
                else -> null
            }
        }
        typed(TypedAsk(RENAME_PLAYLIST, start, true, "", "", 0, 1, NAME_MAX, refusal, { n -> if (n != t.title) renameSend(t, rows, n, s) }))
    }

    private fun renameSend(t: SheetTarget, rows: List<Row>, name: String, s: MusicSource) {
        val top = stack.top
        val own = entry?.over
        val h = hubOf(top)?.takeIf { t.from == SheetFrom.Hub }
        val note = h?.followFrom(t.id, env.page.ppu)
        scope.launch(FailFast) {
            var r: Renamed? = null
            val d = act("rename playlist", READ) { listEdit(false, t.title) { r = s.playlists.rename(t.id, name) } }
            when (r) {
                Renamed.Done -> if (h != null && note != null) h.follow(note.second, note.first)
                Renamed.NameTaken, Renamed.NameNotAllowed -> {
                    toast.show(now(), RENAME_PLAYLIST, if (r == Renamed.NameTaken) NAME_TAKEN else NAME_NOT_ALLOWED)
                    val free = stack.overlay.let { it == null || it === own }
                    if (stack.top === top && stack.phase == Phase.Rest && free) renameAsk(t, rows, name, s)
                }
                Renamed.Gone -> toast.show(now(), NOT_RENAMED, t.title)
                null -> if (d is SheetDone.Toast) toast.show(now(), d.line, d.title, typed = d.typed)
            }
        }
    }

    private fun libraryOver(o: Overlay): Overlay {
        libraryOvers.retainAll { m -> menuOvers.any { it === m } }
        libraryOvers += o
        return o
    }

    private fun deleteYes(t: SheetTarget, d: SheetDelete, s: MusicSource) {
        if (src !== s || s.library.generation.value != t.generation) {
            deleteToast(t, DeleteDone.Refused)?.let { toast.show(now(), it.line, it.title) }
            return
        }
        scope.launch(FailFast) {
            val done = deleteDone { d.delete(now()) }
            deleteToast(t, done)?.let { toast.show(now(), it.line, it.title) }
            if (done == DeleteDone.Done && (t.kind == SheetKind.Album || t.kind == SheetKind.Book)) owe(t.id, d.artist, s, t.kind == SheetKind.Book)
        }
    }

    private fun owe(album: Long, artist: Long?, s: MusicSource, book: Boolean = false) {
        if (src !== s) return
        exits += OwedExit(album, artist, book)
        readExits(s)
    }

    private fun readExits(s: MusicSource) {
        if (exits.isEmpty()) return
        val epoch = exitEpoch
        val owed = exits.toList()
        scope.launch(FailFast) {
            val due = ArrayList<Pair<OwedExit, List<Long>>>()
            for (e in owed) {
                val leaves = try {
                    exitRead(e, s)
                } catch (x: Busy) {
                    app.log("album ${e.album} exit read: ${x.message}")
                    continue
                } catch (x: Disconnected) {
                    app.log("album ${e.album} exit read: ${x.message}")
                    continue
                } catch (x: NoCard) {
                    app.log("album ${e.album} exit read: ${x.message}")
                    continue
                } ?: continue
                due += e to leaves
            }
            if (exitEpoch != epoch) return@launch
            val ready = due.filter { it.first in exits }
            if (ready.isEmpty()) return@launch
            exits.removeAll(ready.map { it.first }.toSet())
            val pages = stack.pages.toList()
            val leaving = deleteExits(pages.map { entryOf(it)?.page }, ready.map { it.first.album }.toSet(), ready.flatMap { it.second }.toSet()).map { pages[it] }
            if (leaving.isNotEmpty()) stack.leave({ p -> exitEpoch == epoch && leaving.any { it === p } }, popKind)
        }
    }

    private fun dropExits() {
        exits.clear()
        exitEpoch++
    }

    private fun readLost(s: MusicSource) {
        val pages = stack.pages.dropLast(1).mapNotNull { p -> entryOf(p)?.page?.takeIf { it is MusicPage.Album || it is MusicPage.Artist } }.toSet()
        if (pages.isEmpty()) return
        scope.launch(FailFast) {
            val (at, gone) = act("back read", READ + NoCard::class) { s.viewed { v -> v.generation to pages.filterNot { pageListed(v, s, it) }.toSet() } } ?: return@launch
            if (src !== s || at < lostAt) return@launch
            lost = gone
            lostAt = at
        }
    }

    private fun cardOver(o: Overlay): Boolean {
        val r = fieldRun
        return eqSheets.any { it.over === o && it.card } || valueOvers.any { it === o } || r != null && r.over === o && !r.want && !r.sheet.hud.shown
    }

    private fun cardEnd(o: Overlay) {
        if (liftOver === o) liftModel?.drop(0f)
        eqSheets.firstOrNull { it.over === o }?.let { e ->
            eqSheets -= e
            if (!e.picked) e.closed()
        }
        if (!stack.holds(o)) return
        val r = fieldRun
        if (r != null && r.over === o) {
            fieldRun = null
            runEnd(r)
        }
        edit?.takeIf { it.first === o }?.let { (_, m) ->
            m.endEdit()
            edit = null
        }
    }

    fun closeLibrarySheets(newCard: Boolean = false) {
        check(Kit.host.onMain()) { "MusicHost.closeLibrarySheets runs on the main thread only" }
        libraryCloses++
        warm()
        val o = (menuOvers + jump).firstOrNull { stack.holds(it) } ?: stack.overlay
        val card = o != null && newCard && cardOver(o)
        if (o != null && (o === jump || libraryOvers.any { it === o } || card)) {
            if (menuOvers.any { it === o }) {
                menuHost.act = { false }
                menuHost.hold = null
                menuHost.scrim = { false }
            }
            if (card) cardEnd(o)
            stack.cutOverlay(o, after = { env.a.cancel() })
        }
        searchAt = null
        val top = stack.top
        val h = hubOf(top)
        if (top != null && h != null && entryOf(top)?.page is MusicPage.Search && h.search?.open == true) {
            val empty = h.closeField()
            h.poke()
            if (empty) stack.leave({ it === top }, popKind)
        }
        if (!newCard) return
        dropExits()
        types.eq.panes.values.forEach { (it as? EqRowsPane)?.cut() }
        rowsOf(stack.top)?.endMove()
    }

    private fun offPage(p: MusicPage?): Boolean = when (p) {
        MusicPage.Playlists -> listsOff
        is MusicPage.ListView -> listsOff && p.listing is Listing.PlaylistTracks
        MusicPage.History -> historyOff
        else -> false
    }

    private fun offOver(): Overlay? {
        menuHost.menu.content
        val r = entry
        val o = menuOvers.firstOrNull { stack.holds(it) } ?: r?.over?.takeIf { stack.holds(it) } ?: stack.overlay ?: return null
        if (o.closing || r != null && r.over === o && r.ended) return null
        val covers = o.kind == OverKind.Sheet || o.kind == OverKind.Dlg || o.kind == OverKind.Keyboard
        if (covers && stack.phase == Phase.Rest && offPage(entryOf(stack.top)?.page)) return o
        return o.takeIf { listsOff && (menuLists(it) || r != null && r.over === it && r.ask.title == RENAME_PLAYLIST) }
    }

    private fun menuLists(o: Overlay): Boolean {
        if (menuOvers.none { it === o }) return false
        val m = menuHost.menu
        return o === pickOver || ADD_TO_PLAYLIST in m.items || m.kind == SheetKind.Playlist.word || m.kind == SheetKind.Favorites.word || m.title == DELETE_ASK
    }

    private fun offEnd(o: Overlay) {
        val r = entry?.takeIf { it.over === o }
        if (r != null) {
            if (!r.up) entryCut(r) else if (r.asking) entryDiscard(r) else entryClose(r)
            return
        }
        if (menuOvers.any { it === o }) {
            menuHost.act = { false }
            menuHost.hold = null
            menuHost.scrim = { false }
        }
        env.a.cancel()
        if (stack.holds(o)) stack.cutOverlay(o, after = { env.a.cancel() }) else stack.close()
    }

    private fun isHub(s: S): Boolean = entryOf(s)?.page == MusicPage.Hub

    private fun hubFree(): Boolean {
        if ((stack.pages + listOfNotNull(stack.turn?.to)).none(::isHub)) return true
        if (stack.moving || stack.armed) return false
        val top = stack.top?.takeIf(::isHub) ?: return true
        return !stack.taken && hubOf(top)?.lists.orEmpty().none { it.pressed || it.moving }
    }

    private fun hubHeld(): Boolean {
        val m = hubOf(stack.top?.takeIf(::isHub)) ?: return false
        val t = now()
        return env.a.finger || m.pivotDrag || m.switching(t) || types.hub.chromeOf(m)?.moving(t) == true
    }

    private suspend fun hubRest() {
        while (true) {
            snapshotFlow {
                stack.clock
                hubFree()
            }.first { it }
            if (hubFree() && !hubHeld()) return
            withFrameMillis {}
        }
    }

    private fun hubLists(on: Boolean) {
        val hubs = models.entries.mapNotNull { models[it] as? HubModel }.filter { it.set == HubSet.Music }
        if (!on) {
            for (m in hubs) {
                if (m.pivot != HUB_PLAYLISTS) continue
                m.haltList()
                m.select(HUB_ARTISTS)
            }
        }
        music.hub.lists = on
        for (m in hubs) {
            types.hub.forget(m)
            m.poke()
        }
    }

    fun openMusic(t: SheetTarget): Boolean {
        val s = src ?: return false
        if (stack.phase != Phase.Rest || stack.overlay != null || sheetItems(t, false).isEmpty()) return false
        if (t.kind == SheetKind.Chapter && t.listing !is Listing.AlbumTracks) {
            val track = t.track ?: return false
            scope.launch(FailFast) {
                val c = act("chapter", READ_AT) {
                    val v = s.library.view(t.generation)
                    val album = v.trackIds(track)?.album ?: return@act null
                    val at = v.indexOf(Listing.AlbumTracks(album), ApiKind.Song, track) ?: return@act null
                    t.copy(listing = Listing.AlbumTracks(album), start = at, pin = ApiKind.Album, id = album)
                }
                if (c == null) app.log("chapter $track: no book place, no sheet") else openMusic(c)
            }
            return true
        }
        val pins = s.quickplay.available.value
        val offers = t.kind == SheetKind.Song || t.kind == SheetKind.Album || t.kind == SheetKind.Book || t.kind == SheetKind.Chapter
        fun open(pinned: Boolean, del: SheetDelete?, goArtist: Boolean = false, goAlbum: Boolean = true) {
            val extras = app.sheetExtras(t)
            val words = sheetWords(t, pinned, del != null, extras, pins, s.playlists.renames, goArtist, goAlbum, !listsOff)
            openMenu(MenuForm.Sheet, t.title, words, false, -1, 0, false, { i -> pickMusic(t, words, i, s, del, extras) }, mixedTitle = true, kind = t.kind.word)?.let(::libraryOver)
        }
        if (!offers) {
            t.pinned?.let {
                open(it, null)
                return true
            }
        }
        val closes = libraryCloses
        scope.launch(FailFast) {
            val offer = if (offers) async { act("delete offer", READ_AT) { app.sheetDelete(t) } } else null
            val guard = if (offers) async { act("deleting", READ_AT) { app.deleting(t) } } else null
            val pinned = t.pinned ?: t.pin?.takeIf { pins }?.let { k -> act("pinned", READ) { s.viewed { v -> v.pinned(k, t.id) } } } ?: false
            val goes = t.track?.takeIf { t.kind == SheetKind.Song || t.kind == SheetKind.Entry }?.let { track ->
                act("go targets", READ_AT) { artistRows(t, s, pageArtist()).isNotEmpty() to (s.library.view(t.generation).trackIds(track)?.album != null) }
            }
            val del = offer?.await()
            if (guard?.await() == true) return@launch
            if (closes != libraryCloses || stack.phase != Phase.Rest || stack.overlay != null) return@launch
            open(pinned, del, goes?.first ?: false, goes?.second ?: false)
        }
        return true
    }

    private fun pushAlbum(row: Row, at: Int, hubTile: Boolean) {
        if (stack.phase != Phase.Rest || stack.overlay != null) return
        val k = albumPushKind(entryOf(stack.top), models, row, hubTile)
        env.poke()
        stack.push(at(MusicPage.Album(row.id, row.book), k, at, row), k, at, row.id)
    }

    private fun listHead(t: SheetTarget): Row = Row(t.id, ApiKind.Playlist, t.title, "", null, writable = t.writable || t.kind == SheetKind.Favorites)

    private fun pushList(t: SheetTarget, at: Int) {
        if (stack.phase != Phase.Rest || stack.overlay != null) return
        val l = t.listing ?: return
        env.poke()
        stack.push(at(MusicPage.ListView(l), MoveKind.T3, at, listHead(t)), MoveKind.T3, at, NO_ALBUM)
    }

    private fun pushArtist(row: Row, at: Int, thumb: Long) {
        if (stack.phase != Phase.Rest || stack.overlay != null) return
        env.poke()
        stack.push(at(MusicPage.Artist(row.id), MoveKind.T3, at), MoveKind.T3, at, thumb)
    }

    private fun artistRing(am: ArtistModel, i: Int): Boolean {
        if (i == RING_ADD) return ringAdd("artist add", am.ringTarget(i))
        return playOpen(NpForm.Page) { s ->
            artistPlay(s.player, am, i)
            true
        }
    }

    private fun openSearch(owner: S?) {
        val p = entryOf(owner)?.page
        val from = owner != null && stack.top == owner && (p == MusicPage.Hub || p is MusicPage.Search || p is MusicPage.AlbumCol)
        env.poke()
        if (!from) return stack.cut()
        if (p is MusicPage.Search) {
            stack.cut()
            searchAt = owner
            return
        }
        val carry = if (p is MusicPage.AlbumCol) SEARCH_ALBUMS else hubOf(owner)?.searchPivot() ?: -1
        val e = at(MusicPage.Search(music.searchQuery), MoveKind.T3)
        searchCarry = entryOf(e)?.entry?.let { it to carry }
        stack.cutPush(e, MoveKind.T3)
        searchAt = e
    }

    private fun pushCol(letter: Int, pick: Boolean, books: Boolean) {
        if (stack.phase != Phase.Rest || stack.overlay != null) return
        val k = colPushKind(pick)
        env.poke()
        stack.push(at(MusicPage.AlbumCol(letter, books), k), k)
    }

    private fun openQueue() {
        if (stack.top?.let(::isNp) == true) pushQueue()
    }

    private fun pushQueue() {
        if (stack.phase != Phase.Rest || stack.overlay != null) return
        env.poke()
        stack.push(at(MusicPage.Queue, MoveKind.T3), MoveKind.T3)
    }

    private fun openSpeed() {
        val s = src ?: return
        val st = np.state
        val t = st.track ?: return
        val steps = s.player.caps.speeds.sortedDescending()
        if (!np.bookRings() || !st.stretch || steps.isEmpty()) return
        val title = np.shown.album
        scope.launch(FailFast) {
            val book = act("speed", READ) { s.viewed { v -> v.trackIds(t)?.album } } ?: return@launch
            val stored = act("speed", READ) { s.player.spot(book)?.speed ?: st.anchor.speedPct } ?: return@launch
            if (stack.phase != Phase.Rest || stack.overlay != null || np.state.track != t) return@launch
            val near = steps.indices.minByOrNull { abs(steps[it] - stored) } ?: 0
            val o = openMenu(MenuForm.Sheet, SPEED, steps.map(::speedFace), false, -1, 0, false, { k ->
                steps.getOrNull(k)?.let { pct ->
                    scope.launch(FailFast) {
                        if (act("speed", READ) { runCatchingRefused { s.player.speed(pct) } } == false) toast.show(now(), SPEED_NOT_CHANGED, title)
                    }
                }
                true
            }) { menu -> menu.value(near, steps.indexOf(stored), true, now()) }
            speedOf = o?.let { it to book }
        }
    }

    private suspend fun runCatchingRefused(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (_: Refused) {
        false
    }

    private fun npInfo() {
        val track = npInfoTrack(np) ?: return
        openInfo(np.shown.title, SheetKind.Song, SheetDone.Info(track, true, 0L), false)
    }

    override fun back() {
        stack.back(popKind)
    }

    override fun sheet(t: SheetTarget): Boolean = openMusic(t)

    override fun nowPlaying(): Boolean = openNowPlaying()

    override fun album(row: Row, at: Int, hubTile: Boolean) {
        pushAlbum(row, at, hubTile)
    }

    override fun artist(row: Row, at: Int, thumb: Long) {
        pushArtist(row, at, thumb)
    }

    override fun ring(m: ArtistModel, i: Int): Boolean = artistRing(m, i)

    override fun albumAdd(m: AlbumModel): Boolean = ringAdd("album add", m.albumTarget())

    private fun ringAdd(what: String, t: SheetTarget?): Boolean {
        if (t == null) return false
        val s = src ?: return false
        scope.launch(FailFast) {
            when (val d = act(what, ENQUEUE) { runSheet(ADD, t, s) }) {
                is SheetDone.Toast -> toast.show(now(), d.line, d.title, typed = d.typed)
                else -> Unit
            }
        }
        return true
    }

    override fun list(t: SheetTarget, at: Int) {
        pushList(t, at)
    }

    override fun jump(e: MusicEntry) {
        openJump(app.screen(e))
    }

    override fun commit(query: String) {
        music.searchQuery = query
    }

    @Composable
    fun StackClock(pop: (Turn<S>) -> MoveKind) {
        appPop = pop
        PageStackClock(stack, popKind)
        val press = if (app.padFocus) Kit.host.BackPress() else null
        val repeat = remember(stack) { PadRepeat(scope, stack, ::now, ::padSend) }
        val window = LocalWindowInfo.current
        SideEffect {
            backPress = press
            padRepeat = repeat
            stack.begun = { volDue = false }
            stack.keyBegun = { home?.drop(now()) }
        }
        DisposableEffect(repeat) {
            onDispose {
                repeat.dispose()
                padSeekEnd()
                for (p in previews) if (!p.kept && p.moved) previewSet(p, p.found, FailFast + NonCancellable)
                previews.clear()
                if (padRepeat === repeat) padRepeat = null
            }
        }
        LaunchedEffect(repeat, window) {
            snapshotFlow { window.isWindowFocused }.collect {
                if (!it) {
                    repeat.stop()
                    padSeekEnd()
                }
            }
        }
        DisposableEffect(repeat, idle) {
            val c = idle
            val stop: () -> Unit = {
                repeat.stop()
                padSeekEnd()
            }
            val woke: (Boolean) -> Unit = { screenWoke(it) }
            c?.onDown = stop
            c?.onScreen = woke
            onDispose {
                if (c != null && c.onDown === stop) c.onDown = {}
                if (c != null && c.onScreen === woke) c.onScreen = {}
            }
        }
        LaunchedEffect(stack) { snapshotFlow { stack.armed }.collect { if (!it) opened = null } }
        LaunchedEffect(npHalfInks, stack) {
            snapshotFlow { np.revision }.collect {
                if (stack.moving && !stack.armed) return@collect
                npHalfInks.forEach { it.prime(now(), false) }
                npPrimed = np.shown.track
            }
        }
        LaunchedEffect(stack) {
            snapshotFlow { stack.overlay }.collect { o -> if (o != null) toast.opened(o.kind, stack.top?.let(::isNp) == true, now()) }
        }
        LaunchedEffect(stack) {
            snapshotFlow { stack.overlay }.collect { o -> entry?.takeIf { it.up && o !== it.over }?.let(::entryGone) }
        }
        LaunchedEffect(stack) {
            snapshotFlow { stack.overlay }.collect { o ->
                val r = fieldRun ?: return@collect
                if (o === r.over) {
                    r.entry = false
                    r.reopen = false
                    return@collect
                }
                if (r.entry) return@collect
                fieldRun = null
                runEnd(r)
            }
        }
        LaunchedEffect(stack) {
            snapshotFlow { np.lyrics.revision to (fieldRun?.ends?.invoke() == true) }.collect { (_, gone) -> if (gone) fieldEnd() }
        }
        LaunchedEffect(stack) {
            var seen: FieldRun? = null
            snapshotFlow { fieldRun?.let { Triple(it, it.sheet.values(), it.sheet.field()) } }.collect { t ->
                val r = t?.first
                if (r !== seen) {
                    seen = r
                    return@collect
                }
                if (r == null || stack.overlay !== r.over) return@collect
                if (r.sheet.field() < 0 && r.sheet.hud.shown) r.sheet.hud.dismiss()
                fieldSync(r)
            }
        }
        LaunchedEffect(stack) {
            snapshotFlow { stack.overlay to stack.top.takeIf { stack.overlay == null && fieldRun == null } }.collect { (o, top) ->
                for (e in eqSheets.toList()) {
                    if (e.over === o) {
                        e.seen = true
                    } else if (e.seen || o != null) {
                        eqSheets -= e
                        if (!e.picked) e.closed()
                    }
                }
                val m = eqOf(top) ?: return@collect
                types.eq.panes.getValue(m.id).rest(now())
                m.poke()
            }
        }
        LaunchedEffect(volDue, stack.phase) {
            if (!volDue || stack.phase != Phase.Rest) return@LaunchedEffect
            while (homeBusy(now()) || npFading(now()) || env.a.finger || stack.replaying) {
                withFrameMillis { }
                follow()
            }
            volDue = false
            if (stack.overlay == null) openVolume(now())
        }
        LaunchedEffect(stack, idle) {
            val c = idle ?: return@LaunchedEffect
            snapshotFlow { stack.backs }.drop(1).collect { c.stamp(now()) }
        }
        LaunchedEffect(stack, idle) {
            val c = idle ?: return@LaunchedEffect
            snapshotFlow { stack.backing }.drop(1).collect { c.stamp(now()) }
        }
        LaunchedEffect(stack, idle) {
            val c = idle ?: return@LaunchedEffect
            var was = false
            snapshotFlow { lyricsHold() }.collect { h ->
                if (was && !h) c.stamp(now())
                was = h
            }
        }
        LaunchedEffect(stack, idle) {
            val c = idle ?: return@LaunchedEffect
            var seen: Pair<SearchQuery, Int>? = null
            snapshotFlow { (hubOf(stack.top)?.search ?: browseOf(stack.top)?.query)?.let { it to it.ends } }.collect { q ->
                val was = seen
                seen = q
                if (q != null && was != null && q.first === was.first && q.second != was.second) c.stamp(now())
            }
        }
        LaunchedEffect(stack, idle) {
            val c = idle ?: return@LaunchedEffect
            npReturn(c)
        }
        LaunchedEffect(np, stack) {
            var seen = false
            snapshotFlow { np.shown.track }.collect { track ->
                if (track == null) return@collect
                val first = !seen
                seen = true
                val i = wakeIds.indexOf(track)
                wakeIds = if (i >= 0) wakeIds.drop(i + 1) else emptyList()
                if (first || i >= 0 || idle?.lit == false || listOfNotNull(stack.top, stack.turn?.to).any(::isNp)) return@collect
                if (fails.busy(toast, now())) {
                    trackOwed = true
                } else {
                    trackOwed = false
                    trackToast()
                }
            }
        }
        LaunchedEffect(src) {
            val s = src ?: return@LaunchedEffect
            val wake = Channel<Unit>(Channel.CONFLATED)
            var card: Card? = null
            launch {
                s.library.state.map { it.seenCard }.distinctUntilChanged().collect { c ->
                    if (card != null && c != card) {
                        mounts++
                        if (c != Card.Present) fails.cardOut(toast, now())
                    }
                    card = c
                    wake.trySend(Unit)
                }
            }
            launch {
                s.player.state.map { it.fails }.distinctUntilChanged().collect { f ->
                    fails.read(f, card == Card.Present, mounts, toast, now())
                    wake.trySend(Unit)
                }
            }
            val fits = failFits()
            while (true) {
                if (!fails.active && !trackOwed) wake.receive()
                withFrameMillis { failTick(fits) }
            }
        }
        LaunchedEffect(src) {
            val s = src ?: return@LaunchedEffect
            combine(s.library.generation, s.library.state, s.library.scan) { g, state, scan -> g to LibraryMark(state, scan) }.distinctUntilChanged().collect { (_, mark) ->
                if (mark.state.seenCard != Card.Present) dropExits() else readExits(s)
            }
        }
        LaunchedEffect(src) {
            val s = src ?: return@LaunchedEffect
            s.library.generation.collect { readLost(s) }
        }
        LaunchedEffect(src) {
            val s = src ?: return@LaunchedEffect
            var line = ""
            s.library.state.map { it.seenCard to it.down }.distinctUntilChanged().collect { (c, d) ->
                for (e in models.entries) {
                    val m = models[e] ?: continue
                    m.card = c
                    m.down = d
                    (m as? HubModel)?.poke()
                }
                val was = line
                line = statusWord(c, d)
                if (line.isNotEmpty() && line != was) cardGone(s)
            }
        }
        LaunchedEffect(src) {
            val s = src ?: return@LaunchedEffect
            s.player.events.collect { e -> if (e is EngineEvent.NotRenamed) toast.show(now(), NOT_RENAMED, e.name) }
        }
        LaunchedEffect(src) {
            val s = src
            if (s == null) {
                listsOff = false
                historyOff = false
                return@LaunchedEffect
            }
            launch { s.playlists.available.collect { listsOff = !it } }
            s.quickplay.historyOn.collect { historyOff = !it }
        }
        LaunchedEffect(stack) {
            snapshotFlow { offOver() to stack.pages.any { offPage(entryOf(it)?.page) } }.collect { (o, leaves) ->
                if (o != null) offEnd(o)
                if (leaves) stack.leave({ offPage(entryOf(it)?.page) }, popKind)
            }
        }
        LaunchedEffect(src, stack) {
            val s = src ?: return@LaunchedEffect
            s.playlists.available.collectLatest { on ->
                if (music.hub.lists == on) return@collectLatest
                hubRest()
                hubLists(on)
            }
        }
        LaunchedEffect(searchAt) {
            val sc = searchAt ?: return@LaunchedEffect
            while (stack.moving) withFrameMillis {}
            if (stack.top == sc && stack.overlay == null) hubOf(sc)?.let { h ->
                h.openField()
                h.poke()
            }
            searchAt = null
        }
        LaunchedEffect(speedOf) {
            val (o, book) = speedOf ?: return@LaunchedEffect
            val s = src ?: return@LaunchedEffect
            snapshotFlow { Triple(np.state.book, np.state.stretch, np.state.track) }.collect { (b, st, t) ->
                if (stack.overlay !== o) {
                    speedOf = null
                    return@collect
                }
                val gone = !b || !st || t == null || (act("speed", READ) { s.viewed { v -> v.trackIds(t)?.album } } ?: book) != book
                if (gone && stack.overlay === o) {
                    stack.close()
                    speedOf = null
                }
            }
        }
        LaunchedEffect(colFireAt) {
            val sc = colFireAt ?: return@LaunchedEffect
            withFrameMillis {}
            colFireAt = null
            val h = hubOf(sc) ?: return@LaunchedEffect
            val l = colFire(h, stack.top == sc, stack.phase == Phase.Rest, stack.overlay != null)
            if (l >= 0) pushCol(l, true, h.set == HubSet.Books)
        }
        LaunchedEffect(stack) {
            snapshotFlow { stack.overlay }.collect { o ->
                val r = range
                if (r != null && r.first !== o) {
                    rangeLeft()
                    range = null
                }
                if (o == null || o !== editGone) return@collect
                editGone = null
                stack.close()
            }
        }
        LaunchedEffect(stack) {
            snapshotFlow {
                val c = stack.clock
                val o = stack.overlay
                LiftKey(o, menuHost.menu.panelTop, env.page.headerDrop, stack.top, stack.phase != Phase.Rest || o != null && (o.closing || o.moving(c)))
            }.collect { (o, panel, _, top, moving) ->
                val sm = rowsOf(top)
                val inMotion = o != null && o.moving(now())
                if (o == null) {
                    if (liftOver != null) {
                        liftModel?.drop(Tok.motion_scroll)
                        liftModel?.endEdit()
                        liftModel?.poke()
                    }
                    liftOver = null
                    liftModel = null
                    liftDue = null
                } else if (o.kind == OverKind.Keyboard) {
                    if (liftOver != null && liftOver !== o) {
                        liftOver = o
                        o.landed = { liftLanded(o) }
                    }
                } else if (sm != null && o !== liftOver && panel >= 0 && (inMotion || o === liftDue && !o.closing)) {
                    liftDue = null
                    liftOver = o
                    liftModel = sm
                    o.landed = { liftLanded(o) }
                    if (liftAbove(sm, panel) && !o.closing) {
                        if (inMotion) o.open(now() + Tok.motion_scroll.toLong()) else sm.snapAim()
                    }
                    sm.poke()
                } else if (sm != null && o === liftOver && sm === liftModel && panel >= 0 && !moving && !o.closing) {
                    liftAbove(sm, panel)
                    sm.poke()
                } else if (o === liftDue && panel >= 0) {
                    liftDue = null
                }
            }
        }
    }

    @Composable
    fun SettingsPages(pages: Map<S, Shown>) {
        val rest = stack.phase == Phase.Rest
        val type = types.settings
        for ((sc, sh) in pages) {
            key(pageEntry(sc) ?: sc) {
                val m = settingsOf(sc)
                if (m != null) SettingsLayer(
                    m, type.drawOf(m), type.chromes.listed(m.id), env.a, env.bands, env.now,
                    live = rest && stack.top == sc, visible = sh.visible, frozen = sh.frozen, snap = stack.snap,
                    onBack = { stack.back(popKind) },
                    onTap = { r -> if (settingsTap(m, r)) m.glow.clear() },
                    onHold = { r -> settingsHold(m, r).also { if (it) m.glow.clear() } },
                    leavesLit = { stack.moving },
                    headerWins = settingsPage(m.id).headerWins,
                )
            }
        }
    }

    @Composable
    fun EqPages(pages: Map<S, Shown>) {
        val rest = stack.phase == Phase.Rest
        val type = types.eq
        for ((sc, sh) in pages) {
            key(pageEntry(sc) ?: sc) {
                val m = eqOf(sc)
                if (m != null) EqLayer(
                    m, type.drawOf(m), type.chromes.getValue(m.id), env.a, env.bands, env.now,
                    live = rest && stack.top == sc, visible = sh.visible, frozen = sh.frozen, snap = stack.snap,
                    onBack = { stack.back(popKind) },
                    onTap = { line -> if (eqTap(m, line)) m.glow.clear() },
                    onHold = { line -> type.panes.getValue(m.id).hold(m.names[m.pivot], line, actsOf(m)).also { if (it) m.glow.clear() } },
                    leavesLit = { stack.moving },
                )
            }
        }
    }

    @Composable
    fun RescanPages(pages: Map<S, Shown>) {
        val rest = stack.phase == Phase.Rest
        val type = types.rescan
        val shown = idle?.shown != false
        for ((sc, sh) in pages) {
            key(pageEntry(sc) ?: sc) {
                val m = rescanOf(sc)
                val chrome = type.chromeOf(m)
                if (m != null && chrome != null) RescanLayer(
                    m, type.drawOf(m), chrome, env.a, env.bands, env.now,
                    found = { src?.library?.scan?.value?.found ?: 0 },
                    live = rest && stack.top == sc, visible = sh.visible, frozen = sh.frozen, shown = shown,
                    onBack = { stack.back(popKind) },
                    leavesLit = { stack.moving },
                )
            }
        }
        val scan = src?.library?.scan
        LaunchedEffect(this, scan) {
            val flow = scan ?: return@LaunchedEffect
            combine(flow, snapshotFlow { rescanInputs() }) { p, _ -> p }.collect {
                scanRise(it)
                rescanEnd(it)
            }
        }
    }

    private fun rescanInputs(): List<Any?> = listOf(owed, scanOwed, stack.phase, stack.pages.toList(), stack.taken, idle?.shown, stack.pages.map { rescanOf(it)?.drawn })

    private fun rescanStill(): Boolean = stack.taken || idle?.shown == false

    private fun scanRise(p: ScanProgress) {
        if (scanSeen >= 0 && p.fails > scanSeen) scanOwed = true
        scanSeen = p.fails
        if (scanOwed && owed == 0L && stack.phase == Phase.Rest) {
            scanOwed = false
            toast.show(now(), SCAN_FAILED, "")
        }
    }

    private fun rescanEnd(p: ScanProgress) {
        val n = owed
        if (n == 0L || p.done < n || stack.phase != Phase.Rest) return
        val top = stack.top
        val pages = stack.pages.filter { app.rescan(it) != null }
        val m = rescanOf(top)
        if (m != null && !rescanStill() && !m.drawn) return
        val failed = { if (!p.good) toast.show(now(), SCAN_FAILED, "") }
        for ((i, pg) in pages.withIndex()) stack.remove(pg, pg == top && rescanStill(), popKind, if (i == pages.lastIndex) failed else ({}))
        owed = 0L
        scanOwed = false
        if (pages.isEmpty()) failed()
    }

    @Composable
    fun ArtBrowsePages(pages: Map<S, Shown>) {
        val rest = stack.phase == Phase.Rest
        val type = types.artBrowse
        for ((sc, sh) in pages) {
            key(pageEntry(sc) ?: sc) {
                val b = app.artBrowse(sc)
                val m = browseOf(sc)
                if (b != null && m != null) {
                    val view by b.view.collectAsState()
                    ArtBrowseLayer(
                        m, type.drawOf(m), view, env.a, env.bands, env.now,
                        live = rest && stack.top == sc, visible = sh.visible, frozen = sh.frozen,
                        onBack = { stack.back(popKind) },
                        onTap = b.tap,
                        onSearch = b.search,
                        leavesLit = { stack.moving },
                        snap = stack.snap,
                    )
                }
            }
        }
    }

    @Composable
    fun ArtPickPages(pages: Map<S, Shown>) {
        val rest = stack.phase == Phase.Rest
        val type = types.artPick
        for ((sc, sh) in pages) {
            key(pageEntry(sc) ?: sc) {
                val p = app.artPick(sc)
                val m = pickOf(sc)
                if (p != null && m != null) ArtPickLayer(
                    m, type.drawOf(m), env.a,
                    live = rest && stack.top == sc, visible = sh.visible, frozen = sh.frozen,
                    moving = { stack.moving },
                    onPick = p.pick,
                )
            }
        }
    }

    fun forgetRescan() {
        owed = 0L
        scanOwed = false
        val top = stack.top
        for (pg in stack.pages.filter { app.rescan(it) != null }) stack.remove(pg, pg == top && rescanStill(), popKind)
    }

    internal fun eqTap(m: EqModel, line: EqLine) = types.eq.panes.getValue(m.id).tap(m.names[m.pivot], line, actsOf(m))

    internal fun actsOf(m: EqModel): EqActs = eqActs.getOrPut(m) { PaneActs(m) }

    private fun eqLive(m: EqModel): Boolean = eqOf(stack.top) === m && stack.phase == Phase.Rest && stack.overlay == null && !stack.moving && fieldRun?.entry != true

    private inner class PaneActs(private val m: EqModel) : EqActs {
        private var own: Overlay? = null
        private var run: FieldRun? = null

        override fun sheet(sheet: SettingSheet, pick: (Int) -> Boolean, closed: () -> Unit, keep: Boolean): Boolean {
            if (!eqLive(m)) return false
            val e = EqSheet(closed, sheet.form == MenuForm.Sheet && !keep)
            e.over = openSheet(sheet) { i -> pick(i).also { if (it) e.picked = true } } ?: return false
            eqSheets += e
            own = e.over
            run = null
            return true
        }

        override fun fields(sheet: FieldSheet): Boolean {
            if (!eqLive(m) || !openFields(sheet)) return false
            run = fieldRun
            own = null
            return true
        }

        override fun adjust(make: (AdjustHud, (Boolean) -> Unit) -> RowAdjust): Boolean {
            if (!eqLive(m)) return false
            return openAdjust(m, make(rangeHud, ::rangeEnd))
        }

        override fun toast(line1: String, line2: String) {
            toast.show(now(), line1, line2)
        }

        override fun close() {
            val o = run?.takeIf { it === fieldRun }?.over ?: own
            if (o != null && o === stack.overlay) stack.close()
        }

        override fun handOff() {
            val o = run?.takeIf { it === fieldRun }?.over ?: own
            if (o != null && o === stack.overlay) stack.cutOverlay(o, closes = false)
        }

        override fun launch(block: suspend () -> Unit) {
            scope.launch(FailFast, CoroutineStart.UNDISPATCHED) { block() }
        }
    }

    @Composable
    fun MusicPages(pages: Map<S, Shown>, status: StatusState) {
        NpBackdropFeed()
        NpFollow()
        val npStatusScale = npHalves.holding(NpPart.Status).g.s
        val held = seekHold.dir
        val shownStatus = if (held == 0) {
            status
        } else {
            StatusState(status.clock, status.battery, status.percent, if (held > 0) Play.SeekForward else Play.SeekBack, status.bluetooth, status.wifi, status.volume)
        }
        val npStatusInk = rememberStatusInk(shownStatus, npStatusScale, npStatus(npStatusScale))
        SideEffect { npStatusShown = npStatusInk }
        val rest = stack.phase == Phase.Rest
        SideEffect { if (rest) aimsRest() }
        val origin = remember(env.np, grow) { sceneOrigin(env.np, grow) }
        val hide = saver.hiding && hideReady && (hideHeld || !(np.lyricsShown() && np.lyrics.blank))
        SideEffect { hideHeld = hide }
        for ((sc, sh) in pages) {
            key(pageEntry(sc) ?: sc) {
                val e = entryOf(sc)
                val pm = e?.let { models[it.entry] }
                val type = types.musicOf(pm)
                if (e?.page == MusicPage.NowPlaying) {
                    Box(
                        Modifier.offset { IntOffset(npX, 0) }.pxSize(env.np.widthPx, env.np.heightPx).graphicsLayer {
                            val k = saverPageZoom()
                            scaleX = k
                            scaleY = k
                            transformOrigin = origin
                        },
                    ) {
                        NowPlayingLayer(
                            np, npGeo, env.covers, np.shownArt, npStatusInk, env.a, env.accent, env.accentOff, env.now,
                            live = rest && stack.top == sc && (!saver.up || saver.hiding), visible = sh.visible && !npCovered, frozen = sh.frozen || npCovered,
                            hideFocus = stack.hideFocus, snap = stack.snap,
                            onAct = ::npTap,
                            onSeek = { ms -> if (npSeekLive()) seekTo(ms, src) },
                            split = split,
                            backdrop = backdrop,
                            onArtHold = ::npArtHold,
                            asleep = npCovered,
                            variantFade = rest && stack.top == sc && stack.overlay == null && !saver.up && idle?.away != true,
                            bandX = npX,
                            grow = grow,
                            halfInks = npHalfInks,
                            still = when {
                                !saver.up || stack.top != sc -> NpStill.Live
                                saver.hiding -> if (hide) NpStill.Hide else NpStill.Live
                                else -> NpStill.Show
                            },
                            drawn = npDrawn,
                        )
                    }
                } else if (e != null && type != null) {
                    type.LayerOf(e, pm, src, PageAt(rest && stack.top == sc, sh.visible, sh.frozen, stack.hideFocus, stack.snap, stack.covered) { stack.moving }, this)
                }
            }
        }
    }

    @Composable
    fun MoveCanvas(painter: Boolean) {
        if (!painter) return
        Canvas(Modifier.pxSize(env.box.widthPx, env.box.heightPx)) {
            val t = stack.clock
            clipRect {
                with(movePaint) { drawMove(t, null) }
            }
        }
    }

    internal fun jumpGrid(grid: (S) -> JumpGrid? = jumpGrids): JumpGrid? = jumpOwner?.let { o -> hubOf(o)?.jump ?: colOf(o)?.jumpGrid ?: grid(o) }

    private fun jumpPick(l: Int, pick: (S, Int) -> Unit = jumpPicks) {
        val owner = jumpOwner
        val jumpHub = hubOf(owner)
        val jumpCol = colOf(owner)
        if (jumpHub != null) {
            hubPicked(jumpHub, l, now())
        } else if (jumpCol != null) {
            jumpCol.jump(l, now())
            jumpCol.poke()
        } else if (owner != null) {
            pick(owner, l)
        }
        stack.close()
    }

    @Composable
    fun JumpHost(grid: (S) -> JumpGrid?, pick: (S, Int) -> Unit) {
        SideEffect {
            jumpGrids = grid
            jumpPicks = pick
        }
        val g = jumpGrid(grid)
        if (stack.overlay !== jump || g == null) return
        JumpGridOverlay(
            g, jump, env.grid, env.a, env.now,
            onPick = { l -> jumpPick(l, pick) },
            onExit = { stack.close() },
            onSearch = { openSearch(jumpOwner) },
            layer = OVER,
            band = if (env.page.navOn) navGround else null,
        )
    }

    private fun menuPick(over: Overlay, i: Int): Boolean {
        val closes = menuHost.act(i)
        if (closes) {
            previews.firstOrNull { it.over === over }?.kept = true
            if (over === instantOver) {
                instantPick = over
                stack.cutOverlay(over)
            } else {
                stack.accept()
            }
        }
        return closes
    }

    @Composable
    fun MenuOverlayHost() {
        val over = stack.overlay
        val r = range
        if (r != null && r.first === over) {
            AdjustOverlayHost(rangeSource)
            return
        }
        if (over == null || menuOvers.none { it === over }) return
        val f = fieldRun?.takeIf { it.over === over }
        if (f != null) {
            val src = remember(f) {
                object : AdjustSource {
                    override val hud = f.sheet.hud

                    override fun tap(h: AdjustHit) = fieldTap(f, h)

                    override fun back() = fieldBack(f)

                    override fun number(side: Int): Boolean = fieldNumber(f)
                }
            }
            if (f.sheet.hud.shown) {
                AdjustOverlayHost(src)
                return
            }
            val want = f.want
            LaunchedEffect(over, f, want) {
                if (!want) return@LaunchedEffect
                while (!over.closing && over.moving(now())) withFrameMillis { }
                if (over.closing || fieldRun !== f) return@LaunchedEffect
                f.want = false
                opened(true)
                f.sheet.adjust(now())
            }
            Kit.host.Back(f.live && f.choice == null) { fieldDrop(f) }
            Kit.host.Back(f.choice != null) {
                stack.backed()
                choiceBack(f)
            }
            Kit.host.Back(f.pick.at != PickStep.None) {
                stack.backed()
                pickBack(f)
            }
        }
        val bl = LocalBleed.current
        val ins = remember(bl) { Insets(bl.left, bl.top, bl.right, bl.bottom) }
        MenuOverlay(
            menuHost.menu, over, env.box, env.a, env.now,
            onPick = { i -> menuPick(over, i) },
            onClose = { stack.close() },
            layer = OVER,
            accent = env.accent,
            accentOff = env.accentOff,
            band = if (env.page.navOn) navGround else null,
            onHold = menuHost.hold,
            onScrim = menuHost.scrim,
            bleed = ins,
            onStatus = menuHost.status,
        )
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun EntryHost(ime: ImeInsets = rememberIme(), keyboard: SoftwareKeyboardController? = LocalSoftwareKeyboardController.current) {
        val r = entry ?: return
        val o = r.over
        if (stack.overlay !== o) return
        val s = env.box
        val k = env.grid
        val focus = remember(r) { FocusRequester() }
        DisposableEffect(r, keyboard) { onDispose { keyboard?.hide() } }
        BlockBelow(env.a, ENTRY)
        Kit.host.Back(!r.ended) {
            stack.backed()
            entryBack(r)
        }
        LaunchedEffect(r, r.shows) {
            if (!r.live) return@LaunchedEffect
            focus.requestFocus()
            keyboard?.show()
        }
        LaunchedEffect(r, r.hides) {
            if (r.hides > 0) keyboard?.hide()
        }
        LaunchedEffect(r) {
            snapshotFlow { r.text }.drop(1).collect { entryStamp() }
        }
        val height = Screens.host.rootHeight()
        LaunchedEffect(r, ime) {
            snapshotFlow { Triple(r.live, idle?.away == true, ime.target()) }.collect { (live, away, b) ->
                when {
                    !live -> r.armedAt = 0
                    b > 0 -> if (!away) r.armedAt = height()
                    r.armedAt == 0 -> Unit
                    away -> {
                        r.armedAt = 0
                        r.fell = true
                    }
                    r.armedAt != height() -> r.armedAt = 0
                    else -> {
                        r.armedAt = 0
                        stack.backed()
                        entryBack(r)
                    }
                }
            }
        }
        LaunchedEffect(r) {
            snapshotFlow { idle?.away == true }.collect { away ->
                if (!away && r.fell && r.live) {
                    r.fell = false
                    r.shows++
                }
            }
        }
        val form = remember(r) { Screens.host.entryForm(r.ask) }
        val cap = remember(r) { TypedCap(r.ask) }
        val paint = remember { Paint() }
        val frame = rememberOverlayFrame(o, env.now, { t -> toast.moving(t) || (r.asking && r.dlg.moving(t)) }, toast::wakeAt, { Triple(toast.shows, r.asking, r.dlg.revision) }) { t ->
            if (r.asking) {
                r.dlg.rise(t)
                if (r.dlg.done(t)) entryKeep(r)
            }
        }
        val text = r.text
        val ink = remember(r, text, k, env.density, env.fonts, env.covers) { entryInk(env.measurer, r.ask, text, k, env.fonts, env.density, env.covers) }
        val dx = k.left - s.left
        val field = entryField(k, dx)
        val b = LocalBleed.current
        val ins = remember(b) { Insets(b.left, b.top, b.right, b.bottom) }
        Box(Modifier.pxSize(s.widthPx, s.heightPx)) {
            Canvas(Modifier.pxSize(s.widthPx, s.heightPx).bleed(b)) {
                clipRect {
                    val t = frame.value
                    entryPanel(ink, k, dx, o.panelLook(t), env.accent, r.asking || toast.visible(t), paint, b = b)
                }
            }
            Box(Modifier.pxAt(field).tapTarget(env.a, Tap({}, {}, { if (r.live) r.shows++ }), ENTRY, name = { ENTRY_FIELD }))
            InterceptPlatformTextInput(form) {
                BasicTextField(
                    r.state,
                    Modifier.pxSize(1, 1).graphicsLayer { alpha = 0f }.semantics { hideFromAccessibility() }.focusRequester(focus),
                    readOnly = !r.live,
                    inputTransformation = cap,
                    keyboardOptions = KeyboardOptions(keyboardType = if (r.ask.text) KeyboardType.Text else KeyboardType.Number, imeAction = ImeAction.Done),
                    onKeyboardAction = KeyboardActionHandler { entryDone(r) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
            }
            if (r.asking) {
                MenuOverlay(
                    r.menu, r.dlg, s, env.a, env.now,
                    onPick = { i ->
                        entryPick(i)
                        true
                    },
                    onClose = { entryDismiss(r) },
                    layer = ENTRY,
                    accent = env.accent,
                    accentOff = env.accentOff,
                    band = if (s.navOn) navGround else null,
                    onScrim = {
                        entryDismiss(r)
                        true
                    },
                    bleed = ins,
                )
            }
        }
    }

    @Composable
    private fun AdjustOverlayHost(src: AdjustSource) {
        val s = env.box
        val at = remember(src.hud) { AdjustDown() }
        BlockBelow(env.a, OVER)
        Kit.host.Back(true) {
            stack.backed()
            if (!src.hud.hiding) src.back()
        }
        Box(Modifier.pxSize(s.widthPx, s.heightPx)) {
            AdjustLayer(src.hud, s, env.covers, env.now)
            val tap = Tap(
                onPress = { at.fresh = true },
                onCancel = { at.hit = AdjustHit.None },
                onTap = { if (!src.hud.hiding) src.tap(at.hit) },
                onLong = { at.number >= 0 && !src.hud.hiding && src.number(at.number) },
                onAt = { o ->
                    if (at.fresh) {
                        at.fresh = false
                        at.hit = src.hud.hit(o.x, o.y, s)
                        at.number = if (at.hit == AdjustHit.None) src.hud.numberAt(o.x, o.y) else -1
                    }
                },
            )
            Box(Modifier.pxSize(s.widthPx, s.heightPx).tapTarget(env.a, tap, OVER, name = { ADJUST }, part = { o -> src.hud.part(o.x, o.y, s) }))
        }
    }

    internal fun adjustShown(over: Overlay?): AdjustHud? {
        if (over == null) return null
        val h = if (range?.first === over) rangeHud else fieldRun?.takeIf { it.over === over }?.sheet?.hud
        return h?.takeIf { it.shown && !it.hiding }
    }

    internal fun adjustRects(h: AdjustHud): List<Pair<String, Rect>> =
        h.rects(env.box).map { (part, r) -> part to Rect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) }

    internal fun adjustHit(h: AdjustHud, o: Offset): String? = h.part(o.x, o.y, env.box)

    @Composable
    private fun NpBackdropFeed() {
        val shown = saverShown
        val hiding = saver.hiding
        val asked = saver.up && !hiding && saver.scenes?.mvOn != true && saver.scenes?.mvOnly != true && !app.backdropWanted(np.shown.track)
        val cover = np.lyricsShown() || asked
        val drop = coverAsked && !asked
        val behind = saverGrow != grow && (saver.up || saver.soon) && saver.scenes?.mvOn != true && saver.scenes?.mvOnly != true && app.backdropWanted(np.shown.track) && np.artFor == np.shown.track
        val pre = !asked && saver.soon && !saver.up && saver.scenes?.mvOn != true && saver.scenes?.mvOnly != true && !app.backdropWanted(np.shown.track)
        val pending = NpCoverGround(
            b = backdrop,
            cover = cover,
            art = np.art?.takeIf { !np.artPhone },
            artId = np.artId,
            backdrop = app.backdrop,
            scale = npGeo.s,
            work = np.workContext,
            now = ::now,
            cut = { same -> same || saver.up || drop },
            grow = grow,
            saverGrow = if (saver.up || behind || pre) saverGrow else grow,
            covers = saverCover,
            under = behind,
            pre = pre,
        ) { id, same ->
            npSongArt = id != null
            npCoverShown = id
            if (id != null && !same) app.npSongArtShown()
        }
        SideEffect {
            saverCover.want(npGeo.s.widthPx + saverGrow.left + saverGrow.right, npGeo.s.heightPx + saverGrow.top + saverGrow.bottom)
            groundSeen = shown to pending
            coverAsked = asked
            hideReady = hiding && (hideReady || !pending)
        }
        LaunchedEffect(backdrop) {
            try {
                snapshotFlow { saverShown to groundSeen }.collect { (scene, seen) ->
                    if (scene) {
                        sceneTail = true
                        return@collect
                    }
                    if (seen.first || seen.second) return@collect
                    if (!sceneTail) return@collect
                    while (!saverShown && backdrop.fading(now())) withFrameMillis { }
                    if (!saverShown) sceneTail = false
                }
            } finally {
                sceneTail = false
            }
        }
    }

    fun npBack(): Boolean {
        val l = np.lyrics
        val t = now()
        if (app.padFocus && saver.session && saver.scenes != null && !l.mode && l.form(np.shown.track, np.variant).let { it == LyricsForm.Mv || it == LyricsForm.Zune }) {
            mvEnd(t)
            return true
        }
        if (!np.lyricsView) return false
        if (l.fading(t)) {
            if (l.on(np.variant)) {
                np.keyed(t)
                l.reverse(t, np.variant)
                syncMode(false)
                return true
            }
            l.land(np.variant)
        }
        if (!l.shown(np.variant)) return false
        np.keyed(t)
        l.hand = null
        l.toggle(t, np.variant)
        syncMode(false)
        return true
    }

    private fun syncMode(want: Boolean) {
        val pl = app.phoneLyrics
        if (np.variant && pl != null) {
            pl.setMode(np.lyrics.phoneMode)
            np.lyrics.echo(pl.mode.value, true)
            return
        }
        if (np.lyrics.wanted(want)) app.lyricsModeChanged(want)
    }

    private fun lyricsOpen(other: Boolean) {
        val l = np.lyrics
        val mv = other && mvOffered
        if (np.variant || l.mode) {
            if (!mv) lyricsToggle()
            return
        }
        if (!l.any(np.shown.track, false)) return
        val was = l.other
        l.other = mv
        if (l.styleNow() == LyricsStyle.Mv && l.lyricsOn()) {
            l.other = was
            return
        }
        lyricsToggle()
        if (!l.lyricsOn()) l.other = false
    }

    private fun lyricsToggle(to: Boolean? = null) {
        val l = np.lyrics
        val t = now()
        np.keyed(t)
        if (np.variant && l.phoneLyrics) {
            if (l.fading(t)) l.reverse(t, true) else l.toggle(t, true)
            syncMode(l.want)
            return
        }
        val shown = np.shown.track
        if (l.fading(t) && !l.mode && !l.has(shown)) l.land()
        if (stack.overlay === volumeOverlay) stack.cutOverlay(volumeOverlay)
        if (l.styleNow() == LyricsStyle.Mv && !l.mode && !l.fading(t) && !np.variantFading(t)) {
            val was = l.form(shown, false)
            val on = to ?: !l.lyricsOn()
            syncMode(on)
            if (was == LyricsForm.Normal && l.form(shown, false) == LyricsForm.Normal) toast.show(t, if (on) MODE_ON else MODE_OFF, "")
            return
        }
        var want = to ?: !l.want
        when {
            l.fading(t) -> {
                l.reverse(t)
                want = l.mode
                if (want) l.hand = if (l.timed(shown, false)) null else l.track
            }
            l.mode -> {
                l.toggle(t)
                l.hand = null
                want = false
            }
            l.has(shown) -> {
                l.toggle(t)
                l.hand = if (l.timed(shown, false)) null else l.track
                want = true
            }
            else -> toast.show(t, if (want) MODE_ON else MODE_OFF, "")
        }
        syncMode(want)
    }

    fun showLyrics(on: Boolean) {
        val l = np.lyrics
        if (!np.lyricsView) return
        if (np.variant || l.mode == on) {
            if (l.wanted(on)) app.lyricsModeChanged(on)
            return
        }
        lyricsToggle(on)
    }

    val fieldSheet: FieldSheet? get() = fieldRun?.sheet

    internal val npBackdrop: NpBackdrop get() = backdrop

    internal fun npTap(a: NpAct) {
        if (stack.phase != Phase.Rest || stack.top?.let(::isNp) != true) return
        when (a) {
            NpAct.Back -> stack.back(popKind)
            NpAct.Lyrics -> if (np.lyricsView) lyricsOpen(false)
            NpAct.LyricsOther -> if (np.lyricsView) {
                np.cancelTouch()
                lyricsOpen(true)
            }
            NpAct.LyricsSheet -> openOffset()
            NpAct.Queue -> openQueue()
            NpAct.Info -> npInfo()
            NpAct.Controls -> openVolume(now())
            NpAct.Speed -> openSpeed()
            else -> npSend(a)
        }
    }

    private fun npSend(a: NpAct) {
        scope.launch(FailFast, CoroutineStart.UNDISPATCHED) { act("now playing", HEART) { npAct(a, np, src, phone, toast, env.now) } }
    }

    internal fun npArtHold(): Boolean = npSeekLive() && !stack.taken && !npSongArt && app.npArtHold()

    private fun dislikes(): Boolean = src?.favorites?.dislikes?.value == true

    fun openNpKeys(): Boolean {
        if (stack.phase != Phase.Rest || stack.overlay != null || stack.top?.let(::isNp) != true || (src == null && phone == null)) return false
        val local = !np.variant && npInfoTrack(np) != null
        val word = !local && (np.variant || np.shown.title.isEmpty())
        val art = if (np.variant) emptyList() else app.npKeyArt()
        val words = npKeyWords(np, local, offsetShown(), art.map { it.word }, dislikes())
        val of = np.shown.track
        np.cancelTouch()
        val title = if (word) NOW_PLAYING else np.shown.title
        return openMenu(MenuForm.Sheet, title, words, false, -1, 0, false, { i -> npKeyPick(words.getOrNull(i), art, of) }, mixedTitle = !word, kind = if (word) "" else SheetKind.Song.word) != null
    }

    private fun npKeyPick(w: String?, art: List<NpKeyVerb>, of: Long?): Boolean {
        if (w == null) return true
        val a = when {
            w.startsWith(KEY_REPEAT) -> NpAct.Repeat
            w.startsWith(KEY_SHUFFLE) -> NpAct.Shuffle
            np.shown.track == of && w == npHeartWord(np, dislikes()) -> NpAct.Favorite
            else -> null
        }
        if (a != null) {
            npSend(a)
            return true
        }
        art.firstOrNull { it.word == w }?.let {
            it.act()
            return true
        }
        val over = stack.overlay ?: return true
        stack.cutOverlay(over) {
            when (w) {
                KEY_QUEUE -> openQueue()
                INFO -> npInfo()
                LYRICS_OFFSET -> openOffset()
                else -> if (w.startsWith(KEY_SPEED)) openSpeed()
            }
        }
        return false
    }

    private fun offsetShown(): Boolean {
        val track = np.shown.track ?: return false
        val l = np.lyrics
        return np.lyricsShown() && l.track == track && l.lines.isNotEmpty()
    }

    fun openOffset() {
        val track = offsetOpen() ?: return
        fieldEnd()
        val p = phone?.track
        val edit = (if (np.variant && p != null) app.phoneLyrics?.offset(p) else app.offset(track)) ?: return
        val search = if (np.variant && p != null) app.phoneLyrics?.search(p) else src?.lyrics?.search(track)
        val row: (() -> Unit)? = if (search == null) null else ({ fieldRun?.let(::pickSearch) })
        val sheet = OffsetSheet(edit, input = { np.touched(now()) }, search = row)
        val r = FieldRun(sheet, null, { offsetOpen() == track }, track = track) { offsetGone(track) }
        r.pick.search = search
        fieldOpen(r)
    }

    internal fun openFields(sheet: FieldSheet): Boolean {
        if (stack.phase != Phase.Rest || stack.taken || fieldUp()) return false
        fieldEnd()
        val top = stack.top
        val pivot = shownPivot(top)
        fieldOpen(FieldRun(sheet, top, { stack.top == top && !sheet.gone() }) { sheet.gone() || shownPivot(top) != pivot })
        return true
    }

    private fun shownPivot(s: S?): String? = rowsOf(s)?.let { it.names.getOrNull(it.pivot) }

    private fun fieldUp(): Boolean = fieldRun?.let { !it.entry || it.reopen } == true

    private fun offsetOpen(): Long? {
        if (!np.lyricsView || stack.top?.let(::isNp) != true || stack.taken || stack.phase != Phase.Rest) return null
        if (fieldUp()) return null
        val l = np.lyrics
        val t = now()
        if (l.fading(t)) l.land(np.variant)
        val track = np.shown.track ?: return null
        return if (!l.shown(np.variant) || l.track != track || l.lines.isEmpty()) null else track
    }

    private fun offsetGone(track: Long): Boolean {
        val l = np.lyrics
        return !np.lyricsView || !l.shown(np.variant) || np.shown.track != track || l.track != track || !(l.pending || l.lines.isNotEmpty())
    }

    private fun fieldOpen(r: FieldRun) {
        fieldRun = r
        fieldMenu(r, -1)
    }

    private fun fieldCells(r: FieldRun, m: Menu = menuHost.menu) {
        val p = r.pick
        when (p.at) {
            PickStep.None -> m.cells(r.sheet.values(), r.sheet.mixed(), r.sheet.field())
            PickStep.Search -> {
                m.splitRows(SEARCH_TYPED)
                m.mixedValues(SEARCH_TYPED)
                m.cells(listOf(p.title, p.artist, ""), SEARCH_ITEMS.map { false }, -1)
            }
            PickStep.Results -> m.cells(p.hits.map(::hitTime), p.hits.map { true }, -1)
        }
    }

    private fun fieldSync(r: FieldRun) {
        r.live = r.sheet.field() >= 0
        if (!r.live) r.want = false
        if (r.choice == null && !r.entry && r.pick.at == PickStep.None) fieldCells(r)
        offsetSync(r)
    }

    private fun offsetSync(r: FieldRun) {
        val t = r.track ?: return
        val sheet = r.sheet as? OffsetSheet ?: return
        np.lyrics.retime(t, sheet.edit.shownMs)
    }

    internal fun heldOffset(track: Long): Int? {
        val r = fieldRun ?: return null
        if (r.track != track) return null
        return (r.sheet as? OffsetSheet)?.edit?.shownMs
    }

    private fun fieldMenu(r: FieldRun, at: Int) {
        val sheet = r.sheet
        val search = r.pick.at == PickStep.Search
        val items = if (search) SEARCH_ITEMS else sheet.items
        r.over = checkNotNull(
            openMenu(
                MenuForm.Sheet, if (search) SEARCH_LYRICS else sheet.title, items, readOnly = false, mixedRow = -1, lead = 0, confirm = false,
                act = { i -> fieldPick(r, i) },
                keys = if (search) SEARCH_ITEMS else emptyList(),
                setup = { m ->
                    fieldCells(r, m)
                    r.live = sheet.field() >= 0
                    if (at >= 0) m.focus.set(at, items.size, now(), false)
                    offsetSync(r)
                },
                hold = { i -> fieldHold(r, i) },
                scrim = { r.pick.at == PickStep.None && sheet.scrim().also { fieldSync(r) } },
            ),
        ) { "a field sheet opens on a free slot" }.also { it.back = { fieldEdge(r) } }
    }

    private fun fieldPick(r: FieldRun, i: Int): Boolean {
        if (r.pick.at == PickStep.Results && r.pick.storing) return false
        val n = when (r.pick.at) {
            PickStep.None -> r.sheet.items.size
            PickStep.Search -> SEARCH_ITEMS.size
            PickStep.Results -> r.pick.hits.size
        }
        menuHost.menu.focus.set(i, n, now(), false)
        when {
            r.pick.at == PickStep.Search -> searchPress(r, i)
            r.pick.at == PickStep.Results -> pickStore(r, i)
            r.live -> r.sheet.pickLive(i)
            else -> when (val p = r.sheet.press(i)) {
                FieldPress.Field -> r.want = true
                is FieldPress.Choice -> fieldChoice(r, p.sheet, i)
                FieldPress.None -> Unit
            }
        }
        fieldSync(r)
        return false
    }

    private fun fieldChoice(r: FieldRun, c: SettingSheet, i: Int) {
        require(c.form == MenuForm.Sheet) { "a field sheet's choice is a sheet" }
        r.choice = c
        r.at = i
        r.act = menuHost.act
        r.hold = menuHost.hold
        r.scrim = menuHost.scrim
        stack.swapMenu(r.over) { t ->
            val menu = menuHost.menu
            menu.open(MenuForm.Sheet, c.title, c.items, t, kind = c.kind, keys = c.keys)
            frameMenu(menu, env.box)
            if (c.focus >= 0) menu.value(c.focus, c.mark, c.wrap, t)
            menuHost.act = { k ->
                r.sheet.choose(k)
                choiceEnd(r)
                false
            }
            menuHost.hold = null
            menuHost.scrim = {
                choiceBack(r)
                true
            }
        }
    }

    private fun choiceBack(r: FieldRun) {
        r.sheet.back()
        choiceEnd(r)
    }

    private fun choiceEnd(r: FieldRun) {
        fieldSync(r)
        stack.swapMenu(r.over) { t ->
            val menu = menuHost.menu
            r.choice = null
            menu.open(MenuForm.Sheet, r.sheet.title, r.sheet.items, t)
            frameMenu(menu, env.box)
            fieldCells(r, menu)
            menu.focus.set(r.at, r.sheet.items.size, t, false)
            menuHost.act = r.act
            menuHost.hold = r.hold
            menuHost.scrim = r.scrim
        }
    }

    private fun fieldRaise(r: FieldRun) {
        fieldSync(r)
        stack.swapMenu(r.over, rise = true) { _ -> fieldCells(r) }
    }

    private fun fieldTap(r: FieldRun, h: AdjustHit) {
        r.sheet.tap(h)
        if (h == AdjustHit.Exit) fieldRaise(r) else fieldSync(r)
    }

    private fun fieldBack(r: FieldRun) {
        if (r.sheet.back()) fieldRaise(r) else fieldSync(r)
    }

    private fun fieldEdge(r: FieldRun): Boolean = when {
        r.pick.at != PickStep.None -> {
            pickBack(r)
            true
        }
        r.sheet.hud.shown -> true
        r.choice != null -> {
            choiceBack(r)
            true
        }
        r.live -> r.sheet.back().also { fieldSync(r) }
        else -> false
    }

    private fun fieldDrop(r: FieldRun) {
        val kept = r.sheet.back()
        fieldSync(r)
        if (kept) stack.backed() else stack.back(true, popKind)
    }

    private fun fieldEntry(r: FieldRun, i: Int) {
        r.held = i
        r.entry = true
        r.gen++
    }

    private fun fieldNumber(r: FieldRun): Boolean {
        val i = r.sheet.field()
        if (!r.sheet.typed(i)) return false
        fieldEntry(r, i)
        stack.cut()
        return fieldHeld(r, r.sheet.holdNumber())
    }

    private fun fieldHold(r: FieldRun, i: Int): Boolean {
        if (r.pick.at != PickStep.None || !r.sheet.typed(i)) return false
        fieldEntry(r, i)
        stack.cut()
        return fieldHeld(r, r.sheet.hold(i))
    }

    private fun fieldHeld(r: FieldRun, held: Boolean): Boolean {
        fieldSync(r)
        if (!held) fieldEnd()
        return held
    }

    private fun returning(): FieldRun? = fieldRun?.takeIf {
        val o = stack.overlay
        it.wait?.isActive == true && !it.dropped && entry?.ended != false && stack.phase == Phase.Rest && (o == null || o.kind == OverKind.Keyboard)
    }

    fun fieldReturn(adjust: Boolean) {
        val r = fieldRun ?: return
        if (!r.entry) return
        if (stack.overlay === r.over) {
            r.entry = false
            return
        }
        val gen = r.gen
        r.wait = scope.launch(FailFast) {
            while (stack.overlay != null || stack.moving) withFrameMillis { }
            if (fieldRun !== r || r.gen != gen) return@launch
            if (r.dropped || !r.reopens()) {
                fieldEnd()
                return@launch
            }
            r.reopen = true
            if (adjust) r.sheet.press(r.held)
            fieldMenu(r, r.held)
            if (adjust) {
                fieldSync(r)
                if (r.sheet.adjust(now())) stack.touch()
            }
            r.over?.let { o -> while (stack.holds(o)) withFrameMillis { } }
        }
    }

    fun fieldKey(d: Int): Boolean {
        if (range?.second?.key(d) == true) return true
        val r = fieldRun ?: return false
        if (!r.sheet.key(d)) return false
        fieldSync(r)
        return true
    }

    fun fieldEnd() {
        val r = fieldRun ?: return
        fieldRun = null
        val over = r.over
        runEnd(r)
        if (over != null && stack.overlay === over) stack.close()
    }

    private fun runEnd(r: FieldRun) {
        r.sheet.dismiss()
        offsetSync(r)
        r.pick.drop()
    }

    private fun pickSearch(r: FieldRun) {
        val p = r.pick
        p.title = byteCut(p.search?.title ?: np.shown.title, NAME_MAX)
        p.artist = byteCut(p.search?.artist ?: np.shown.artist, NAME_MAX)
        p.at = PickStep.Search
        searchMenu(r, 0)
    }

    private fun searchMenu(r: FieldRun, at: Int) {
        stack.swapMenu(r.over) { t ->
            val menu = menuHost.menu
            menu.open(MenuForm.Sheet, SEARCH_LYRICS, SEARCH_ITEMS, t, keys = SEARCH_ITEMS)
            frameMenu(menu, env.box)
            fieldCells(r, menu)
            menu.focus.set(at, SEARCH_ITEMS.size, t, false)
            menuHost.status = null
        }
    }

    private fun searchPress(r: FieldRun, i: Int) {
        val p = r.pick
        val ask = when (i) {
            0 -> TypedAsk(PICK_TITLE, p.title, true, "", "", 0, 1, NAME_MAX, { null }, { p.title = it }, reopen = true)
            1 -> TypedAsk(PICK_ARTIST, p.artist, true, "", "", 0, 0, NAME_MAX, { null }, { p.artist = it }, reopen = true)
            else -> {
                if (p.title.isNotEmpty()) pickResults(r)
                return
            }
        }
        fieldEntry(r, i)
        if (typed(ask) == null) fieldEnd()
    }

    private fun pickResults(r: FieldRun) {
        val p = r.pick
        p.drop()
        p.at = PickStep.Results
        p.hits = emptyList()
        p.line = LOADING
        p.focus = null
        val gen = p.gen
        stack.swapMenu(r.over) { t ->
            if (p.gen != gen) return@swapMenu
            resultsMenu(r, t)
            pickRound(r)
        }
    }

    private fun resultsMenu(r: FieldRun, t: Long) {
        val p = r.pick
        val menu = menuHost.menu
        menu.open(MenuForm.Sheet, PICK_RESULTS, p.hits.map(::hitLine), t, keys = p.hits.indices.map { "$it" })
        frameMenu(menu, env.box)
        fieldCells(r, menu)
        if (p.hits.isEmpty()) menu.status(p.line)
        menu.focus.set(maxOf(0, p.hits.indexOfFirst { it.key == p.focus }), p.hits.size, t, false)
        menuHost.status = if (p.hits.isEmpty() && p.line == NO_NETWORK) ({ pickRetry(r) }) else null
    }

    private fun pickShow(r: FieldRun) {
        val o = r.over ?: return
        if (stack.overlay !== o || o.closing) return
        val menu = menuHost.menu
        val first = menu.first
        val free = menu.freeView
        env.a.cancel()
        resultsMenu(r, now())
        menu.viewAt(first, free)
    }

    private fun pickRound(r: FieldRun) {
        val p = r.pick
        val s = p.search ?: return
        val gen = p.gen
        p.round = scope.launch(FailFast) {
            val word = try {
                s.search(p.title, p.artist).collect { f -> if (p.gen == gen) pickFind(r, f) }
                null
            } catch (e: Disconnected) {
                app.log("lyric search: ${e.message}")
                NOT_CONNECTED
            } catch (e: Busy) {
                app.log("lyric search: ${e.message}")
                CARD_GONE
            }
            if (word != null && p.gen == gen) pickSet(r, p.hits, word)
        }
    }

    private fun pickFind(r: FieldRun, f: LyricFind) {
        val line = when (f.round) {
            LyricRound.Loading -> LOADING
            LyricRound.Done -> NOTHING_FOUND
            LyricRound.Offline -> NO_NETWORK
        }
        pickSet(r, f.hits.filter { it.key !in r.pick.left }.take(RESULTS_MAX), line)
    }

    private fun pickSet(r: FieldRun, hits: List<LyricHit>, line: String) {
        val p = r.pick
        val same = hits.map { it.key } == p.hits.map { it.key } && (hits.isNotEmpty() || line == p.line)
        val row = menuHost.menu.focus.row
        val key = p.hits.getOrNull(row)?.key
        p.focus = when {
            key == null -> p.focus
            hits.any { it.key == key } -> key
            else -> hits.getOrNull(minOf(row, hits.lastIndex))?.key
        }
        p.hits = hits
        p.line = line
        if (!same) pickShow(r)
    }

    private fun pickStore(r: FieldRun, i: Int) {
        val p = r.pick
        val s = p.search ?: return
        val hit = p.hits.getOrNull(i) ?: return
        if (p.storing) return
        p.focus = hit.key
        p.cut()
        if (p.line == LOADING) p.line = NOTHING_FOUND
        p.storing = true
        val gen = p.gen
        p.store = scope.launch(FailFast) {
            val d = act("lyric pick", READ) { s.store(hit) }
            if (p.gen != gen) return@launch
            p.storing = false
            when (d) {
                LyricPicked.Done -> fieldEnd()
                LyricPicked.Empty -> {
                    p.left += hit.key
                    pickSet(r, p.hits.filter { it.key != hit.key }, p.line)
                }
                LyricPicked.Offline -> toast.show(now(), NO_NETWORK, np.shown.title)
                is LyricPicked.Toast -> toast.show(now(), d.line, np.shown.title)
                null -> Unit
            }
        }
    }

    private fun pickRetry(r: FieldRun) {
        val p = r.pick
        if (fieldRun !== r || p.at != PickStep.Results) return
        p.drop()
        p.line = LOADING
        pickShow(r)
        pickRound(r)
    }

    private fun pickBack(r: FieldRun) {
        val p = r.pick
        when (p.at) {
            PickStep.Results -> {
                p.drop()
                p.at = PickStep.Search
                searchMenu(r, SEARCH_ITEMS.lastIndex)
            }
            PickStep.Search -> stack.swapMenu(r.over) { t ->
                p.at = PickStep.None
                p.title = ""
                p.artist = ""
                val menu = menuHost.menu
                menu.open(MenuForm.Sheet, r.sheet.title, r.sheet.items, t)
                frameMenu(menu, env.box)
                fieldCells(r, menu)
                menu.focus.set(r.sheet.items.indexOf(SEARCH_LYRICS), r.sheet.items.size, t, false)
                menuHost.status = null
            }
            PickStep.None -> Unit
        }
    }

    @Composable
    fun ToastHost(hidden: Boolean) {
        val box = env.box
        val page = env.page
        val top = stack.top
        val npTop = top?.let(::isNp) == true
        val ring = top != null && !npTop && stack.phase == Phase.Rest && app.rescan(top) == null && rowsOf(top)?.editing == null
        val clip = Modifier.clipToBounds()
        ToastStrip(
            toast, box, env.now,
            { toastPlace(stack.overlay?.kind, stack.overlay?.closing == true, npTop) },
            toastSurface(box, box.navOn),
            modifier = if (hidden) clip.graphicsLayer { alpha = 0f } else clip,
            a = if (hidden || stack.overlay != null) null else env.a,
            layer = OVER,
            hole = if (ring) Edges(0, 0, px(Tok.backRingX + Tok.backRing, page.stdPpu), page.headerDrop + px(Tok.backRingY + Tok.backRing, page.stdPpu)) else null,
            onTap = { goNp() },
        )
    }

    @Composable
    private fun NpFollow() {
        val whole = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        SideEffect { np.lyrics.lightWhole(whole) }
        LaunchedEffect(np, stack) {
            snapshotFlow {
                val l = np.lyrics
                listOf(np.lyricsView, np.variant, np.shown.track, stack.phase, stack.top, stack.taken, np.revision, np.artFor, l.track, l.pending, l.revision, l.want, l.mode)
            }.collect { follow() }
        }
    }

    private fun follow() {
        val l = np.lyrics
        val shown = np.shown.track
        if (l.hand != null && l.hand != shown) l.hand = null
        if (!np.lyricsView || stack.phase != Phase.Rest || stack.top?.let(::isNp) != true || stack.taken) return
        if (!l.read(shown, np.variant)) return
        if (l.hand != null) return
        val t = now()
        if (l.fading(t) || np.touching()) return
        val target = l.target(shown, false)
        if (target == l.mode) return
        if (!target && np.artFor != shown) return
        l.toggle(t)
    }

    @Composable
    private fun NpStrip(ink: StatusInk) {
        val s = env.np
        val h = npHalves.holding(NpPart.Status)
        var at by remember { mutableLongStateOf(now()) }
        LaunchedEffect(np) {
            while (true) {
                withFrameMillis { at = it }
                if (!np.idleDone(at)) continue
                val seen = np.revision
                snapshotFlow { np.revision }.first { it != seen }
            }
        }
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) {
            npHalf(h) { statusRow(ink, env.accent, env.accentOff, npStatusAlpha(np, at)) }
        }
    }

    internal val volArea: Edges
        get() {
            val s = env.np
            val box = env.box
            val wide = s.widthPx < box.widthPx
            val x = npX + (if (wide) box.left - s.left else 0)
            val y1 = if (app.bottomBand) px(s.h - Tok.gesture_bottom, s.ppu) else s.heightPx
            return Edges(x, 0, x + (if (wide) box.widthPx else s.widthPx), y1)
        }

    internal fun volRects(t: Long): List<Pair<VolumeHud.Hit, Rect>> {
        val p = env.np.ppu
        val x = npX.toFloat()
        return hud.rectsAt(t).map { (part, u) -> part to Rect(x + u.left * p, u.top * p, x + u.right * p, u.bottom * p) }
    }

    internal fun volHit(o: Offset, t: Long): VolumeHud.Hit {
        val p = env.np.ppu
        return hud.hitAt(t, (o.x - npX) / p, o.y / p)
    }

    @Composable
    fun VolumeHost() {
        if (stack.overlay?.kind != OverKind.Volume) return
        val s = env.np
        val scale by rememberUpdatedState(s)
        var blocks by remember { mutableStateOf(true) }
        val rev = hud.revision
        LaunchedEffect(hud, rev) {
            while (true) {
                val t = withFrameMillis { it }
                if (seekHold.holds(Hold.Glyph) && !hud.holding) seekHold.endHold(Hold.Glyph, t)
                blocks = hud.visible(t) && !hud.closing(t)
                if (!blocks) break
                val d = hud.holdDue(t)
                if (d != 0 && !glyphHold(d, t)) hud.holdRefuse()
                val st = src?.player?.state?.value
                if (st != null && hud.lingering(t)) {
                    hud.seekCount(posOf(st))
                    continue
                }
                val w = hud.wakeAt(t) ?: return@LaunchedEffect
                delay((w - t).coerceAtLeast(0L))
            }
            stack.touch()
        }
        val solo = remember { Tap({}, {}, {}, solo = true) }
        val area = volArea
        val ox = area.x0 - env.npX
        val bw = area.w
        val dx by rememberUpdatedState(ox)
        Box(
            Modifier.offset { IntOffset(env.npX + ox, 0) }.pxSize(bw, s.heightPx).pointerInput(hud) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    fun u(o: Offset) = (o.x + dx) / scale.ppu to o.y / scale.ppu
                    hud.touch()
                    hud.setStep(volume.stepPct())
                    hud.bottomBand = app.bottomBand
                    val (x0, y0) = u(d.position)
                    if (hud.down(now(), x0, y0) == VolumeHud.Act.Pass) {
                        rowsLand()
                        stack.cut()
                        return@awaitEachGesture
                    }
                    plateTouched()
                    d.consume()
                    var ended = false
                    try {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val c = e.changes.firstOrNull { it.id == d.id } ?: break
                            if (c.isConsumed && !c.pressed) break
                            c.consume()
                            val (x, y) = u(c.position)
                            val pct = volume.stepPct()
                            hud.setStep(pct)
                            plateTouched()
                            if (!c.pressed) {
                                ended = true
                                val owned = hud.owns
                                volAct(hud.up(now(), x, y))
                                if (owned) env.a.lift(c.uptimeMillis)
                                break
                            }
                            val p = volume.percent()
                            if (p in volSets) hud.took(p)
                            val a = hud.move(now(), x, y, p, volPos())
                            plateLog?.invoke(PlateMove(PlateKind.Move, c.uptimeMillis, p, hud.number, hud.percent, hud.keep(), plateDrag(), volSets.size, stroke = d.uptimeMillis, y = y, act = a, step = pct, stride = hud.board.vol_slideStride.toDouble()))
                            volAct(a)
                        }
                    } finally {
                        if (!ended) {
                            hud.cancel(now())
                            seekHold.endHold(Hold.Glyph, now())
                        }
                    }
                }
            },
        ) {
            Box(Modifier.offset { IntOffset(-ox, 0) }) {
                VolumeLayer(hud, s, scrim = if (bw > s.widthPx) Edges(ox, 0, ox + bw, env.box.heightPx) else null, drawn = volDrawn)
                val strip = npStatusShown
                if (strip != null && npStripShown()) NpStrip(strip)
            }
            if (blocks) Box(Modifier.pxAt(Edges(0, 0, bw, px(s.h - Tok.gesture_bottom, s.ppu))).tapTarget(env.a, solo, OVER + 1, name = { VOLUME }, part = { o -> volumePart(if (hud.owns) hud.touchHit else volHit(o, now())) }))
        }
    }

    val saverShown: Boolean get() = saver.up || saver.zoom != null

    val sceneShown: Boolean get() = sceneNow.value

    val saverSoon: Boolean get() = saver.soon

    fun mvEntries(track: Long): LongArray? = saver.scenes?.takeIf { saver.words.track(it) == track }?.mv?.entries()

    internal val npCovered: Boolean get() = saver.full

    internal fun npStripShown(): Boolean = stack.top?.let(::isNp) == true && !saverShown

    private fun npPaint(drawTimes: Boolean = false, hides: () -> Boolean = { npHides }): NpPaint =
        NpPaint(npGeo, np, npHalves.zip(npHalfInks), { np.shownArt }, env.accent, hideFocus = hides, status = { npStatusShown }, accentOff = env.accentOff, drawTimes = drawTimes)

    private val saverNp: Boolean get() = stack.top?.let(::isNp) == true && !np.lyricsShown()

    fun saverKey(e: KeyPress): Boolean = !(app.padFocus && (padKeyOf(e.code) != null || padDead(e.code))) && saver.key(e, now(), stack.overlay?.kind == OverKind.Volume, saverNp)

    fun pad(e: KeyPress): Boolean {
        if (!app.padFocus) return false
        if (padKeyOf(e.code) == null) return padDead(e.code)
        return padRepeat?.key(e) ?: true
    }

    private fun padSend(p: PadPress) = stack.input(p.at) { padAct(p) }

    private fun padAct(p: PadPress) {
        if (p.kind == PadKind.Up || (p.kind == PadKind.Press && (p.key == PadKey.L2 || p.key == PadKey.R2))) padSeekEnd()
        if (p.canceled) return
        returning()?.let { r ->
            if (p.key == PadKey.Back && p.kind == PadKind.Press && !r.reopen) r.dropped = true
            return
        }
        val t = now()
        if (padMotion(p, t)) return
        if (padTyping(p)) return
        if (padSaver(p, t)) return
        if (p.key == PadKey.Back && stack.top == null && stack.overlay == null && stack.phase == Phase.Rest && app.homePad(p, t)) return
        if (p.key == PadKey.Back) return padBack()
        val o = stack.overlay
        if (o != null) return padOver(o, p, t)
        val top = stack.top
        if (top != null && isNp(top)) return padNp(p, t)
        if (p.key == PadKey.Start) {
            if (top == null && stack.phase == Phase.Rest) app.homePad(p, t)
            return goNp(knob = true)
        }
        if (top == null) {
            if (stack.phase == Phase.Rest) app.homePad(p, t)
            return
        }
        if (modelOf(top) == null) app.pagePad(top, p, t) else padPage(top, p, t)
    }

    private fun padMotion(p: PadPress, t: Long): Boolean {
        val k = p.key
        val pick = k == PadKey.Up || k == PadKey.Down || k == PadKey.Accept
        if (!p.replayed && p.at < stack.motionAt && (pick || k == PadKey.Back)) {
            padFade(t)
            return true
        }
        val c = stack.clock
        val turn = stack.turn
        if (k == PadKey.Back && turn != null && turn.popping && turn.from?.let(::isNp) == true) {
            stack.landAll(c)
            return false
        }
        val o = stack.overlay
        val moves = o != null && (o.closing || o.moving(c))
        if (o != null && o.bar && o.unprompted && !o.closing && pick && o.inRise(p.at)) {
            if (moves) stack.landAll(c)
            padFade(t)
            return true
        }
        if (!moves && stack.phase == Phase.Rest) return false
        if (k == PadKey.Back && stack.keyBack(popKind, ::keyRetargets)) return true
        stack.landAll(c)
        return false
    }

    private fun padTyping(p: PadPress): Boolean {
        val typing = entry?.takeIf { it.live && stack.overlay === it.over } != null ||
            (hubOf(stack.top)?.search ?: browseOf(stack.top)?.query)?.open == true
        return typing && p.key != PadKey.Back
    }

    private fun padFade(t: Long) {
        saver.wake(t, false)
    }

    private fun padNp(p: PadPress, t: Long) {
        val k = p.key
        if (k == PadKey.Start) {
            backPress?.invoke()
            return
        }
        if (stack.phase != Phase.Rest) return
        if (p.kind != PadKind.Press) {
            if (p.kind == PadKind.Hold || !p.rep) padSeek(if (k == PadKey.R2) 1 else -1, p.kind == PadKind.Hold, p.rep, t)
            return
        }
        when (k) {
            PadKey.Up, PadKey.Down, PadKey.Left, PadKey.Right, PadKey.Accept -> np.pad(k, t).takeIf { it != NpAct.None }?.let(::npTap)
            PadKey.Context -> npToggle("pad toggle")
            PadKey.Y -> {
                val l = np.lyrics
                if (np.lyricsView && (!np.variant || l.phoneLyrics) && (l.any(np.shown.track, np.variant) || l.on(np.variant) || (np.variant && np.markAt(t)))) lyricsToggle() else openQueue()
            }
            PadKey.Select -> openQueue()
            PadKey.L1, PadKey.R1 -> skipBy(if (k == PadKey.R1) 1 else -1, src)
            else -> Unit
        }
    }

    private fun padSeek(dir: Int, hold: Boolean, rep: Boolean, t: Long) {
        val s = src ?: return
        val st = s.player.state.value
        val track = st.track ?: return
        if (np.variant || !s.library.state.value.queueOk() || st.queueSize == 0) return
        val from = if (hold && rep && padSeekTrack == track) padSeekPos else posOf(st)
        val dur = st.durationMs
        if (dir > 0 && dur <= 0) return
        if (hold) np.touched(t)
        val step = if (hold) Tok.seekTickStepMs.toLong() else Tok.seekStepMs.toLong()
        var to = maxOf(0L, from + dir * step)
        if (dir > 0) to = maxOf(from, minOf(dur - Tok.seekEndMarginMs.toLong(), to))
        if (to != from) {
            if (hold) {
                padSeeking = true
                np.keySeek(dir, to, dur)
            }
            seekTo(to, s)
        }
        padSeekTrack = track
        padSeekPos = to
    }

    private fun padSeekEnd() {
        padSeekTrack = null
        if (!padSeeking) return
        padSeeking = false
        np.keySeek(0, 0L, 0L)
    }

    private fun padSaver(p: PadPress, t: Long): Boolean {
        val r = saver
        if (p.kind == PadKind.Press && !p.rep) r.wakeLand()
        if (!r.up || r.hiding || stack.overlay != null) return false
        when (p.key) {
            PadKey.Back -> backPress?.invoke()
            PadKey.Up, PadKey.Down -> padFade(t)
            PadKey.Accept -> if (!r.session) r.wake(t, saverNp)
            else -> if (r.session) mvEnd(t) else r.wake(t, saverNp)
        }
        return true
    }

    private fun padBack() {
        val h = hubOf(stack.top)
        val held = (h?.colPick ?: -1) >= 0 || colFireAt != null
        h?.colPick = -1
        colFireAt = null
        if (held) return
        if (stack.top == null && stack.overlay == null && stack.phase == Phase.Rest && !app.homeFront()) return
        backPress?.invoke()
    }

    private fun padOver(o: Overlay, p: PadPress, t: Long) {
        if (p.kind != PadKind.Press) return
        val k = p.key
        val d = if (k == PadKey.Down) 1 else -1
        val f = fieldRun?.takeIf { it.over === o && it.sheet.hud.shown }
        val r = entry?.takeIf { it.over === o }
        when {
            o === jump -> if (!o.closing) padJump(k, t)
            o === volumeOverlay -> when (k) {
                PadKey.Up, PadKey.Down -> volPress(-d)
                PadKey.Accept -> stack.close()
                else -> Unit
            }
            range?.first === o || f != null -> if (!o.closing && !(f?.sheet?.hud ?: rangeHud).hiding) when (k) {
                PadKey.Up, PadKey.Down -> hudFine(f, -d)
                PadKey.Left, PadKey.Right -> fieldKey(if (k == PadKey.Right) 1 else -1)
                PadKey.Accept -> if (f != null) fieldTap(f, AdjustHit.Exit) else rangeSource.tap(AdjustHit.Exit)
                else -> Unit
            }
            r != null -> if (r.asking) padMenu(r.menu, k, t) { entryPick(it) }
            menuOvers.any { it === o } -> if (!o.closing) {
                val was = menuHost.menu.focus.row
                padMenu(menuHost.menu, k, t) { i -> keyOpen { menuPick(o, i) } }
                if (menuHost.menu.focus.row != was) previewStep(o)
            }
        }
    }

    private fun hudFine(f: FieldRun?, d: Int) {
        val a = range?.second
        val hit = if (d > 0) AdjustHit.Up0 else AdjustHit.Down0
        when {
            f != null -> fieldTap(f, hit)
            a is RangeAdjust -> a.fine(d)
            a != null -> a.tap(hit)
        }
    }

    private fun previewStep(o: Overlay) {
        val p = previews.firstOrNull { it.over === o } ?: return
        if (!p.m.holds(p.row.key)) return
        val v = rowValue(p.row, menuHost.menu.focus.row) ?: return
        p.moved = true
        previewSet(p, v)
    }

    private fun padMenu(m: Menu, k: PadKey, t: Long, pick: (Int) -> Unit) {
        when (k) {
            PadKey.Up, PadKey.Down -> m.step(if (k == PadKey.Down) 1 else -1, t, key = true)
            PadKey.Accept -> if (!m.reveal() && !m.readOnly && m.focus.row >= m.lead) pick(m.focus.row)
            else -> Unit
        }
    }

    private fun padJump(k: PadKey, t: Long) {
        val g = jumpGrid() ?: return
        when (k) {
            PadKey.Up, PadKey.Down -> g.step(if (k == PadKey.Down) g.jump.cols else -g.jump.cols, t)
            PadKey.Left, PadKey.Right -> g.step(if (k == PadKey.Right) 1 else -1, t)
            PadKey.Accept -> when (g.focus) {
                Jump.SEARCH -> openSearch(jumpOwner)
                Jump.EXIT -> stack.close()
                else -> jumpPick(g.focus)
            }
            else -> Unit
        }
    }

    private fun padPage(top: S, p: PadPress, t: Long) {
        if (stack.phase != Phase.Rest) return
        val pm = modelOf(top) ?: return
        if (p.key != PadKey.Context) types.pivot(pm)?.let { (pg, chrome) -> pivotDrop(pg, chrome, t) }
        when (p.key) {
            PadKey.Context -> padTarget(pm)?.let(::openMusic)
            PadKey.L2, PadKey.R2 -> if (p.kind == PadKind.Press) padPageBy(pm, if (p.key == PadKey.R2) 1 else -1, t)
            PadKey.Select -> padSelect(top, pm)
            PadKey.Y -> padAdd(pm)
            PadKey.Up, PadKey.Down, PadKey.Left, PadKey.Right, PadKey.Accept -> padMove(pm, p.key, t)
            PadKey.L1, PadKey.R1 -> padPivot(pm, if (p.key == PadKey.R1) 1 else -1, t)
            else -> Unit
        }
    }

    private fun padPivot(pm: PageModel, d: Int, t: Long) {
        if (volDue) return
        val (pg, chrome) = types.pivot(pm) ?: return
        if (!pg.canSwitch(d)) return
        pivotLand(pg, chrome, t)
        pivotSwitch(pg, chrome, pg.step(d), t)
    }

    internal fun keyOpen(act: () -> Unit) {
        val was = keyKnob
        keyKnob = true
        try {
            act()
        } finally {
            keyKnob = was
        }
    }

    private fun padTarget(pm: PageModel): SheetTarget? = when (pm) {
        is HubModel -> pm.target(pm.pivot, pm.pane.focus.row, pm.pane.col)
        is AlbumModel -> if (pm.onRings) pm.albumTarget() else pm.target(pm.focus.row)
        is ArtistModel -> if (pm.onRings) pm.ringTarget(pm.ring) else pm.target(pm.pivot, pm.pane.focus.row)
        is AlbumColModel -> pm.target(pm.focus.row)
        is QueueModel -> pm.target(pm.pane.focus.row)
        is PlaylistsModel -> pm.target(pm.pane.focus.row)
        is ListViewModel -> pm.target(pm.pane.focus.row)
        is HistoryModel -> pm.target(pm.pane.focus.row)
        else -> null
    }

    private fun padAdd(pm: PageModel) {
        when {
            pm is AlbumModel && pm.albumTarget() != null -> albumAdd(pm)
            pm is ArtistModel && pm.onRings -> keyOpen { artistRing(pm, RING_SHUFFLE) }
            else -> padTarget(pm)?.takeIf { ADD in sheetItems(it, false) }?.let { ringAdd("pad add", it) }
        }
    }

    private fun padSelect(top: S, pm: PageModel) {
        val e = entryOf(top) ?: return
        when (pm) {
            is AlbumModel, is ArtistModel -> if (src != null) pushQueue()
            is HubModel -> if (pm.avail().any { it }) types.hub.openJump(pm, e, pm.focusSection(), this)
            is AlbumColModel -> if (pm.avail().any { it }) types.albumCol.openJump(pm, e, pm.map?.sectionAt(pm.focus.row, 0, pm.sections ?: ByteArray(0)) ?: -1, this)
            else -> Unit
        }
    }

    private fun padPageBy(pm: PageModel, d: Int, t: Long) {
        when (pm) {
            is HubModel -> {
                val pn = pm.pane
                val map = pn.map?.takeIf { it.count > 0 } ?: return
                val l = pm.lists.getOrNull(pm.pivot) ?: return
                if (!pm.grid(pm.pivot)) {
                    keyPage(d, pn.focus, l, map.count, t, pn.press)?.let(pm::aimTo)
                } else {
                    val aim = keyPage(d, pn.focus, l, map.count, t)
                    pn.col = minOf(pn.col, maxOf(0, map.cells(pn.focus.row) - 1))
                    pn.press.focus(pn.item(pn.focus.row, pn.col), true, t)
                    aim?.let(pm::aimTo)
                }
            }
            is AlbumModel -> pm.lists.firstOrNull()?.let { l -> keyPage(d, pm.focus, l, pm.count, t, pm.press, pm.geo?.rings ?: true) }?.let(pm::aimTo)
            is ArtistModel -> if (!pm.onRings) {
                val pn = pm.pane
                pm.lists.getOrNull(pm.pivot)?.let { l -> keyPage(d, pn.focus, l, pn.count, t, pn.press) }?.let(pn::aimTo)
            }
            is AlbumColModel -> pm.lists.firstOrNull()?.let { l -> keyPage(d, pm.focus, l, pm.count, t, pm.press) }?.let(pm::aimTo)
            else -> padPane(pm)?.let { (pn, n) -> pn.lists.firstOrNull()?.let { l -> keyPage(d, pn.focus, l, n, t, pn.press) }?.let(pn::aimTo) }
        }
        padPoke(pm)
    }

    private fun padPoke(pm: PageModel) {
        when (pm) {
            is PivotPage -> pm.poke()
            is AlbumModel -> pm.poke()
            is AlbumColModel -> pm.poke()
            else -> padPane(pm)?.first?.poke()
        }
    }

    private fun padPane(pm: PageModel): Pair<ListPane, Int>? = when (pm) {
        is QueueModel -> pm.pane to pm.rowsShown
        is PlaylistsModel -> pm.pane to pm.size
        is ListViewModel -> pm.pane to pm.total
        is HistoryModel -> pm.pane to pm.count(pm.pivot)
        else -> null
    }

    private fun padMove(pm: PageModel, k: PadKey, t: Long) {
        val d = if (k == PadKey.Down || k == PadKey.Right) 1 else -1
        val vert = k == PadKey.Up || k == PadKey.Down
        if ((vert || k == PadKey.Accept) && (pm is HistoryModel || pm is RowsPage<*>)) types.pivot(pm)?.let { (pg, chrome) -> pivotLand(pg, chrome, t) }
        when (pm) {
            is HubModel -> padHub(pm, k, d, vert, t)
            is AlbumModel -> padAlbum(pm, k, t)
            is ArtistModel -> padArtist(pm, k, d, vert, t)
            is AlbumColModel -> when {
                k == PadKey.Accept -> pm.keyTap?.invoke(pm.focus.row)
                vert -> pm.lists.firstOrNull()?.let { l -> keyStep(d, pm.focus, l, pm.count, t, pm.press) }?.let(pm::aimTo)
            }
            is SettingsModel -> when {
                k == PadKey.Accept -> pm.focused()?.let { row -> if (settingsLive(pm)) settingsTap(pm, row) }
                vert -> pm.keyStep(d, t)
            }
            is EqModel -> when {
                k == PadKey.Accept -> pm.focused()?.let { line -> if (eqLive(pm)) eqTap(pm, line) }
                vert -> pm.keyStep(d, t)
            }
            else -> {
                val (pn, n) = padPane(pm) ?: return
                when {
                    k == PadKey.Accept -> if (n > 0) keyOpen { (pm.keyTap ?: pn.keyTap)?.invoke(pn.focus.row) }
                    vert -> pn.lists.firstOrNull()?.let { l -> keyStep(d, pn.focus, l, n, t, pn.press) }?.let(pn::aimTo)
                }
            }
        }
        padPoke(pm)
    }

    private fun hubLive(h: HubModel, map: HubMap, t: Long): Boolean =
        !h.motion.active(t) && !h.carded && !h.scanOn && map.count > 0

    private fun hubCol(pn: HubPane, map: HubMap, by: Int): Boolean {
        val c = (pn.col + by).coerceIn(0, maxOf(0, map.cells(pn.focus.row) - 1))
        if (c == pn.col) return false
        pn.col = c
        return true
    }

    private fun hubOffLetter(pn: HubPane, map: HubMap, d: Int) {
        if (map.isLetter(pn.focus.row, pn.col) && !hubCol(pn, map, d)) hubCol(pn, map, -d)
    }

    private fun padHub(h: HubModel, k: PadKey, d: Int, vert: Boolean, t: Long) {
        val pn = h.pane
        val map = pn.map ?: return
        if (!hubLive(h, map, t)) return
        if (k == PadKey.Accept) {
            keyOpen { h.keyTap?.invoke(pn.focus.row) }
            return
        }
        val l = h.lists.getOrNull(h.pivot) ?: return
        if (!h.grid(h.pivot)) {
            if (!vert) return
            var aim = keyStep(d, pn.focus, l, map.count, t, pn.press) { map.isLetter(it) }
            if (map.count > 1 && h.onLabel(h.pivot, pn.focus.row)) {
                pn.setFocus(1, 0, t, false)
                pn.press.focus(pn.focus.row, true, t)
                aim = keyInto(0, l)
            }
            aim?.let(h::aimTo)
            return
        }
        val moved = if (vert) {
            val r = (pn.focus.row + d).coerceIn(0, map.count - 1)
            val go = r != pn.focus.row
            if (go) pn.setFocus(r, pn.col, t, true)
            go
        } else {
            hubCol(pn, map, d)
        }
        if (!moved) return
        hubOffLetter(pn, map, if (vert) 1 else d)
        pn.press.focus(pn.item(pn.focus.row, pn.col), true, t)
        keyInto(pn.focus.row, l)?.let(h::aimTo)
    }

    private fun padAlbum(a: AlbumModel, k: PadKey, t: Long) {
        val n = a.count
        val l = a.lists.firstOrNull() ?: return
        val docks = a.geo?.rings ?: true
        fun top() {
            a.focus.set(0, n, t, false)
            if (a.scrollTarget == 0) return
            l.freeze()
            a.aimTo(0)
        }
        when (k) {
            PadKey.Accept -> keyOpen { if (a.onRings) a.keyRing?.invoke(a.ring) else if (n > 0) a.keyTap?.invoke(a.focus.row) }
            PadKey.Down -> when {
                a.onRings && a.ring < a.ringCount - 1 -> {
                    a.ring++
                    top()
                }
                a.onRings -> {
                    a.onRings = false
                    if (n > 0) {
                        a.focus.set(0, n, t, false)
                        keyInto(0, l, docks)?.let(a::aimTo)
                    }
                }
                else -> keyStep(1, a.focus, l, n, t, a.press, docks)?.let(a::aimTo)
            }
            PadKey.Up -> when {
                !a.onRings && docks && a.focus.row == 0 -> {
                    a.onRings = true
                    a.ring = a.ringCount - 1
                    top()
                }
                !a.onRings -> keyStep(-1, a.focus, l, n, t, a.press, docks)?.let(a::aimTo)
                a.ring > 0 -> {
                    a.ring--
                    top()
                }
            }
            else -> Unit
        }
    }

    private fun padArtist(ar: ArtistModel, k: PadKey, d: Int, vert: Boolean, t: Long) {
        if (ar.motion.active(t)) return
        val pn = ar.pane
        when {
            k == PadKey.Accept -> keyOpen { if (ar.onRings) ar.keyRing?.invoke(ar.ring) else if (pn.count > 0) ar.keyTap?.invoke(pn.focus.row) }
            ar.onRings && !vert -> ar.ring = (ar.ring + d).coerceIn(0, RINGS - 1)
            ar.onRings && k == PadKey.Down && pn.count > 0 -> {
                ar.onRings = false
                ar.lists.getOrNull(ar.pivot)?.let { l -> keyInto(pn.focus.row, l) }?.let(pn::aimTo)
            }
            !ar.onRings && k == PadKey.Up && pn.focus.row == 0 -> ar.onRings = true
            !ar.onRings && vert -> ar.lists.getOrNull(ar.pivot)?.let { l -> keyStep(d, pn.focus, l, pn.count, t, pn.press) }?.let(pn::aimTo)
        }
    }

    fun saverLand() {
        if (!saver.session) saver.land(now())
    }

    fun mvDrop() {
        mvDropped = true
        if (!saver.session) return
        saver.session = false
        saver.land(now())
    }

    fun takeOther(other: Boolean) {
        val l = np.lyrics
        val mv = other && mvOffered
        if (other && l.wanted(true)) app.lyricsModeChanged(true)
        l.other = mv
        l.carry = mv
    }

    val lyricsOther: Boolean get() = np.lyrics.other

    val keepScreenOn: Boolean
        get() {
            val g = saver.gate?.value ?: return false
            return (idle != null || saver.session) && keeps(g, saver.playing, stack.top?.let(::isNp) == true)
        }

    private fun saverArmed(c: IdleClock, g: SaverGate?): Boolean =
        g != null && saver.scenes != null && !saver.up && !c.away && !c.held && gateArms(g) && saver.playing && stack.phase == Phase.Rest &&
            !stack.taken && stack.top?.let(::isNp) == true && !np.lyricsShown() && seekHold.dir == 0 && !mvUp(now())

    private fun lyricsHold(): Boolean = stack.top?.let(::isNp) == true && (np.lyricsShown() || saver.session) && saver.playing

    private fun mvUp(t: Long): Boolean {
        val l = np.lyrics
        val f = l.form(np.shown.track, np.variant)
        val over = stack.overlay?.kind
        return (f == LyricsForm.Mv || f == LyricsForm.Zune) && stack.phase == Phase.Rest && stack.top?.let(::isNp) == true &&
            !stack.taken && !np.variant && !l.fading(t) && !np.variantFading(t) && (over == null || over == OverKind.Volume) &&
            fieldRun == null && !saver.hiding && saver.zoom == null
    }

    private fun mvAhead(): Boolean {
        val l = np.lyrics
        return l.style == LyricsStyle.Mv && l.offered && npSettledOrEntering() && !np.variant && l.timed(np.shown.track, false) && !l.mode &&
            (!saver.up || saver.hiding || saver.session) && !saver.soon
    }

    private fun npSettledOrEntering(): Boolean {
        val t = stack.turn ?: return stack.top?.let(::isNp) == true
        return t.to?.let(::isNp) == true && t.from?.let(::isNp) != true
    }

    private fun mvDue(): Boolean {
        val l = np.lyrics
        return saver.session && l.styleNow() == LyricsStyle.Mv && l.lyricsOn() && !np.variant && l.timed(np.shown.track, false)
    }

    private fun mvKnown(): Boolean {
        val l = np.lyrics
        return !saver.session || l.styleNow() != LyricsStyle.Mv || np.variant || (l.track == np.shown.track && !l.pending)
    }

    private fun mvEnd(t: Long) {
        syncMode(false)
        if (saver.session && saver.up && !saver.hiding) saver.wake(t, saverNp)
        saver.session = false
    }

    private fun mvTimed(t: Long): Boolean = np.lyrics.fading(t) || np.variantFading(t) || saver.hiding || saver.zoom != null

    private fun mvInputs(on: Boolean): List<Any?> {
        val l = np.lyrics
        return listOf(
            on, l.want, l.quiet, l.other, l.style, l.noSynced, l.offered, l.mode, l.revision, np.shown.track, np.variant, stack.phase, stack.top,
            stack.taken, stack.overlay, fieldRun, saver.up, saver.hiding, saver.zoom, saver.session,
        )
    }

    private fun mvFollow(t: Long, on: Boolean) {
        val l = np.lyrics
        val r = saver
        val e = r.scenes ?: return
        if (l.other && !l.lyricsOn()) l.other = false
        val shown = r.up && !r.hiding
        if (r.session && !shown) r.session = false
        if (!np.variant && (l.track != np.shown.track || l.pending)) return
        val up = mvUp(t)
        if (up && shown) {
            r.session = true
        } else if (up && on && !e.visible(t)) {
            r.session = true
            val due = mvDue()
            r.mvDue = due
            r.words.feed(e, np, r.gate?.value?.lyricsScene == true, due, mvKnown(), t)
            if (due) toast.hideTrack()
            val staged = Tok.motion_saverFadeForm == "staged" && !backdrop.fading(t) && l.dim(t) == 0L && !np.variantFading(t) && !due
            if (e.mvOnly) r.show(t, t, false, false) else r.showAt(t, t, staged, backdrop, saverPhoto(), r.gate?.value?.blur == true)
        } else if (!up && r.session) {
            if (l.target(np.shown.track, np.variant) && !l.mode) l.open(np.shown.track, np.variant)
            r.session = false
            r.wake(t, false)
        }
    }

    @Composable
    private fun MvPieces(r: SaverRun, p: SaverParts, mvOnly: Boolean) {
        val e = p.e
        val l = np.lyrics
        LaunchedEffect(l, mvOnly) {
            snapshotFlow { Triple(lyricsStyle, if (mvOnly) NoSynced.Text else noSynced, mvOffered) }.collect { (st, ns, on) ->
                l.style = st
                l.noSynced = ns
                l.offered = on
            }
        }
        val b = LocalBleed.current
        val box = env.box
        val sp = split
        val s = env.np
        val g = saverGrow
        val f = remember(b, g, box, sp, s) { mvFrame(b, g, box, sp, s) }
        val work = np.workContext
        val worker = remember(work) {
            val d = work[ContinuationInterceptor] ?: scope.coroutineContext[ContinuationInterceptor]
            val one = ((d as? CoroutineDispatcher) ?: Dispatchers.Default).limitedParallelism(1)
            Worker { run -> scope.launch(work + one) { run() } }
        }
        val m = remember(f, p.text, worker) { SaverMv(f, p.text, worker) }
        SaverMvGroundFeed(e, f.w, f.h, src, { !mvDropped && mvAhead() }, { !mvDropped && r.mvDue }, { r.up }, { np.shown.track }, { np.shown.art }, { np.lyrics.pending && np.lyrics.track == np.shown.track }, { np.state.starts }, app::log)
        DisposableEffect(m) {
            onDispose { m.drop() }
        }
        DisposableEffect(e, m) {
            if (r.session || e.mvOn) r.land(now())
            m.pos = SaverPositionAt { t -> saverPositionAt(np, t, ::npNanosAt) }
            m.running = { r.playing }
            m.log = { app.log(it) }
            e.mv = m
            e.mvOnly = mvOnly
            r.onEnd = ::mvEnd
            np.mvHost = true
            onDispose {
                if (e.mv === m) e.mv = null
                r.onEnd = {}
                np.mvHost = false
            }
        }
        val on = rememberUpdatedState(Screens.host.resumed())
        Screens.host.WhenStarted { mvDropped = false }
        LaunchedEffect(e) {
            while (true) {
                val shows = on.value && idle?.away != true
                val seen = mvInputs(shows)
                mvFollow(now(), shows)
                if (mvTimed(now())) withFrameMillis { } else snapshotFlow { mvInputs(on.value && idle?.away != true) }.first { it != seen }
            }
        }
        Kit.host.Back(r.session && r.up && !r.hiding && stack.overlay?.kind != OverKind.Volume) {
            idle?.stamp(now())
            mvEnd(now())
            stack.backed()
        }
    }

    @Composable
    private fun Modifier.windowBox(): Modifier {
        val win = LocalWindowInfo.current.containerSize
        val b = LocalBleed.current
        return layout { m, c ->
            val p = m.measure(Constraints.fixed(win.width, win.height))
            layout(c.constrainWidth(p.width), c.constrainHeight(p.height)) { p.placeWithLayer(-b.left, -b.top) }
        }
    }

    private fun columnCut(place: Bleed, winW: Int, winH: Int): Rect {
        val x = -place.left - env.npX
        val right = env.box.left + env.box.widthPx - env.np.left - env.np.widthPx
        return Rect(if (env.npX != 0) 0f else x.toFloat(), -place.top.toFloat(), if (right != 0) env.np.widthPx.toFloat() else (x + winW).toFloat(), (winH - place.top).toFloat())
    }

    @Composable
    private fun MvCanvas(r: SaverRun, e: SaverScenes, modifier: Modifier) {
        val box = Modifier.windowBox()
        Canvas(
            box.graphicsLayer { alpha = if (e.mvOn) e.progress(r.tick) else if (r.zoom != null && e.mvResting) 1f else 0f }.then(modifier),
        ) {
            val t = r.tick
            val m = e.mv ?: return@Canvas
            val f = m.frame
            if (r.zoom != null && m.resting) {
                drawRect(Ink.bg)
                clipRect(f.x.toFloat(), f.y.toFloat(), (f.x + f.w).toFloat(), (f.y + f.h).toFloat()) { saverMvRest(m, t) }
                return@Canvas
            }
            if (!e.mvOn) return@Canvas
            drawRect(Ink.bg)
            clipRect(f.x.toFloat(), f.y.toFloat(), (f.x + f.w).toFloat(), (f.y + f.h).toFloat()) { saverMvGround(m, t, e.progress(t)) }
        }
        Canvas(box.then(modifier)) {
            val t = r.tick
            val m = e.mv ?: return@Canvas
            if (!e.mvOn || (r.zoom != null && m.resting)) return@Canvas
            val f = m.frame
            clipRect(f.x.toFloat(), f.y.toFloat(), (f.x + f.w).toFloat(), (f.y + f.h).toFloat()) { saverMv(m, t, e.progress(t)) }
        }
    }

    @Composable
    fun MvHost(gate: State<SaverGate>) {
        val r = saver
        SideEffect { r.gate = gate }
        val s = env.np
        val parts = rememberSaverParts(r, s, env.fonts, np.workContext, scope, np, ::saverPhoto, ::now, { d -> skipBy(d, src) }, { d, held -> seekKey(d, held) })
        val e = parts.e
        SaverTrackFeeds(r, parts, gate, np, ::now, ::mvDue, ::mvKnown)
        MvPieces(r, parts, true)
        Screens.host.KeepAwake(keepScreenOn)
        LaunchedEffect(this) {
            snapshotFlow { r.zoom != null && !(stack.phase == Phase.Rest && stack.top?.let(::isNp) == true) }.collect { if (it) r.wakeLand() }
        }
        if (!saverShown) return
        val rate = Screens.host.frameRate(SAVER_HZ)
        LaunchedEffect(e) {
            while (true) {
                if (stack.overlay?.kind == OverKind.Volume) snapshotFlow { stack.overlay?.kind != OverKind.Volume }.first { it }
                val t = withFrameMillis { now() }
                val z = r.zoom
                if (z != null) {
                    r.tick = t
                    if (t >= z.end()) {
                        r.wakeLand()
                        break
                    }
                    continue
                }
                r.tick = t
                e.step(t)
                if (!e.visible(t)) {
                    r.faded()
                    break
                }
                r.full = !r.hiding && e.progress(t) >= 1f
            }
        }
        val paint = remember(npGeo, npHalves, npHalfInks, env.accent, env.accentOff) { npPaint(true) { false } }
        val bands = rememberGraphicsLayer()
        DisposableEffect(paint) { onDispose { paint.dropBands() } }
        LaunchedEffect(paint) {
            snapshotFlow { r.zoom }.collect { if (it == null) paint.dropBands() }
        }
        MvCanvas(r, e, modifier = rate)
        val win = LocalWindowInfo.current.containerSize
        val place = LocalBleed.current
        val cut = remember(place, win, env) { columnCut(place, win.width, win.height) }
        Canvas(rate.offset { IntOffset(env.npX, 0) }.pxSize(s.widthPx, s.heightPx)) {
            val z = r.zoom ?: return@Canvas
            clipRect(cut.left, cut.top, cut.right, cut.bottom) { wakeOps(paint, z, r.tick, bands) }
        }
    }

    private fun saverInputs(c: IdleClock): List<Any?> = listOf(
        saver.up, c.away, c.held, c.returned, saver.gate?.value, saver.playing, stack.phase, stack.taken, stack.top,
        np.lyricsShown(), seekHold.dir, saver.scenes,
        if (saver.soon) c.leadStamps else null,
    )

    internal fun saverPhoto(): NpPicture? = backdrop.shown?.takeIf { !it.whole }

    private fun saverPageZoom(): Float {
        val e = saver.scenes
        if (e == null || !saver.up || saver.hiding || saver.t16At >= 0 || saver.zoom != null || !env.np.board.mipPan || e.progress(saver.tick) >= 1f) return 1f
        return fxU(t16Scale(saver.tick - e.shownAt))
    }

    private suspend fun saverArm(c: IdleClock) {
        var late = -1L
        try {
            while (true) {
                val g = saver.gate?.value
                if (!saverArmed(c, g) || g == null) {
                    late = -1
                    c.leading = false
                    saver.soon = false
                    saver.groundSoon = false
                    snapshotFlow { saverArmed(c, saver.gate?.value) }.first { it }
                    continue
                }
                val d0 = saverDue(c.last, c.returned)
                if (late <= d0) late = -1
                val due = if (late >= 0) late else d0
                val t = now()
                if (offRefuses(g, c.last, due, keepScreenOn)) {
                    late = -1
                    c.leading = false
                    saver.soon = false
                    saver.groundSoon = false
                    snapshotFlow { saverInputs(c) }.drop(1).first()
                    continue
                }
                val from = saver.lay?.aheadFrom(due) ?: due
                if (t >= due && late < 0 && !saver.soon && from < due && saverGrow != grow && !offRefuses(g, c.last, t + due - from, keepScreenOn)) {
                    late = t + due - from
                    continue
                }
                val soonAt = due - GROUND_LEAD_MS
                if (t < due) {
                    saver.soon = t >= from
                    c.leading = saver.soon
                    saver.groundSoon = t >= soonAt
                    if (t >= from) saver.lay?.ahead(t, due)
                    if (t >= soonAt) saverGround(saver, env.np, np.workContext, true, grow, innerOf(saverGrow, grow))
                    val p = saverPhoto()
                    val lead = if (env.np.board.saverGroundCut || (g.blur && p != null && saver.store?.of(p) == null)) soonAt else due
                    val at = if (t < from) from else due
                    withTimeoutOrNull((if (t < lead) minOf(at, lead) else at) - t) { snapshotFlow { saverInputs(c) }.drop(1).first() }
                    continue
                }
                late = -1
                c.leading = false
                saver.showAt(t, due, Tok.motion_saverFadeForm == "staged" && !backdrop.fading(t) && np.lyrics.dim(t) == 0L && !np.variantFading(t), backdrop, saverPhoto(), g.blur)
                snapshotFlow { saver.up }.first { !it }
            }
        } finally {
            c.leading = false
            saver.soon = false
            saver.groundSoon = false
        }
    }

    @Composable
    fun SaverHost(gate: State<SaverGate>) {
        val r = saver
        SideEffect { r.gate = gate }
        val s = env.np
        val parts = rememberSaverParts(r, s, env.fonts, np.workContext, scope, np, ::saverPhoto, ::now, { d -> skipBy(d, src) }, { d, held -> seekKey(d, held) }, grow = saverGrow)
        val e = parts.e
        val ground = parts.ground
        SideEffect {
            ground.cover = saverCover::of
            ground.behind = { saverCover.behind }
        }
        val phone by app.phone.collectAsState()
        val d = remember(saverGrow, grow) { innerOf(saverGrow, grow) }
        SaverFeeds(r, parts, gate, np, backdrop, src, phone?.track?.art, s, app::log, ::now, ::mvDue, ::mvKnown, grow, d)
        MvPieces(r, parts, false)
        LaunchedEffect(this) {
            snapshotFlow { Triple(stack.phase == Phase.Rest && stack.top?.let(::isNp) == true, stack.overlay?.kind, r.up) }.collect { (on, kind, up) ->
                if (up && !r.session && (!on || (kind != null && kind != OverKind.Volume))) r.land(now())
            }
        }
        LaunchedEffect(this) {
            snapshotFlow { r.up && !r.hiding && !r.session && !gateArms(gate.value) }.collect { if (it) r.wake(now(), false) }
        }
        LaunchedEffect(this) {
            snapshotFlow { r.zoom != null && !(stack.phase == Phase.Rest && stack.top?.let(::isNp) == true) }.collect { if (it) r.wakeLand() }
        }
        LaunchedEffect(this, idle) {
            val c = idle ?: return@LaunchedEffect
            saverArm(c)
        }
        LaunchedEffect(this) {
            snapshotFlow { saverCover.behind }.drop(1).collect { r.poke() }
        }
        Screens.host.KeepAwake(keepScreenOn)
        Kit.host.Back(r.up && !r.hiding && !r.session && stack.overlay?.kind != OverKind.Volume) {
            idle?.stamp(now())
            r.wake(now(), saverNp)
            stack.backed()
        }
        if (!saverShown) return
        val rate = Screens.host.frameRate(SAVER_HZ)
        LaunchedEffect(e) {
            val current = { p: NpPicture -> if (p.whole) np.artFor == np.shown.track && npCoverShown === np.artId else app.backdropCurrent(np.shown.track, p) }
            while (true) {
                if (idle?.away == true || stack.overlay?.kind == OverKind.Volume) snapshotFlow { idle?.away != true && stack.overlay?.kind != OverKind.Volume }.first { it }
                val t = withFrameMillis { now() }
                val z = r.zoom
                if (z != null) {
                    r.tick = t
                    if (t >= z.end()) {
                        r.wakeLand()
                        break
                    }
                    continue
                }
                if (e.mvOn) {
                    r.tick = t
                    e.step(t)
                    if (!e.visible(t)) {
                        r.faded()
                        break
                    }
                    r.full = !r.hiding && e.progress(t) >= 1f
                    continue
                }
                parts.frame(r, t, backdrop, saverPhoto(), gate.value.blur, r.t16At >= 0 && e.progress(t) < 1f, np.artFor == np.shown.track, current)
                if (r.t16At >= 0 && t - r.t16At >= Tok.motion_saverFade.toLong()) r.t16At = -1
                if (!parts.settle(r, t, r.t16At >= 0)) break
            }
        }
        val b = backdrop
        val paint = remember(npGeo, npHalves, npHalfInks, env.accent, env.accentOff) { npPaint(true) { false } }
        val bands = rememberGraphicsLayer()
        DisposableEffect(paint) { onDispose { paint.dropBands() } }
        LaunchedEffect(paint) {
            snapshotFlow { r.zoom }.collect { if (it == null) paint.dropBands() }
        }
        MvCanvas(r, e, modifier = rate)
        val g = saverGrow
        val win = LocalWindowInfo.current.containerSize
        val place = LocalBleed.current
        val cut = remember(place, win, env) { columnCut(place, win.width, win.height) }
        Canvas(
            Modifier.offset { IntOffset(env.npX, 0) }.pxSize(s.widthPx, s.heightPx).bleed(g)
                .graphicsLayer { alpha = if (r.zoom != null || r.t16At >= 0) 1f else e.progress(r.tick) }.then(rate),
        ) {
            val t = r.tick
            val z = r.zoom
            val t16 = r.t16At
            val on = z != null || t16 >= 0 || iludeAt(e.stage(t), t16)
            paint.corner = if (on) IntOffset(if (env.npX == 0) g.left else 0, g.top) else IntOffset.Zero
            if (z != null) {
                if (!e.mvResting) {
                    drawRect(Ink.bg)
                    with(ground) { wake(e, b, t, r.wakeGround, z.alpha(NpWakeBand.Art, t), d) }
                    saverStrip(z.alpha(NpWakeBand.Art, t), g, d)
                }
                inset(g.left.toFloat(), g.top.toFloat(), g.right.toFloat(), g.bottom.toFloat()) {
                    clipRect(cut.left, cut.top, cut.right, cut.bottom) { wakeOps(paint, z, t, bands) }
                }
                return@Canvas
            }
            if (t16 >= 0) {
                with(ground) { staged(b, t, t16, gate.value.blur && saverPhoto() != null, r.t16Photo, d) }
                saverStrip(if (r.t16Photo) t16Parts(t - t16).content else 0, g, d)
                inset(g.left.toFloat(), g.top.toFloat(), g.right.toFloat(), g.bottom.toFloat()) {
                    clipRect(cut.left, cut.top, cut.right, cut.bottom) { npZoomOps(paint, t16Parts(t - t16), t - t16, t16) }
                }
                return@Canvas
            }
            if (e.mvOn) return@Canvas
            saverScene(parts, paint, t, bands, g, d, cut)
        }
    }

    @Composable
    fun SaverInput() {
        val r = saver
        val eats by remember(r) {
            derivedStateOf {
                val z = r.zoom
                z != null && z.stage != SaverStage.In && z.stage != SaverStage.Hold && z.stage != SaverStage.Out && r.tick < z.t0 + Tok.input_saverWakeEatMs.toLong()
            }
        }
        if ((!r.up || r.hiding) && !r.waking && !eats) return
        val box = Modifier.windowBox()
        val solo = remember { Tap({}, {}, {}, solo = true) }
        Box(
            box.pointerInput(r) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    r.waking = true
                    try {
                        d.consume()
                        val acted = r.up && !r.hiding
                        if (acted) {
                            if (stack.overlay?.kind == OverKind.Volume) stack.cut()
                            if (r.session) mvEnd(now()) else r.wake(now(), saverNp)
                        }
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val lift = ev.changes.firstOrNull { it.id == d.id && !it.pressed && !it.isConsumed }
                            ev.changes.forEach { it.consume() }
                            if (acted && lift != null) env.a.lift(lift.uptimeMillis)
                            if (ev.changes.none { it.pressed }) break
                        }
                    } finally {
                        r.waking = false
                    }
                }
            },
        ) {
            if ((r.up && !r.hiding) || eats) {
                Box(Modifier.fillMaxSize().tapTarget(env.a, solo, SAVER_OVER, name = { SAVER }))
                BlockBelow(env.a, SAVER_OVER)
            }
        }
    }
}

@Composable
fun <S : Any> rememberMusicHost(
    app: MusicApp<S>,
    music: MusicModels,
    models: PageModels,
    env: MusicEnv,
    src: MusicSource?,
    split: NpSplit?,
    volume: VolumeLevel,
    toast: Toast,
    jump: Overlay,
    menuHost: MenuHost,
    movePaint: MovePaint,
    idle: IdleClock? = null,
): MusicHost<S> {
    val scope = rememberCoroutineScope()
    val hz = Screens.host.displayHz()
    val np = music.np
    np.lyricsView = app.lyricsView
    val npGeo = remember(env.np) { NpLayout(env.np) }
    val npX = env.npX
    val npSplit = remember(split, npX) { split?.let { if (npX == 0) it else NpSplit(it.upper.shifted(-npX), it.lower.shifted(-npX)) } }
    val npHalves = remember(npGeo, npSplit) { npSplit?.halves ?: listOf(npFlat(npGeo)) }
    val phone by app.phone.collectAsState()
    val phoneLyrics = app.phoneLyrics
    val feed = NowPlayingFeed(np, npHalves.holding(NpPart.Art).g, src, phone, phoneLyrics, app::log, env.now)
    LaunchedEffect(phoneLyrics) { phoneLyrics?.mode?.collect { np.lyrics.echo(it, np.variant) } }
    val npHalfInks = remember(npHalves, env.measurer, env.fonts, env.density, env.covers) { npHalves.map { NpInks(NpMeasure(it.g, env.measurer, env.fonts, env.density, env.covers), np, NpPart.Art in it.parts) } }
    val types = rememberMusicTypes(env, app::homeItem)
    val pages = app.settingsPages
    require(pages.distinctBy { it.id }.size == pages.size) { "a settings page is listed once" }
    val settings = pages.associate { page ->
        key(page.id) {
            val pivots = page.rows.pivots.value
            val names = remember(pivots) { pivotNames(pivots) }
            val r = if (page.look == HeaderLook.Page) Roles.settingsItem else Roles.pageHeader
            val c = rememberChrome(env.page, page.id.header, names, r.case, r.weight)
            page.id to (pivots to remember(c, page.look) { settingsChrome(c, page.look) })
        }
    }
    types.settings.chromes = settings.mapValues { it.value.second }
    val eqs = app.eqPages
    require(eqs.distinctBy { it.id }.size == eqs.size) { "an eq page is listed once" }
    val eq = eqs.associate { page ->
        key(page.id) {
            val pivots = page.pane.pivots.value
            val names = remember(pivots) { pivotNames(pivots) }
            val c = rememberChrome(env.page, page.id.header, names, Roles.settingsItem.case, Roles.settingsItem.weight)
            page.id to (pivots to remember(c) { settingsChrome(c, HeaderLook.Page) })
        }
    }
    types.eq.chromes = eq.mapValues { it.value.second }
    types.eq.panes = eqs.associate { it.id to it.pane }
    val rescan = rememberChrome(env.page, RESCAN_HEADER, emptyList(), Roles.settingsItem.case, Roles.settingsItem.weight)
    types.rescan.chrome = remember(rescan) { settingsChrome(rescan, HeaderLook.Page) }
    val navGround = remember(env.bands, env.accent, env.page.headerDrop) { NavGround(env.bands, env.accent, dy = env.page.headerDrop) }
    remember(np) { np.lyrics.also { it.seed(app.lyricsMode) } }
    val host = remember { MusicHost(music, models, toast, jump, menuHost, movePaint, scope, app, env, src, volume, types, npGeo, npHalves, npHalfInks, navGround, npSplit, hz, idle) }
    Screens.host.OnStop(host) { host.seekStop() }
    DisposableEffect(host, np) {
        val held: (Long) -> Int? = host::heldOffset
        np.lyrics.held = held
        onDispose { if (np.lyrics.held === held) np.lyrics.held = { null } }
    }
    host.update(app, env, src, volume, types, phone, feed, npGeo, npHalves, npHalfInks, navGround, npSplit, hz, settings.mapValues { it.value.first }, eq.mapValues { it.value.first }, LocalScene.current, LocalSaverScene.current ?: LocalScene.current)
    return host
}

private class Preview(val over: Overlay, val m: SettingsModel, val rows: SettingsRows, val row: SettingRow, val found: String) {
    var kept = false
    var moved = false
    var job: Job? = null
}

private class FieldRun(val sheet: FieldSheet, val owner: Any?, val reopens: () -> Boolean, val track: Long? = null, val ends: () -> Boolean) {
    var over: Overlay? = null
    var entry by mutableStateOf(false)
    var reopen = false
    var dropped = false
    var wait: Job? = null
    var gen = 0
    var held = 0
    var at = 0
    var want by mutableStateOf(false)
    var live by mutableStateOf(false)
    var choice by mutableStateOf<SettingSheet?>(null)
    var act: (Int) -> Boolean = { false }
    var hold: ((Int) -> Boolean)? = null
    var scrim: () -> Boolean = { false }
    val pick = PickStage()
}

private class EqSheet(val closed: () -> Unit, val card: Boolean) {
    var over: Overlay? = null
    var seen = false
    var picked = false
}

private class AdjustDown {
    var fresh = false
    var hit = AdjustHit.None
    var number = -1
}

private fun mvFrame(b: Bleed, g: Bleed, box: Scale, split: NpSplit?, np: Scale): MvFrame {
    val l = maxOf(0, g.left - (np.left - box.left))
    val r = maxOf(0, g.right - (box.left + box.widthPx - np.left - np.widthPx))
    val x = b.left - l
    val y = b.top - g.top
    val w = box.widthPx + l + r
    val u = split?.upper?.g?.s ?: return MvFrame(x, y, w, box.heightPx + g.top + g.bottom, np.stdPpu, np.board)
    return MvFrame(x, y, w, u.heightPx + g.top, u.stdPpu, u.board)
}

private fun innerOf(saver: Bleed, page: Bleed) = Bleed(
    maxOf(0, saver.left - page.left),
    maxOf(0, saver.top - page.top),
    maxOf(0, saver.right - page.right),
    maxOf(0, saver.bottom - page.bottom),
)

private fun sceneOrigin(s: Scale, g: Bleed): TransformOrigin {
    val c = Rect(-g.left.toFloat(), -g.top.toFloat(), (s.widthPx + g.right).toFloat(), (s.heightPx + g.bottom).toFloat()).center
    return TransformOrigin(c.x / s.widthPx, c.y / s.heightPx)
}
