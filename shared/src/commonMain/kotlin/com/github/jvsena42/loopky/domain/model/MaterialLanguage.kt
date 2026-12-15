package com.github.jvsena42.loopky.domain.model

/**
 * The language some study material is written in, with one worked example of cards in it.
 *
 * A small model answers in the language of its example whatever it is told: with an English one it
 * wrote English questions about Chinese, Korean and German text. So the example follows the
 * material, and an unrecognised language gets the English one.
 */
enum class MaterialLanguage(internal val material: String, internal val cards: String) {
    English(
        "Mount Kenya is 5,199 m high and was first climbed in 1899.",
        "How high is Mount Kenya? | 5,199 m\nWhen was Mount Kenya first climbed? | 1899",
    ),
    Portuguese(
        "O monte Quênia tem 5.199 m de altura e foi escalado pela primeira vez em 1899.",
        "Qual é a altura do monte Quênia? | 5.199 m\n" +
            "Quando o monte Quênia foi escalado pela primeira vez? | 1899",
    ),
    German(
        "Der Mount Kenya ist 5.199 m hoch und wurde 1899 erstmals bestiegen.",
        "Wie hoch ist der Mount Kenya? | 5.199 m\nWann wurde der Mount Kenya erstmals bestiegen? | 1899",
    ),
    Spanish(
        "El monte Kenia mide 5199 m y fue escalado por primera vez en 1899.",
        "¿Cuánto mide el monte Kenia? | 5199 m\n¿Cuándo fue escalado por primera vez el monte Kenia? | 1899",
    ),
    French(
        "Le mont Kenya culmine à 5199 m et a été gravi pour la première fois en 1899.",
        "Quelle est l'altitude du mont Kenya ? | 5199 m\n" +
            "Quand le mont Kenya a-t-il été gravi pour la première fois ? | 1899",
    ),
    Italian(
        "Il monte Kenya è alto 5199 m e fu scalato per la prima volta nel 1899.",
        "Quanto è alto il monte Kenya? | 5199 m\nQuando fu scalato per la prima volta il monte Kenya? | 1899",
    ),
    Vietnamese(
        "Núi Kenya cao 5.199 m và được chinh phục lần đầu năm 1899.",
        "Núi Kenya cao bao nhiêu? | 5.199 m\nNúi Kenya được chinh phục lần đầu năm nào? | 1899",
    ),
    Japanese(
        "ケニア山は標高5199メートルで、1899年に初めて登頂された。",
        "ケニア山の標高は？ | 5199メートル\nケニア山が初めて登頂されたのはいつ？ | 1899年",
    ),
    Korean(
        "케냐산은 높이가 5,199m이며 1899년에 처음 등정되었다.",
        "케냐산의 높이는? | 5,199m\n케냐산이 처음 등정된 해는? | 1899년",
    ),
    SimplifiedChinese(
        "肯尼亚山海拔5199米，1899年首次有人登顶。",
        "肯尼亚山的海拔是多少？ | 5199米\n肯尼亚山哪一年首次有人登顶？ | 1899年",
    ),
    TraditionalChinese(
        "肯亞山海拔5199公尺，1899年首次有人登頂。",
        "肯亞山的海拔是多少？ | 5199公尺\n肯亞山哪一年首次有人登頂？ | 1899年",
    ),
    ;

    companion object {
        fun of(text: String): MaterialLanguage {
            val letters = text.filter { it.isLetter() }
            if (letters.isEmpty()) return English
            fun share(test: (Char) -> Boolean) = letters.count(test).toDouble() / letters.length
            return when {
                share { it in KANA } > KANA_SHARE -> Japanese
                share { it in HANGUL } > SCRIPT_SHARE -> Korean
                share { it in HAN } > SCRIPT_SHARE ->
                    if (letters.count { it in TRADITIONAL } > letters.count { it in SIMPLIFIED }) {
                        TraditionalChinese
                    } else {
                        SimplifiedChinese
                    }
                share { it in VIETNAMESE } > VIETNAMESE_SHARE -> Vietnamese
                else -> latin(text)
            }
        }

        /** By the commonest small words. A bare word list has none, and needs no example language. */
        private fun latin(text: String): MaterialLanguage {
            val words = text.lowercase().split(NOT_A_LETTER).filter { it.isNotEmpty() }
            val scores = SMALL_WORDS.mapValues { (_, small) -> words.count { it in small } }
            val best = scores.maxBy { it.value }
            return if (best.value == 0) English else best.key
        }

        private val KANA = '\u3040'..'\u30FF'
        private val HANGUL = '\uAC00'..'\uD7AF'
        private val HAN = '\u4E00'..'\u9FFF'
        private const val KANA_SHARE = 0.1
        private const val SCRIPT_SHARE = 0.4
        private const val VIETNAMESE_SHARE = 0.06
        private const val VIETNAMESE = "ăđơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ"

        /** Common characters written differently in the two, paired by position. */
        private const val TRADITIONAL = "國學會來時說個們為對發經這長開關東車書見門問間電話語讀寫馬鳥魚點無與從後過還進種臺灣亞頂"
        private const val SIMPLIFIED = "国学会来时说个们为对发经这长开关东车书见门问间电话语读写马鸟鱼点无与从后过还进种台湾亚顶"

        private val NOT_A_LETTER = Regex("""[^\p{L}]+""")
        private val SMALL_WORDS = mapOf(
            English to setOf("the", "of", "and", "is", "was", "to", "by", "with", "from", "are", "it", "which"),
            Portuguese to setOf("o", "os", "da", "do", "em", "um", "uma", "não", "foi", "são", "que", "com", "pela", "ao"),
            German to setOf("der", "die", "das", "und", "ist", "von", "den", "wurde", "ein", "eine", "mit", "im", "zu"),
            Spanish to setOf("el", "los", "las", "del", "y", "en", "una", "fue", "que", "con", "por", "se", "es", "su"),
            French to setOf("le", "les", "des", "du", "et", "est", "une", "dans", "qui", "par", "a", "au", "sur", "il"),
            Italian to setOf("il", "di", "che", "è", "della", "del", "e", "un", "nel", "con", "gli", "fu", "sono", "per"),
        )
    }
}
