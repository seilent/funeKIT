package net.seilent.funekit.drive

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.AttributionSource
import android.hardware.input.InputManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.StringReader
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.LinkedBlockingQueue
import kotlin.system.exitProcess

private const val ASYNC = 0
private const val WAIT_FOR_RESULT = 1
private const val SWITCH_TRIES = 25
private const val SWITCH_GAP_MS = 100L
private const val SWITCH_MS = 2500L
private const val DUMP_MS = 2000L
private const val DISPATCH_STATE = "Input Dispatcher State:"
private const val DISPATCH_ANR = "Input Dispatcher State at time"
private const val APP_SWITCH = "AppSwitch:"
private const val NOT_PENDING = "AppSwitch: not pending"
private const val FROZEN = "DispatchFrozen:"
private const val SWITCH_ERR = "app-switch"
private const val ADMIT_LEAD_MS = 50L
private const val SHORT = "short"
private const val REPEAT = "repeat"
private const val USER_SYSTEM = 0
private const val TOUCH_DEVICE = 0
private const val SYSTEM_UID = 1000
private const val KEY_MS = 50L
private const val AT_LEAD_MS = 200L
private const val RESOLVE_MS = 2000L
private const val SHOW_MAX = 8
private const val SHOW_REST_MS = 10_000L
private const val SHELL_PACKAGE = "com.android.shell"
private const val SYSTEM_PACKAGE = "android"
private const val DRIVE = ".drive"
private const val REPLY_KEY = "r"
private const val QUIT = "quit"
private const val DOWN = "down"
private const val MOVE = "move"
private const val UP = "up"
private const val CANCEL = "cancel"
private const val MET = "met"
private const val SHOWN = "shown"
private const val MAX = "max"
private const val NOT_REST = "not-rest"
private const val HELD = "held"
private const val NOT_HELD = "not-held"
private const val EXPIRED = "expired"
private const val NO_FINGER = "no-finger"
private const val NOT_AIMED = "not-aimed"
private const val STILL_DOWN = "still-down"
private const val FREE_MS = 2000L
private const val SHIFT = "SHIFT+"
private const val COLON = "COLON"
private const val SHIFT_META = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
private const val NOT_ADMITTED = "not-admitted"
private const val NO_TARGET_INJECT = "no-target-inject"
private const val TARGET_MISMATCH = "target-mismatch"
private const val MISMATCH_TEXT = "was not directed at a window owned by uid"
private const val MS = "ms="
private const val KEY_UP = "keyup"
private const val KEY_DOWN = "key-down"

private val TEXT_KEYS = ('A'..'Z').associate { "$it" to KeyEvent.KEYCODE_A + (it - 'A') } +
    ('0'..'9').associate { "$it" to KeyEvent.KEYCODE_0 + (it - '0') } +
    ("SPACE" to KeyEvent.KEYCODE_SPACE) + ("DEL" to KeyEvent.KEYCODE_DEL) +
    ("PERIOD" to KeyEvent.KEYCODE_PERIOD) + ("SLASH" to KeyEvent.KEYCODE_SLASH) +
    (COLON to KeyEvent.KEYCODE_SEMICOLON) + ("MINUS" to KeyEvent.KEYCODE_MINUS)

private val PAD_KEYS = mapOf(
    "DPAD_UP" to KeyEvent.KEYCODE_DPAD_UP,
    "DPAD_DOWN" to KeyEvent.KEYCODE_DPAD_DOWN,
    "DPAD_LEFT" to KeyEvent.KEYCODE_DPAD_LEFT,
    "DPAD_RIGHT" to KeyEvent.KEYCODE_DPAD_RIGHT,
)

private val KEYS = TEXT_KEYS + PAD_KEYS + mapOf(
    "DPAD_CENTER" to KeyEvent.KEYCODE_DPAD_CENTER,
    "ENTER" to KeyEvent.KEYCODE_ENTER,
    "TAB" to KeyEvent.KEYCODE_TAB,
    "ESCAPE" to KeyEvent.KEYCODE_ESCAPE,
    "BACK" to KeyEvent.KEYCODE_BACK,
    "HOME" to KeyEvent.KEYCODE_HOME,
)

private val TARGETED = HostKey.long + HostKey.entries.filter { it.saver }

private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

private class Open(val downAt: Long, var x: Float, var y: Float, val display: Int)

private class Sent(val t: Long, val a: String, val x: Float, val y: Float)

private class Pressed(val downAt: Long, val code: Int, val uid: Int? = null)

private class Press(val down: Long, val up: Long)

private class Unsent(m: String) : Exception(m)

private class Mismatch(m: String) : Exception(m)

private class Dispatch(val switch: String?, val frozen: String?, val at: Long, val ms: Long)

private class SwitchRead(val reads: Int, val first: Dispatch, val last: Dispatch) {
    val pending: Boolean get() = last.switch != null && last.switch != NOT_PENDING
}

private class Held(val seq: Int, val x: Float, val y: Float, val until: Long) {
    val fired = ArrayList<Sent>()
    var expired = false
    var fault: String? = null
}

@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
object Inject {
    private val lock = Any()
    private val missing = ArrayList<String>()
    private val token = Binder()
    private var open: Open? = null
    private var held: Held? = null
    private var pressed: Pressed? = null
    private var dead: Thread? = null
    private var closed = false
    @Volatile private var owed = false
    private var provider: Any? = null
    private var callMethod: Method? = null

