package net.seilent.funekit.fake

internal object DemoLyrics {
    private const val SECOND = 1_000L
    private const val MINUTE = 60_000L
    private const val CENTI = 10L
    private const val RTL_STEP_MS = 3_000L
    private const val RTL_END_STEP_MS = 500L
    private const val BEFORE_FROM_MS = 60_000L
    private const val BEFORE_STEP_MS = 4_000L
    private const val SUNG_STEP_MS = 4_000L
    private const val COPIES = 3
    private const val BEFORE_LINES = 5

    private fun clock(ms: Long): String {
        val m = ms / MINUTE
        val s = ms % MINUTE / SECOND
        val c = ms % SECOND / CENTI
        return "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}.${c.toString().padStart(2, '0')}"
    }

    private fun timed(lines: List<String>, at: (Int) -> Long): String = lines.mapIndexed { i, l -> "[${clock(at(i))}]$l" }.joinToString("\n")

    private fun sung(lines: List<String>): String = timed(
        lines.mapIndexed { i, l ->
            val at = i * SUNG_STEP_MS
            val words = l.replace(" ", " |").split('|')
            words.mapIndexed { k, w -> "<${clock(at + k * SUNG_STEP_MS / words.size)}>$w" }.joinToString("") + "<${clock(at + SUNG_STEP_MS)}>"
        },
    ) { it * SUNG_STEP_MS }

    private fun seconds(vararg s: Int): (Int) -> Long = { s[it] * SECOND }

    private val EARLY = intArrayOf(0, 2, 4, 9, 12, 15, 18, 21, 24)

    private val SHORT = listOf(
        "Rain on the window",
        "Every street goes quiet",
        "Wait for the first train",
        "Under a lantern sky",
        "We were walking and the town was asleep",
        "Doors close",
        "Call me back again",
        "Across the empty square",
        "Nothing left to say",
    )

    private val LONG = listOf(
        "Rain on the window",
        "Every street goes quiet",
        "We walked along the river path until the harbor lights came on now",
        "Under a lantern sky",
        "Doors close",
        "Call me back again",
    )

    private val CJK = listOf(
        "雨の音",
        "窓の外",
        "長い夜が明けるまで、ずっと君のことを考えていた",
        "灯りが消える",
        "朝の光",
        "またね",
    )

    private val ACCENT = listOf(
        "Café crème à l'aube",
        "Señor del río",
        "Über die Brücke",
        "Ça ira, ça ira",
        "Søren og Åse",
    )

    private val PLAIN = listOf(
        listOf("Morning light on the stairs", "Coffee going cold", "Radio low in the kitchen", "Nobody up but me", "Pages turning slowly"),
        listOf("Out along the harbor", "Gulls above the cranes", "Salt on every railing", "Boats that never leave"),
        listOf("Noon and the market", "Voices on the corner", "Bread and oranges", "Change in my pocket", "A bus that is late"),
        listOf("Afternoon rain", "Umbrellas in a row", "Puddles on the platform", "Steam on the glass"),
        listOf("Evening on the bridge", "Lamps come on one by one", "The river keeps on moving", "Somebody laughing", "A door left open"),
        listOf("Night and the last train", "Ticket in my hand", "Home is the next stop", "Sleep comes easy", "Lights out"),
    )

    private val HEBREW = listOf(
        "גשם קל בחלון",
        "הרחוב שותק",
        "אני הולך לאט",
        "האור בקצה",
        "שיר ישן ברדיו",
        "הלילה ארוך",
        "צעדים על אבן",
        "רוח מהים",
        "בוקר חדש",
    )

    private val ARABIC = listOf(
        "مطر خفيف على النافذة",
        "الشارع صامت",
        "أمشي ببطء",
        "الضوء في النهاية",
        "أغنية قديمة في المذياع",
        "الليل طويل",
        "خطوات على الحجر",
        "ريح من البحر",
        "صباح جديد",
    )

    private val POINTED = listOf(
        "שָׁלוֹם עַל הַבַּיִת",
        "גֶּשֶׁם בַּלַּיְלָה",
        "אוֹר רִאשׁוֹן",
        "יָם שָׁקֵט",
        "שִׁיר לַבֹּקֶר",
    )