    private var pkg: String? = null
    private var authority: String? = null
    private var own = false

    private val input: Any? = find("InputManager.getInstance") {
        val c = try {
            Class.forName("android.hardware.input.InputManagerGlobal")
        } catch (e: ClassNotFoundException) {
            InputManager::class.java
        }
        c.getMethod("getInstance").invoke(null)
    }
    private val inject: Method? = find("injectInputEvent") {
        input?.javaClass?.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }
    private val setDisplay: Method? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        null
    } else {
        find("InputEvent.setDisplayId") { InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType) }
    }
    private val manager: Any? = find("IActivityManager") {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null)
        } else {
            val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "activity") as IBinder?
            Class.forName("android.app.IActivityManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, b)
        }
    }
    private val inputService: IBinder? = find("input service") {
        Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "input") as IBinder?
    }
    private val inputManager: Any? = find("IInputManager") {
        inputService?.let { Class.forName("android.hardware.input.IInputManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, it) }
    }
    private val injectTarget: Method? = find("injectInputEventToTarget") {
        inputManager?.javaClass?.getMethod("injectInputEventToTarget", InputEvent::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    }
    private val getProvider: Method? = find("getContentProviderExternal") {
        manager?.javaClass?.let { c ->
            try {
                c.getMethod("getContentProviderExternal", String::class.java, Int::class.javaPrimitiveType, IBinder::class.java, String::class.java)
            } catch (e: NoSuchMethodException) {
                c.getMethod("getContentProviderExternal", String::class.java, Int::class.javaPrimitiveType, IBinder::class.java)
            }
        }
    }
    private val removeProvider: Method? = find("removeContentProviderExternal") {
        manager?.javaClass?.let { c ->
            try {
                c.getMethod("removeContentProviderExternalAsUser", String::class.java, IBinder::class.java, Int::class.javaPrimitiveType)
            } catch (e: NoSuchMethodException) {
                c.getMethod("removeContentProviderExternal", String::class.java, IBinder::class.java)
            }
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val out = System.out
        System.setOut(System.err)
        val home = packageOf(System.getenv("CLASSPATH") ?: System.getProperty("java.class.path"))
        pkg = (args.firstOrNull() ?: home)?.takeIf { PACKAGE.matches(it) }
        authority = pkg?.let { it + DRIVE }
        own = pkg != null && pkg == home
        Runtime.getRuntime().addShutdownHook(Thread { close() })
        val lines = LinkedBlockingQueue<String>()
        Thread {
            val r = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))
            while (true) {
                val line = try {
                    r.readLine()?.let { if (it.startsWith("$PASTE ")) it else it.trim() }
                } catch (e: IOException) {
                    null
                }
                if (line == null || line == QUIT) break
                if (line.isNotEmpty()) lines.put(line)
            }
            close()
            lines.put(QUIT)
        }.start()
        while (true) {
            val line = lines.take()
            if (line == QUIT) break
            val reply = try {
                request(line)
            } catch (e: Throwable) {
                json { name("err").value(text(e)) }
            }
            out.print(reply)
            out.print('\n')
            out.flush()
        }
        close()
        exitProcess(0)
    }

    private fun packageOf(path: String?): String? = path?.split(':')?.firstOrNull()?.let { File(it).parentFile?.name }?.substringBefore('-')

    private fun <T> find(what: String, f: () -> T?): T? = try {
        f() ?: null.also { missing += what }
    } catch (e: Throwable) {
        missing += "$what: ${text(e)}"
        null
    }

    private fun text(e: Throwable): String {
        val x = (e as? InvocationTargetException)?.targetException ?: e
        return "${x.javaClass.name}: ${x.message}"
    }

    private fun <T> unwrap(f: () -> T): T = try {
        f()
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

    private fun request(line: String): String {
        val verb = line.substringBefore(' ')
        val rest = line.substringAfter(' ', "").trim()
        held?.let { if (verb == "do" || verb == "show" || verb == "free" || verb == "key" && holdWord(rest) != null) return json { name("err").value("$HELD ${it.seq}") } }
        if (owed && (verb == "do" || verb == "show" || verb == "key")) {
            val r = try {
                switchWait(SystemClock.uptimeMillis())
            } catch (e: Exception) {
                return json { name("err").value("$SWITCH_ERR owed ${text(e)}") }
            }
            if (r.pending) return json {
                name("err").value("$SWITCH_ERR owed ${r.last.switch}")
                switchRead(r)
            }
        }
        return when (verb) {
            "probe" -> probe()
            "call" -> {
                val m = rest.substringBefore(' ')
                if (m.isEmpty()) json { name("err").value("$UNKNOWN call") } else drive(m, rest.substringAfter(' ', "").trim().ifEmpty { null })
            }
            "do" -> gesture(rest)
            "key" -> key(rest)
            PASTE -> drive(PASTE, line.substringAfter(' ', ""))
            "show" -> show(rest)
            "lift" -> lift()
            "free" -> free()
            else -> json { name("err").value("$UNKNOWN $verb") }
        }
    }

    private fun callerPackage(): String? = when (Process.myUid()) {
        SHELL_UID -> SHELL_PACKAGE
        SYSTEM_UID -> SYSTEM_PACKAGE
        else -> null
    }

    @TargetApi(Build.VERSION_CODES.S)
    private fun attribution(): AttributionSource = AttributionSource.Builder(Process.myUid()).setPackageName(callerPackage()).build()

    @TargetApi(Build.VERSION_CODES.S)
    private fun attributionTypes(s: Class<*>, b: Class<*>): Array<Class<*>> = arrayOf(AttributionSource::class.java, s, s, s, b)

    private fun providerOf(holder: Any): Any? = try {
        holder.javaClass.getField("provider").get(holder)
    } catch (e: NoSuchFieldException) {
        holder.javaClass.getDeclaredField("provider").also { it.isAccessible = true }.get(holder)
    }

    private fun provider(): Any {
        provider?.let { return it }
        val a = authority ?: throw IllegalStateException("no package in the class path")
        val m = getProvider ?: throw IllegalStateException("no getContentProviderExternal")
        val holder = unwrap { if (m.parameterTypes.size == 4) m.invoke(manager, a, USER_SYSTEM, token, null) else m.invoke(manager, a, USER_SYSTEM, token) }
            ?: throw IllegalStateException("no provider $a")
        val p = providerOf(holder) ?: throw IllegalStateException("no provider $a")
        val s = String::class.java
        val b = Bundle::class.java
        val types = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> attributionTypes(s, b)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> arrayOf(s, s, s, s, s, b)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(s, s, s, s, b)
            else -> arrayOf(s, s, s, b)
        }
        callMethod = p.javaClass.getMethod("call", *types)
        provider = p
        return p
    }

    private fun drive(method: String, arg: String?): String {
        val p = provider()
        val m = callMethod ?: throw IllegalStateException("no IContentProvider.call")
        val a = authority
        val r = try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> m.invoke(p, attribution(), a, method, arg, null)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> m.invoke(p, callerPackage(), null, a, method, arg, null)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> m.invoke(p, callerPackage(), a, method, arg, null)
                else -> m.invoke(p, callerPackage(), method, arg, null)
            } as Bundle?
        } catch (e: InvocationTargetException) {
            if (e.targetException is DeadObjectException) provider = null
            throw e.targetException
        }
        return r?.getString(REPLY_KEY) ?: json { name("err").value("$UNKNOWN reply") }
    }

    private fun dispatch(): Dispatch {
        val b = inputService ?: throw IllegalStateException("no input service")
        val t = SystemClock.uptimeMillis()
        val (r, w) = ParcelFileDescriptor.createPipe()
        var dump: String? = null
        var fault: Throwable? = null
        val reader = Thread {
            dump = try {
                ParcelFileDescriptor.AutoCloseInputStream(r).bufferedReader().use { it.readText() }
            } catch (e: IOException) {
                null
            }
        }.also {
            it.isDaemon = true
            it.start()
        }
        val writer = Thread {
            try {
                w.use { b.dump(it.fileDescriptor, arrayOf()) }
            } catch (e: Throwable) {
                fault = e
            }
        }.also {
            it.isDaemon = true
            it.start()
        }
        writer.join(DUMP_MS)
        reader.join(maxOf(1L, t + DUMP_MS - SystemClock.uptimeMillis()))
        if (writer.isAlive || reader.isAlive) {
            r.close()
            throw IllegalStateException("input dump late")
        }
        fault?.let { throw it }
        val s = dump ?: throw IllegalStateException("input dump unread")
        if (DISPATCH_STATE !in s) throw IllegalStateException("no dispatcher state in the input dump")
        val state = s.substringAfter(DISPATCH_STATE, "").substringBefore(DISPATCH_ANR).lineSequence().map { it.trim() }
        return Dispatch(state.firstOrNull { it.startsWith(APP_SWITCH) }, state.firstOrNull { it.startsWith(FROZEN) }, t, SystemClock.uptimeMillis() - t)
    }

    private fun switchWait(from: Long): SwitchRead {
        val first = dispatch()
        var last = first
        var reads = 1
        while (last.switch != null && last.switch != NOT_PENDING && reads < SWITCH_TRIES && SystemClock.uptimeMillis() + SWITCH_GAP_MS - from <= SWITCH_MS) {
            Thread.sleep(SWITCH_GAP_MS)
            last = dispatch()
            reads++
        }
        val r = SwitchRead(reads, first, last)
        if (!r.pending) owed = false
        return r
    }

    private fun JsonWriter.switchRead(r: SwitchRead) {
        name("switch")
        beginObject()
        name("reads").value(r.reads)
        name("first").value(r.first.switch)
        name("firstAt").value(r.first.at)
        name("last").value(r.last.switch)
        name("lastAt").value(r.last.at)
        name("frozen").value(r.last.frozen)
        endObject()
    }

    private fun releaseRead(): String? {
        if (!owed) return null
        val j = try {
            json { switchRead(switchWait(SystemClock.uptimeMillis())) }
        } catch (e: Exception) {
            json {
                name("switch")
                beginObject()
                name("fault").value(text(e))
                endObject()
            }
        }
        return j.removeSurrounding("{", "}")
    }

    private fun probe(): String {
        val fault = try {
            provider()
            null
        } catch (e: Throwable) {
            text(e)
        }
        var dumpFault: String? = null
        val d = try {
            dispatch()
        } catch (e: Throwable) {
            dumpFault = text(e)
            null
        }
        if (d?.switch != null && d.switch != NOT_PENDING) owed = true
        val ok = inject != null && (setDisplay != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) && getProvider != null && callMethod != null && fault == null && d != null
        return json {
            name("ok").value(ok)
            name("dispatcher")
            beginObject()
            if (d != null) {
                name("switch").value(d.switch)
                name("ms").value(d.ms)
            } else {
                name("fault").value(dumpFault)
            }
            endObject()
            name("inject").value(inject?.let { "${it.declaringClass.name}.${it.name}" })
            name("target").value(injectTarget?.let { "${it.declaringClass.name}.${it.name}" })
            name("display").value(0)
            name("setDisplayId").value(setDisplay != null)
            name("methods")
            beginArray()
            for (m in listOfNotNull(getProvider, removeProvider, callMethod)) value(m.toGenericString())
            endArray()
            name("package").value(pkg)
            name("authority").value(authority)
            name("provider").value(fault ?: "ok")
            name("sdk").value(Build.VERSION.SDK_INT)
            name("uid").value(Process.myUid())
            name("missing")
            beginArray()
            for (x in missing) value(x)
            endArray()
        }
    }

    private fun until(t: Long) {
        while (true) {
            val d = t - SystemClock.uptimeMillis()
            if (d <= 0) return
            if (d > 1) Thread.sleep(d - 1) else Thread.yield()
        }
    }

    private fun send(e: InputEvent, display: Int, mode: Int = ASYNC, uid: Int? = null) {
        try {
            val i = if (uid == null) inject ?: throw IllegalStateException("no injectInputEvent") else injectTarget ?: throw IllegalStateException("no injectInputEventToTarget")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val d = setDisplay ?: throw IllegalStateException("no setDisplayId")
                unwrap { d.invoke(e, display) }
            }
            if (uid == null) {
                if (unwrap { i.invoke(input, e, mode) } != true) throw IllegalStateException("injectInputEvent refused")
            } else if (targeted(i, e, mode, uid) != true) {
                throw IllegalStateException("injectInputEventToTarget refused")
            }
        } finally {
            (e as? MotionEvent)?.recycle()
        }
    }

    private fun targeted(i: Method, e: InputEvent, mode: Int, uid: Int): Any? = try {
        i.invoke(inputManager, e, mode, uid)
    } catch (x: InvocationTargetException) {
        val t = x.targetException
        if (t is IllegalArgumentException && t.message?.contains(MISMATCH_TEXT) == true) throw Mismatch(text(t))
        throw t
    }

    private fun motion(downAt: Long, t: Long, action: Int, x: Float, y: Float): MotionEvent {
        val p = MotionEvent.PointerProperties()
        p.id = 0
        p.toolType = MotionEvent.TOOL_TYPE_FINGER
        val c = MotionEvent.PointerCoords()
        c.x = x
        c.y = y
        c.pressure = 1f
        c.size = 1f
        return MotionEvent.obtain(downAt, t, action, 1, arrayOf(p), arrayOf(c), 0, 0, 1f, 1f, TOUCH_DEVICE, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun points(raw: Any?): List<List<Any?>> = (raw as? List<*>).orEmpty().map { (it as? List<*>).orEmpty() }

    private fun stroke(
        points: List<List<Any?>>,
        display: Int,
        at: Long?,
        sent: MutableList<Sent>,
        keep: Boolean,
        sure: Boolean = false,
    ): Sent? {
        val t0 = maxOf(SystemClock.uptimeMillis(), at ?: 0L)
        for ((i, p) in points.withIndex()) {
            val a = p.getOrNull(1) as? String ?: throw IllegalStateException("point action")
            val action = when (a) {
                DOWN -> MotionEvent.ACTION_DOWN
                MOVE -> MotionEvent.ACTION_MOVE
                UP -> MotionEvent.ACTION_UP
                CANCEL -> MotionEvent.ACTION_CANCEL
                else -> throw IllegalStateException("point $a")
            }
            val t = t0 + ((p.getOrNull(0) as? Number)?.toLong() ?: throw IllegalStateException("point time"))
            val x = (p.getOrNull(2) as? Number)?.toFloat() ?: throw IllegalStateException("point x")
            val y = (p.getOrNull(3) as? Number)?.toFloat() ?: throw IllegalStateException("point y")
            until(t)
            if (keep && i == points.lastIndex) {
                if (action != MotionEvent.ACTION_UP) throw IllegalStateException("point $a")
                return Sent(t, a, x, y)
            }
            synchronized(lock) {
                if (closed) throw IllegalStateException("closed")
                if (sure && action == MotionEvent.ACTION_DOWN) open = Open(t0, x, y, display)
                send(motion(t0, t, action, x, y), display, if (action == MotionEvent.ACTION_DOWN) WAIT_FOR_RESULT else ASYNC)
                open = when (action) {
                    MotionEvent.ACTION_DOWN -> Open(t0, x, y, display)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> null
                    else -> open?.also {
                        it.x = x
                        it.y = y
                    }
                }
            }
            sent += Sent(t, a, x, y)
        }
        return null
    }

    private fun cancelOpen(sent: MutableList<Sent>?): String? {
        synchronized(lock) {
            val o = open ?: return null
            open = null
            val t = SystemClock.uptimeMillis()
            try {
                send(motion(o.downAt, t, MotionEvent.ACTION_CANCEL, o.x, o.y), o.display)
                sent?.add(Sent(t, CANCEL, o.x, o.y))
            } catch (e: Exception) {
                System.err.println(text(e))
                return text(e)
            }
        }
        return null
    }

    private fun gesture(words: String): String {
        val at = words.split(' ').firstOrNull { it.startsWith(AT) }?.removePrefix(AT)?.toLongOrNull()
        if (at != null) until(at - AT_LEAD_MS)
        val aimRaw = drive("aim", words)
        val aim = parse(aimRaw)
        val seq = (aim["seq"] as? Number)?.toInt()
        if (aim["err"] != null || seq == null) return "{\"aim\":$aimRaw}"
        val display = (aim["display"] as? Number)?.toInt() ?: 0
        val rest = (aim["rest"] as? Number)?.toLong() ?: 0L
        val hold = (aim["hold"] as? Number)?.toLong()
        val again = aim["catch"] as? Map<*, *>
        val sent = ArrayList<Sent>()
        var kept: Held? = null
        val fault = try {
            val up = stroke(points(aim["points"]), display, at, sent, hold != null, again != null)
            if (hold != null) kept = keep(seq, up ?: throw IllegalStateException("point action"), hold)
            if (again != null) {
                val ms = (again["ms"] as? Number)?.toLong() ?: throw IllegalStateException("catch time")
                stroke(points(again["points"]), display, sent.last().t + ms, sent, false, true)
            }
            null
        } catch (e: Exception) {
            text(e)
        } finally {
            if (kept == null) cancelOpen(sent)
        }
        val head = "{\"aim\":$aimRaw,\"events\":${events(sent)},"
        if (fault != null) return head + json { name("err").value("inject $fault") }.substring(1)
        val gap = sent.firstOrNull { it.a == DOWN }?.let { it.t - rest }
        kept?.let { return "$head\"gap\":${gap ?: "null"},\"held\":{\"seq\":${it.seq},\"until\":${it.until}}}" }
        val resolved = try {
            drive("resolved", "$seq $RESOLVE_MS")
        } catch (e: Exception) {
            return head + json { name("err").value("resolve ${text(e)}") }.substring(1)
        }
        val body = "$head\"gap\":${gap ?: "null"},\"resolved\":$resolved"
        if (again == null) return "$body}"
        val caught = try {
            drive("resolved", "${(again["seq"] as? Number)?.toInt()} $RESOLVE_MS")
        } catch (e: Exception) {
            return "$body," + json { name("err").value("resolve ${text(e)}") }.substring(1)
        }
        val c = parse(caught)
        val miss = if ("miss" in c) c["miss"] else c["err"] ?: UNKNOWN
        if (miss == null) return "$body,\"caught\":$caught}"
        return "$body,\"caught\":$caught," + json { name("err").value("catch $miss") }.substring(1)
    }

    private fun events(sent: List<Sent>): String = sent.joinToString(",", "[", "]", transform = ::event)

    private fun event(s: Sent): String = json {
        name("t").value(s.t)
        name("a").value(s.a)
        name("x").value(s.x.toDouble())
        name("y").value(s.y.toDouble())
    }

    private fun keep(seq: Int, up: Sent, hold: Long): Held {
        val h = Held(seq, up.x, up.y, up.t + hold)
        synchronized(lock) {
            if (closed) throw IllegalStateException("closed")
            held = h
            dead = Thread { expire(h) }.also {
                it.isDaemon = true
                it.start()
            }
        }
        return h
    }

    private fun expire(h: Held) {
        try {
            until(h.until)
        } catch (e: InterruptedException) {
            return
        }
        if (held === h) releaseRead()?.let { System.err.println(it) }
        synchronized(lock) {
            if (held !== h || closed) return
            h.fault = cancelOpen(h.fired)
            h.expired = true
        }
    }

    private fun lift(): String {
        val h = held ?: return json { name("err").value(NOT_HELD) }
        val sw = releaseRead()
        val sent = ArrayList<Sent>()
        var expired = false
        val fault = synchronized(lock) {
            if (closed) throw IllegalStateException("closed")
            dead?.interrupt()
            dead = null
            held = null
            expired = h.expired
            if (expired) {
                null
            } else {
                try {
                    val o = open ?: throw IllegalStateException("closed")
                    val t = SystemClock.uptimeMillis()
                    send(motion(o.downAt, t, MotionEvent.ACTION_UP, h.x, h.y), o.display)
                    open = null
                    sent += Sent(t, UP, h.x, h.y)
                    null
                } catch (e: Exception) {
                    text(e)
                }
            }
        }
        if (fault != null) cancelOpen(sent)
        val head = "{\"seq\":${h.seq}," + (sw?.let { "$it," } ?: "")
        if (fault != null) return "$head\"events\":${events(sent)}," + json { name("err").value("inject $fault") }.substring(1)
        val ev = events(if (expired) h.fired else sent)
        h.fault?.let { return "$head\"events\":$ev," + json { name("err").value("$EXPIRED inject $it") }.substring(1) }
        val resolved = try {
            drive("resolved", "${h.seq} $RESOLVE_MS")
        } catch (e: Exception) {
            return "$head\"events\":$ev," + json { name("err").value("resolve ${text(e)}") }.substring(1)
        }
        if (expired) return "$head\"err\":\"$EXPIRED\",\"events\":$ev,\"resolved\":$resolved}"
        return "$head\"events\":$ev,\"resolved\":$resolved}"
    }

    private fun free(): String {
        val sw = releaseRead()
        val r = freeAll()
        return if (sw == null) r else r.dropLast(1) + ",$sw}"
    }

    private fun freeAll(): String {
        val before = drive("state", null)
        val st = parse(before)
        (st["err"] as? String)?.let { return freed(it, emptyList(), before) }
        val down = (st["keys"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }
        val keys = if (own && down.any { it !in PAD_KEYS.values }) {
            val r = parse(drive("keys", null))
            (r["err"] as? String)?.let { return freed(it, emptyList(), before) }
            r
        } else {
            null
        }
        val hostUid = (keys?.get("hostUid") as? Number)?.toInt()?.takeIf { injectTarget != null }
        val names = (keys?.get("listed") as? List<*>).orEmpty()
        val toUid = TARGETED.map { it.code }
        val listed = HostKey.entries.filter { it.name in names && (it !in TARGETED || hostUid != null) }.map { it.code }
        val (ours, kept) = down.partition { it in PAD_KEYS.values || it in listed }
        val ups = ArrayList<String>()
        for (code in ours) {
            val t = SystemClock.uptimeMillis()
            try {
                sendKey(t, t, KeyEvent.ACTION_UP, code, 0, KeyEvent.FLAG_CANCELED, uid = if (code in toUid) hostUid else null)
            } catch (e: Exception) {
                return freed("inject ${text(e)}", ups, before, kept)
            }
            ups += json {
                name("t").value(t)
                name("a").value(KEY_UP)
                name("code").value(code)
            }
        }
        var keysAfter: String? = null
        if (ours.isNotEmpty()) {
            val a = try {
                drive("wait", "keys=${ours.joinToString(",")} $FREE_MS")
            } catch (e: Exception) {
                return freed("wait ${text(e)}", ups, before, kept)
            }
            keysAfter = a
            val w = parse(a)
            (w["err"] as? String)?.let { return freed(it, ups, before, kept, a) }
            if (w["end"] != MET) {
                val now = ((w["value"] as? Map<*, *>)?.get("keys") as? String).orEmpty().split(',').mapNotNull { it.toIntOrNull() }
                return freed("$KEY_DOWN ${ours.firstOrNull { it in now } ?: ours.first()}", ups, before, kept, a)
            }
        }
        if (st["finger"] != true) return freed(NO_FINGER, ups, before, kept, keysAfter)
        val at = (st["live"] as? Map<*, *>)?.get("at") as? List<*>
        val x = (at?.getOrNull(0) as? Number)?.toFloat()
        val y = (at?.getOrNull(1) as? Number)?.toFloat()
        if (x == null || y == null) return freed(NOT_AIMED, ups, before, kept, keysAfter)
        val sent = ArrayList<Sent>()
        val fault = try {
            synchronized(lock) {
                if (closed) throw IllegalStateException("closed")
                val t = SystemClock.uptimeMillis()
                send(motion(t, t, MotionEvent.ACTION_CANCEL, x, y), 0)
                sent += Sent(t, CANCEL, x, y)
            }
            null
        } catch (e: Exception) {
            text(e)
        }
        if (fault != null) return freed("inject $fault", ups, before, kept, keysAfter)
        val ev = ups + sent.map(::event)
        val after = try {
            drive("wait", "finger=false $FREE_MS")
        } catch (e: Exception) {
            return freed("wait ${text(e)}", ev, before, kept, keysAfter)
        }
        val w = parse(after)
        (w["err"] as? String)?.let { return freed(it, ev, before, kept, keysAfter) }
        return freed(if (w["end"] == MET) null else STILL_DOWN, ev, before, kept, keysAfter, after)
    }

    private fun freed(err: String?, events: List<String>, before: String, kept: List<Int> = emptyList(), keysAfter: String? = null, after: String? = null): String {
        val parts = ArrayList<String>()
        if (err != null) parts += json { name("err").value(err) }.removeSurrounding("{", "}")
        if (events.isNotEmpty()) parts += events.joinToString(",", "\"events\":[", "]")
        if (kept.isNotEmpty()) parts += kept.joinToString(",", "\"kept\":[", "]")
        if (keysAfter != null) parts += "\"keysAfter\":$keysAfter"
        parts += "\"before\":$before"
        if (after != null) parts += "\"after\":$after"
        return parts.joinToString(",", "{", "}")
    }

    private fun sendKey(downAt: Long, t: Long, action: Int, code: Int, meta: Int, flags: Int = 0, repeat: Int = 0, uid: Int? = null) {
        synchronized(lock) {
            if (closed && action == KeyEvent.ACTION_DOWN) throw IllegalStateException("closed")
            send(KeyEvent(downAt, t, action, code, repeat, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD), 0, if (action == KeyEvent.ACTION_DOWN) WAIT_FOR_RESULT else ASYNC, uid)
        }
    }

    private fun holdWord(rest: String): String? = rest.substringAfter(' ', "").trim().takeIf { it.startsWith(MS) }

    private fun press(code: Int, meta: Int, ms: Long, uid: Int? = null): Press {
        val t = SystemClock.uptimeMillis()
        synchronized(lock) {
            try {
                sendKey(t, t, KeyEvent.ACTION_DOWN, code, meta, uid = uid)
            } catch (e: Mismatch) {
                throw e
            } catch (e: Exception) {
                throw Unsent(text(e))
            }
            pressed = Pressed(t, code, uid)
        }
        val u = t + ms
        var up = -1L
        try {
            until(u)
        } finally {
            synchronized(lock) {
                if (pressed != null) {
                    pressed = null
                    val s = maxOf(u, SystemClock.uptimeMillis())
                    sendKey(t, s, KeyEvent.ACTION_UP, code, meta, uid = uid)
                    up = s
                }
            }
        }
        if (up < 0) throw IllegalStateException("closed")
        return Press(t, up)
    }

    private fun hold(k: String, word: String): String {
        val n = k.substringBefore(' ')
        val dpad = PAD_KEYS[n]
        val host = if (dpad == null && own) HostKey.held.firstOrNull { it.name == n } else null
        val code = dpad ?: host?.code ?: return json { name("err").value("refused $k") }
        val ms = word.removePrefix(MS).toLongOrNull() ?: return json { name("err").value("$UNKNOWN $word") }
        if (ms !in 1..HOLD_MAX_MS) return json { name("err").value(BAD_BOUND) }
        if (host != null && host in HostKey.long) return longHold(host, ms)
        if (host != null) admit(host)?.let { return it }
        val p = try {
            press(code, 0, ms)
        } catch (e: Unsent) {
            return unsent(n, ms, e)
        }
        return json {
            name("key").value(n)
            name("ms").value(ms)
            keyEvents(p)
        }
    }

    private fun unsent(k: String, ms: Long?, e: Unsent): String = noEvents("inject ${e.message}", k, ms)

    private fun noEvents(err: String, k: String, ms: Long?): String = json {
        name("err").value(err)
        name("key").value(k)
        ms?.let { name("ms").value(it) }
        name("events")
        beginArray()
        endArray()
    }

    private fun admitted(read: String, host: HostKey): String? {
        val r = parse(read)
        if (r["err"] != null) return read
        if ((r["keys"] as? List<*>)?.contains(host.name) != true) return json { name("err").value("refused $NOT_ADMITTED") }
        return null
    }

    private fun longHold(host: HostKey, ms: Long): String {
        if (injectTarget == null) return json { name("err").value("refused $NO_TARGET_INJECT") }
        val first = drive("keys", null)
        admitted(first, host)?.let { return it }
        val r = parse(first)
        val l = (r["longPress"] as? Number)?.toLong() ?: return json { name("err").value("$UNKNOWN longPress") }
        val uid = (r["hostUid"] as? Number)?.toInt() ?: return json { name("err").value("$UNKNOWN hostUid") }
        if (ms <= l) return json { name("err").value("refused $SHORT $l") }
        val t = SystemClock.uptimeMillis()
        synchronized(lock) {
            try {
                sendKey(t, t, KeyEvent.ACTION_DOWN, host.code, 0, uid = uid)
            } catch (e: Mismatch) {
                return noEvents("refused $TARGET_MISMATCH", host.name, ms)
            } catch (e: Exception) {
                return unsent(host.name, ms, Unsent(text(e)))
            }
            pressed = Pressed(t, host.code, uid)
        }
        var repeatAt = -1L
        var readAt = -1L
        var readEnd = -1L
        var refusal: String? = null
        var upAt = -1L
        try {
            until(t + l - ADMIT_LEAD_MS)
            readAt = SystemClock.uptimeMillis()
            refusal = try {
                admitted(drive("keys", null), host)
            } catch (e: Exception) {
                json { name("err").value(text(e)) }
            }
            readEnd = SystemClock.uptimeMillis()
            if (refusal == null) {
                until(t + l)
                synchronized(lock) {
                    if (pressed == null) throw IllegalStateException("closed")
                    val s = SystemClock.uptimeMillis()
                    refusal = try {
                        sendKey(t, s, KeyEvent.ACTION_DOWN, host.code, 0, KeyEvent.FLAG_LONG_PRESS, 1, uid)
                        repeatAt = s
                        null
                    } catch (e: Mismatch) {
                        json { name("err").value("refused $TARGET_MISMATCH") }
                    } catch (e: Exception) {
                        json { name("err").value("inject ${text(e)}") }
                    }
                }
                if (refusal == null) until(t + ms)
            }
        } finally {
            synchronized(lock) {
                if (pressed != null) {
                    pressed = null
                    val s = SystemClock.uptimeMillis()
                    sendKey(t, s, KeyEvent.ACTION_UP, host.code, 0, KeyEvent.FLAG_CANCELED, uid = uid)
                    upAt = s
                }
            }
        }
        if (upAt < 0) throw IllegalStateException("closed")
        val body = json {
            name("key").value(host.name)
            name("ms").value(ms)
            name("longPress").value(l)
            name("late").value(repeatAt >= 0 && readEnd > t + l)
            name("admit")
            beginObject()
            name("start").value(readAt)
            name("end").value(readEnd)
            endObject()
            name("events")
            beginArray()
            beginObject()
            name("t").value(t)
            name("a").value(DOWN)
            endObject()
            if (repeatAt >= 0) {
                beginObject()
                name("t").value(repeatAt)
                name("a").value(REPEAT)
                endObject()
            }
            beginObject()
            name("t").value(upAt)
            name("a").value(UP)
            endObject()
            endArray()
        }
        return if (refusal == null) body else "${refusal.dropLast(1)},${body.drop(1)}"
    }

    private fun JsonWriter.keyEvents(p: Press) {
        name("events")
        beginArray()
        beginObject()
        name("t").value(p.down)
        name("a").value(DOWN)
        endObject()
        beginObject()
        name("t").value(p.up)
        name("a").value(UP)
        endObject()
        endArray()
    }

    private fun key(k: String): String {
        holdWord(k)?.let { return hold(k, it) }
        val shift = k.startsWith(SHIFT)
        val n = k.removePrefix(SHIFT)
        val plain = KEYS[n]?.takeIf { !shift || n.length == 1 && n[0] in 'A'..'Z' }
        val host = if (plain == null && own) HostKey.entries.firstOrNull { it.name == k && it !in HostKey.long } else null
        val code = plain ?: host?.code ?: return json { name("err").value("refused $k") }
        val meta = if (shift || n == COLON) SHIFT_META else 0
        if (n in TEXT_KEYS) {
            val read = drive("typing", null)
            val r = parse(read)
            if (r["err"] != null) return read
            if (r["entry"] != true || r["field"] != true || r["window"] != true) return json { name("err").value("refused $NOT_FOCUSED") }
        }
        val toUid = host != null && host in TARGETED
        if (toUid && injectTarget == null) return json { name("err").value("refused $NO_TARGET_INJECT") }
        val uid = host?.let { h ->
            val read = drive("keys", null)
            admitted(read, h)?.let { return it }
            if (toUid) {
                (parse(read)["hostUid"] as? Number)?.toInt() ?: return json { name("err").value("$UNKNOWN hostUid") }
            } else {
                null
            }
        }
        val p = try {
            press(code, meta, KEY_MS, uid)
        } catch (e: Mismatch) {
            return noEvents("refused $TARGET_MISMATCH", k, null)
        } catch (e: Unsent) {
            return unsent(k, null, e)
        }
        if (code != KeyEvent.KEYCODE_HOME) return json {
            name("key").value(k)
            keyEvents(p)
        }
        owed = true
        val r = try {
            switchWait(p.up)
        } catch (e: Exception) {
            return json {
                name("err").value("$SWITCH_ERR ${text(e)}")
                name("key").value(k)
                keyEvents(p)
            }
        }
        return json {
            if (r.pending) name("err").value("$SWITCH_ERR ${r.last.switch}")
            name("key").value(k)
            keyEvents(p)
            switchRead(r)
        }
    }

    private fun admit(host: HostKey): String? = admitted(drive("keys", null), host)

    private fun code(e: String): String = e.substringBefore(' ')

    private fun show(words: String): String {
        val w = words.split(' ').filter { it.isNotEmpty() }
        val id = w.getOrNull(0) ?: return json { name("err").value("$UNKNOWN show") }
        val max = w.getOrNull(1)?.toIntOrNull() ?: SHOW_MAX
        val steps = ArrayList<String>()
        var drags = 0
        var end = MAX
        while (true) {
            val s = parse(drive("wait", "shown=$id 0"))
            val se = s["err"] as? String
            if (se != null) {
                end = code(se)
                break
            }
            if (s["end"] == MET) {
                end = SHOWN
                break
            }
            if (drags >= max) break
            val step = gesture("$id show")
            steps += step
            val d = parse(step)
            val a = d["aim"] as? Map<*, *>
            val e = (a?.get("err") ?: d["err"]) as? String
            if (e != null) {
                end = code(e)
                break
            }
            drags++
            val seq = (a?.get("seq") as? Number)?.toInt()
            val r = parse(drive("wait", "rest after=$seq $SHOW_REST_MS"))
            if (r["end"] != MET) {
                end = (r["err"] as? String)?.let(::code) ?: NOT_REST
                break
            }
        }
        val head = json {
            name("id").value(id)
            name("drags").value(drags)
            name("end").value(end)
        }
        return head.dropLast(1) + ",\"steps\":" + steps.joinToString(",", "[", "]") + "}"
    }

    private fun parse(s: String): Map<String, Any?> = try {
        JsonReader(StringReader(s)).use { r -> (value(r) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } }.orEmpty()
    } catch (e: Exception) {
        emptyMap()
    }

    private fun value(r: JsonReader): Any? = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val m = LinkedHashMap<String, Any?>()
            r.beginObject()
            while (r.hasNext()) m[r.nextName()] = value(r)
            r.endObject()
            m
        }
        JsonToken.BEGIN_ARRAY -> {
            val l = ArrayList<Any?>()
            r.beginArray()
            while (r.hasNext()) l += value(r)
            r.endArray()
            l
        }
        JsonToken.NUMBER -> r.nextString().toDouble()
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.NULL -> {
            r.nextNull()
            null
        }
        else -> r.nextString()
    }

    private fun close() {
        if (!closed) releaseRead()?.let { System.err.println(it) }
        synchronized(lock) {
            if (closed) return
            closed = true
            dead?.interrupt()
            pressed?.let {
                pressed = null
                try {
                    sendKey(it.downAt, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, it.code, 0, KeyEvent.FLAG_CANCELED, uid = it.uid)
                } catch (e: Exception) {
                    System.err.println(text(e))
                }
            }
        }
        cancelOpen(null)
        if (provider == null) return
        provider = null
        val m = removeProvider ?: return
        try {
            if (m.parameterTypes.size == 3) m.invoke(manager, authority, token, USER_SYSTEM) else m.invoke(manager, authority, token)
        } catch (e: Exception) {
            System.err.println(text(e))
        }
    }
}