    private val MIXED = listOf(
        "الطريق 66 إلى البحر",
        "radio على الموجة 101",
        "نحن في 2024 now",
        "Track 3 من الألبوم",
        "صوت DJ في الليل",
        "12 ساعة of rain",
    )

    private val ARABIC_LONG = listOf(
        "هذا سطر طويل جدا يستمر بعد حافة الشاشة لنرى كيف يلتف النص عندما لا يتسع في سطر واحد",
        "كلمةطويلةجدابدونمسافاتعلىالإطلاقحتىالنهاية",
        "قصير",
        "نهاية",
    )

    private val HARAKAT = listOf(
        "سَلامٌ عَلَى الْبَحْرِ",
        "اللَّيْلُ طَوِيلٌ",
        "نُورُ الصَّبَاحِ",
        "كَلِمَةٌ أَخِيرَةٌ",
    )

    private val SORANI = listOf(
        "ئێوارەیەکی ئارام",
        "باران لە پەنجەرە",
        "ڕێگای ماڵەوە",
    )

    private val WORDS = listOf(
        "[00:01.00]<00:01.00>Paper <00:01.45>boats <00:02.00>go <00:02.30>down <00:02.70>the <00:02.90>street<00:03.90>",
        "[tr:]Des bateaux de papier descendent la rue",
        "[00:04.50]<00:04.50>Nobody <00:05.10>asks <00:05.60>them <00:05.90>where<00:06.90>",
        "[bg:]<00:06.20>where <00:06.70>do <00:07.00>they <00:07.40>go<00:08.60>",
        "[00:07.60]<00:07.60>Stay<00:11.20>",
        "[00:11.60]<00:11.60>One <00:11.75>two <00:11.90>three <00:12.05>lamps <00:12.20>and <00:12.35>a <00:12.45>cat<00:12.90>",
        "[00:13.40]<00:13.40>Walls <00:14.20>that <00:14.50>run <00:14.90>along <00:15.50>the <00:15.70>river<00:16.80>",
        "[00:17.60]A line with its own stamp alone",
        "[00:21.00]<00:21.00>Good <00:21.60>night<00:23.40>",
    )

    private val SUNG = listOf(
        "I left my umbrella at the corner shop",
        "And the rain came over the hill at noon",
        "All the buses were full of wet coats",
        "So I walked by the wall of the mill",
        "There was tea on the stove when I came",
        "And a note on the door in blue ink",
        "You had gone to the pier with the dog",
        "To look at the boats as they came in",
        "I put on my boots and I ran down",
        "Past the school and the yard and the well",
        "The wind had a taste of salt and tin",
        "And the gulls sat in rows on the rail",
        "You were there with your hat in your hand",
        "And the dog had a stick and a shell",
        "We stood for a while and said not much",
        "Then we took the long way back to town",
    )

    private val HEBREW_WORDS = listOf(
        "גשם ירד בשנת 1987 על העיר",
        "סירות נייר ברחוב",
        "לילה טוב",
    )

    private val ARABIC_WORDS = listOf(
        "قا|رب ورق في الش|ارع",
        "ليلة سعي|دة",
    )

    private val THAI_WORDS = listOf(
        "เรือ|กระดาษ|ลอย|ไป|ตาม|ถนน",
        "ฝน|ตก|ทั้ง|คืน",
        "ราตรี|สวัสดิ์",
    )

    private val JAPANESE_WORDS = listOf(
        "紙|の|船|が|街|を|下る",
        "誰|も|行き先|を|聞か|ない",
        "おやすみ",
    )

    private val JAPANESE_READINGS = listOf(
        "[ro:]<00:00.00>kami <00:00.57>no <00:01.14>fune <00:01.71>ga <00:02.28>machi <00:02.85>wo <00:03.42>kudaru<00:04.00>",
        "[ro:]daremo yukisaki wo kikanai",
        "[ro:]oyasumi",
    )

    private val VOICES = listOf(
        "[00:01.00]<00:01.00>Wait <00:01.50>for <00:01.90>me<00:02.60>",
        "[bg:]<00:01.60>by <00:01.90>the <00:02.10>gate<00:02.80>",
        "[bg:]<00:03.20>by <00:03.50>the <00:03.70>wall<00:04.60>",
        "[tr:]รอฉันที่ประตู",
        "[00:05.00]When the last tram has gone and the lamps burn low we count the windows still awake and walk the long way round the harbour until morning",
        "[ro:]wen za last tram haz gon and za lamps burn lo wi kaunt za windoz",
        "[bg:]all the way round, all the way round, and never once in a hurry",
        "[tr:]Quand le dernier tram est parti nous comptons les vitres encore claires",
        "[00:12.00]<00:12.00>Good <00:12.60>night<00:13.80>",
    )

    private val CUT_WORD = listOf(
        "The Unterwasserlaternenwerkstattfensterputzergeselle sings",
        "Good night",
    )

    private val MIXED_WORDS = listOf(
        "ปั้น|ฝันDJ|คืนนี้",
        "My radio على الموجة",
        "أغنية مع DJ",
    )

    private val MIXED_VOICES = listOf(
        "[bg:]<00:01.30>by <00:01.60>the <00:01.90>gate<00:02.60>",
        "[bg:]<00:05.00>all <00:05.30>night <00:05.60>long<00:06.40>",
        "[bg:]<00:09.30>in <00:09.60>the <00:09.90>dark<00:10.70>",
    )

    private val MOON_WORDS = listOf(
        "The 🌙 hangs over the quay",
        "🌙 Every boat lies still",
        "Set a lamp by the door 🌙",
    )

    private fun voiced(song: String, voices: List<String>): String = song.lines().zip(voices) { l, v -> "$l\n$v" }.joinToString("\n")

    private fun plainCopies(lines: List<String>) = List(COPIES) { lines.joinToString("\n") }.joinToString("\n\n")

    val DEMO = "[ti:demo]\n" + timed(listOf("Rain on the window", "Every street goes quiet", "A lyric line that runs on past the right edge of the row"), seconds(0, 5, 10))

    val MOON = sung(MOON_WORDS)

    val SHAPES: Map<String, String> = linkedMapOf(
        "short" to "[ti:demo]\n" + timed(SHORT) { EARLY[it] * SECOND },
        "long" to timed(LONG) { EARLY[it] * SECOND },
        "cjk" to timed(CJK) { EARLY[it] * SECOND },
        "accent" to timed(ACCENT) { EARLY[it] * SECOND },
        "before" to timed(SHORT.take(BEFORE_LINES)) { BEFORE_FROM_MS + it * BEFORE_STEP_MS },
        "idtag" to "[ar:demo]\n[ti:demo]\n[al:demo]\n[by:demo]\n[offset:0]\n[length:03:00]",
        "plain" to "[ar:demo]\n[ti:demo]\n" + PLAIN.joinToString("\n\n") { it.joinToString("\n") },
        "he" to timed(HEBREW) { it * RTL_STEP_MS },
        "hepoint" to timed(POINTED) { it * RTL_STEP_MS },
        "heplain" to plainCopies(HEBREW),
        "ar" to timed(ARABIC) { it * RTL_STEP_MS },
        "arend" to timed(ARABIC) { it * RTL_END_STEP_MS },
        "arplain" to plainCopies(ARABIC),
        "armix" to timed(MIXED) { it * RTL_STEP_MS },
        "arlong" to timed(ARABIC_LONG) { it * RTL_STEP_MS },
        "harakat" to timed(HARAKAT) { it * RTL_STEP_MS },
        "sorani" to timed(SORANI) { it * RTL_STEP_MS },
        "words" to WORDS.joinToString("\n"),
        "sung" to sung(SUNG),
        "lines" to timed(SUNG) { it * SUNG_STEP_MS },
        "hewords" to sung(HEBREW_WORDS),
        "thwords" to sung(THAI_WORDS),
        "jawords" to voiced(sung(JAPANESE_WORDS), JAPANESE_READINGS),
        "cutword" to sung(CUT_WORD),
        "arwords" to sung(ARABIC_WORDS),
        "voices" to VOICES.joinToString("\n"),
        "mixwords" to voiced(sung(MIXED_WORDS), MIXED_VOICES),
    )
}
