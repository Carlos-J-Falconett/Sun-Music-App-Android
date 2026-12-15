package com.sunmusic.app.core.metadata

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.sunmusic.app.core.model.Track
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Abstraction over on-device neural language identification (Google ML Kit) so unit tests can
 * exercise deterministic fallbacks or supply a fake identifier cleanly.
 */
interface TextLanguageIdentifier {
    /**
     * Identifies the primary language of [text], returning a pair of (human-readable language name,
     * confidence 0..1) if confidence >= [minConfidence], or null if undetermined.
     */
    suspend fun identify(text: String, minConfidence: Float): Pair<String, Float>? =
        identifyCandidates(text, minConfidence).firstOrNull()

    /**
     * Returns all identified candidate languages with confidence >= [minConfidence], ordered by
     * descending confidence.
     */
    suspend fun identifyCandidates(text: String, minConfidence: Float): List<Pair<String, Float>>
}

/**
 * Google ML Kit offline neural language identifier (100+ languages including Latin, East Asian,
 * South Asian, Middle Eastern, Cyrillic, and romanized scripts like ja-Latn / hi-Latn / zh-Latn).
 * Safely catches runtime/init errors on environments without native libs and returns empty so the
 * deterministic script/lexicon analyzer seamlessly handles fallback.
 */
class MlKitLanguageIdentifier : TextLanguageIdentifier {
    @Volatile
    private var client: LanguageIdentifier? = null
    @Volatile
    private var unavailable = false

    private fun getOrCreateClient(): LanguageIdentifier? {
        if (unavailable) return null
        client?.let { return it }
        return synchronized(this) {
            if (unavailable) return null
            client?.let { return it }
            runCatching {
                val options = LanguageIdentificationOptions.Builder()
                    .setConfidenceThreshold(0.20f)
                    .build()
                LanguageIdentification.getClient(options).also { client = it }
            }.onFailure {
                unavailable = true
            }.getOrNull()
        }
    }

    override suspend fun identifyCandidates(text: String, minConfidence: Float): List<Pair<String, Float>> {
        val sample = text.trim().take(2_000)
        if (sample.length < 3) return emptyList()
        val idClient = getOrCreateClient() ?: return emptyList()
        return runCatching {
            suspendCancellableCoroutine { cont ->
                idClient.identifyPossibleLanguages(sample)
                    .addOnSuccessListener { candidates ->
                        if (!cont.isActive) return@addOnSuccessListener
                        val bestByName = LinkedHashMap<String, Float>()
                        for (cand in candidates) {
                            if (cand.languageTag == LanguageIdentifier.UNDETERMINED_LANGUAGE_TAG) continue
                            if (cand.confidence < minConfidence) continue
                            val langName = MetadataTextAnalyzer.codeToLanguage(cand.languageTag) ?: continue
                            val existing = bestByName[langName]
                            if (existing == null || cand.confidence > existing) {
                                bestByName[langName] = cand.confidence
                            }
                        }
                        cont.resume(
                            bestByName.entries
                                .sortedByDescending { it.value }
                                .map { it.key to it.value }
                        )
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                    .addOnCanceledListener {
                        if (cont.isActive) cont.resume(emptyList())
                    }
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * Shared text normalization, matching, genre canonicalization, and worldwide offline language
 * detection utilities (covering 100+ languages across Latin, CJK, Hangul, Kana, Indic, Arabic,
 * Persian, Cyrillic, Greek, Hebrew, Southeast Asian, and romanized scripts).
 */
object MetadataTextAnalyzer {

    private val COMBINING_MARKS = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val WORD_REGEX = Regex("""[\p{L}']+""")
    private val LRC_TAG_REGEX = Regex("""\[[^\]]*\]|<[^>]*>""")
    private val BCP47_CODE_REGEX = Regex("""^[a-zA-Z]{2,3}(?:[-_][a-zA-Z0-9]{2,4})*$""")

    private val LYRICS_SECTION_LINE_REGEX = Regex(
        """^\s*(?:verse|chorus|pre-?chorus|post-?chorus|bridge|intro|outro|hook|refrain|interlude|instrumental|solo|estribillo|coro|puente|verso|couplet|refrão|refrao|part|skit)(?:\s+\d+)?\s*:?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val LYRICS_CREDIT_LINE_REGEX = Regex(
        """^\s*(?:writer\(s\)|written\s+by|composed\s+by|produced\s+by|lyrics\s+powered\s+by|paroles\s+de|letra\s+de)\b.*$""",
        RegexOption.IGNORE_CASE
    )
    private val SHORT_PARENS_ADLIB_REGEX = Regex("""\([^)]{1,24}\)""")

    private val VOCALIZE_INTERJECTIONS = setOf(
        "oh", "ooh", "oooh", "ah", "ahh", "aah", "eh", "uh", "uhh", "mm", "mmm", "hmm", "hmmm",
        "ha", "haha", "hahaha", "la", "lalala", "na", "nanana", "da", "ba", "ye", "yea", "yeah",
        "yeh", "hey", "yo", "ay", "ayy", "ayyy", "woah", "whoa", "woo", "wooo", "skrrt", "brr",
        "pa", "ra", "ta", "uh-huh", "mm-hmm", "ya", "yah", "ey", "eyy", "o", "a", "e", "u", "x2", "x3", "x4"
    )

    private val TITLE_PARENS_CLUTTER = Regex(
        """\s*[\(\[](?:feat\.?|ft\.?|featuring|with|remaster(?:ed)?|deluxe|bonus|explicit|clean|radio\s+edit|single\s+version|album\s+version|original\s+mix|official\s+audio|official\s+video|lyric\s+video|version|edit|tv\s+size|tv\s+ver\.?|movie\s+ver\.?|from\s+the\s+first\s+take|\d{4}\s*remaster(?:ed)?|remasterizado)[^\)\]]*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val TITLE_DASH_CLUTTER = Regex(
        """\s+[-–—]\s+(?:\d{4}\s+)?(?:remaster(?:ed)?|remasterizado|radio\s+edit|single\s+version|album\s+version|explicit|clean|bonus\s+track|live(?:\s+at\b.*)?|deluxe(?:\s+edition)?|from\s+.*)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val ARTIST_FEAT_SUFFIX = Regex(
        """\s+(?:feat\.?|ft\.?|featuring|with|x)\s+.*$""",
        RegexOption.IGNORE_CASE
    )

    private val FALSE_POSITIVE_PHRASES = setOf(
        "la la", "la la land", "el dorado", "el paso", "los angeles", "las vegas",
        "san francisco", "san diego", "san antonio", "santa monica", "santa claus",
        "deja vu", "de niro", "le freak", "al green", "al capone", "intro", "outro",
        "interlude", "sun music", "mi casa", "que sera", "bon voyage", "cest la vie",
        "c'est la vie", "encore", "chandelier", "rendezvous", "fuego"
    )

    private val PLACEHOLDER_LANGUAGES = setOf(
        "", "unknown", "unknown language", "unknown genre", "other", "none", "n/a",
        "misc", "general", "genre", "undefined", "-", "null", "und", "xxx", "mul", "qaa", "qab", "mis"
    )

    private val UNDETERMINED_CODES = setOf("", "und", "mul", "qaa", "qab", "mis", "xxx", "unknown", "none", "null")

    private val LANGUAGE_DISPLAY_ALIASES = mapOf(
        "english" to "English", "inglés" to "English", "ingles" to "English",
        "spanish" to "Spanish", "español" to "Spanish", "espanol" to "Spanish", "castellano" to "Spanish", "castilian" to "Spanish",
        "japanese" to "Japanese", "日本語" to "Japanese", "nihongo" to "Japanese",
        "korean" to "Korean", "한국어" to "Korean", "한국말" to "Korean", "hangugo" to "Korean",
        "chinese" to "Chinese", "中文" to "Chinese", "汉语" to "Chinese", "漢語" to "Chinese", "mandarin" to "Chinese", "putonghua" to "Chinese",
        "cantonese" to "Chinese",
        "hindi" to "Hindi", "हिन्दी" to "Hindi", "हिंदी" to "Hindi",
        "french" to "French", "français" to "French", "francais" to "French",
        "portuguese" to "Portuguese", "português" to "Portuguese", "portugues" to "Portuguese",
        "german" to "German", "deutsch" to "German",
        "italian" to "Italian", "italiano" to "Italian",
        "russian" to "Russian", "русский" to "Russian",
        "arabic" to "Arabic", "العربية" to "Arabic",
        "punjabi" to "Punjabi", "ਪੰਜਾਬੀ" to "Punjabi",
        "bengali" to "Bengali", "বাংলা" to "Bengali",
        "tamil" to "Tamil", "தமிழ்" to "Tamil",
        "telugu" to "Telugu", "తెలుగు" to "Telugu",
        "marathi" to "Marathi", "gujarati" to "Gujarati", "kannada" to "Kannada", "malayalam" to "Malayalam",
        "urdu" to "Urdu", "اردو" to "Urdu",
        "persian" to "Persian", "farsi" to "Persian", "فارسی" to "Persian",
        "turkish" to "Turkish", "türkçe" to "Turkish", "turkce" to "Turkish",
        "thai" to "Thai", "ไทย" to "Thai",
        "vietnamese" to "Vietnamese", "tiếng việt" to "Vietnamese",
        "indonesian" to "Indonesian", "bahasa indonesia" to "Indonesian",
        "malay" to "Malay", "bahasa melayu" to "Malay",
        "tagalog" to "Tagalog", "filipino" to "Tagalog",
        "dutch" to "Dutch", "nederlands" to "Dutch",
        "swedish" to "Swedish", "svenska" to "Swedish",
        "norwegian" to "Norwegian", "norsk" to "Norwegian",
        "danish" to "Danish", "dansk" to "Danish",
        "finnish" to "Finnish", "suomi" to "Finnish",
        "polish" to "Polish", "polski" to "Polish",
        "ukrainian" to "Ukrainian", "українська" to "Ukrainian",
        "czech" to "Czech", "čeština" to "Czech",
        "romanian" to "Romanian", "română" to "Romanian",
        "hungarian" to "Hungarian", "magyar" to "Hungarian",
        "greek" to "Greek", "ελληνικά" to "Greek",
        "hebrew" to "Hebrew", "עברית" to "Hebrew",
        "catalan" to "Catalan", "català" to "Catalan",
        "swahili" to "Swahili", "latin" to "Latin",
        "instrumental" to "Instrumental", "inst" to "Instrumental", "no lyrics" to "Instrumental",
        "no linguistic content" to "Instrumental", "none (instrumental)" to "Instrumental"
    )

    // Comprehensive ISO-639-1 / ISO-639-2 / ISO-639-3 / BCP-47 language code map; any other valid
    // ISO code automatically resolves via Locale.forLanguageTag(...) so all 100+ ML Kit & MusicBrainz
    // languages are supported cleanly.
    internal val ISO_CODE_TO_LANGUAGE = mapOf(
        // Major global languages
        "eng" to "English", "en" to "English",
        "spa" to "Spanish", "es" to "Spanish",
        "jpn" to "Japanese", "ja" to "Japanese", "jp" to "Japanese",
        "kor" to "Korean", "ko" to "Korean", "kr" to "Korean",
        "zho" to "Chinese", "chi" to "Chinese", "cmn" to "Chinese", "yue" to "Chinese", "wuu" to "Chinese", "zh" to "Chinese",
        "hin" to "Hindi", "hi" to "Hindi",
        "fra" to "French", "fre" to "French", "fr" to "French",
        "por" to "Portuguese", "pt" to "Portuguese",
        "deu" to "German", "ger" to "German", "de" to "German",
        "ita" to "Italian", "it" to "Italian",
        "rus" to "Russian", "ru" to "Russian",
        "ara" to "Arabic", "ar" to "Arabic",
        // South Asian
        "pan" to "Punjabi", "pa" to "Punjabi",
        "ben" to "Bengali", "bn" to "Bengali",
        "tam" to "Tamil", "ta" to "Tamil",
        "tel" to "Telugu", "te" to "Telugu",
        "mar" to "Marathi", "mr" to "Marathi",
        "guj" to "Gujarati", "gu" to "Gujarati",
        "kan" to "Kannada", "kn" to "Kannada",
        "mal" to "Malayalam", "ml" to "Malayalam",
        "urd" to "Urdu", "ur" to "Urdu",
        "nep" to "Nepali", "ne" to "Nepali",
        "sin" to "Sinhala", "si" to "Sinhala",
        // Southeast & East Asian
        "tha" to "Thai", "th" to "Thai",
        "vie" to "Vietnamese", "vi" to "Vietnamese",
        "ind" to "Indonesian", "id" to "Indonesian",
        "msa" to "Malay", "may" to "Malay", "ms" to "Malay",
        "tgl" to "Tagalog", "fil" to "Tagalog", "tl" to "Tagalog",
        "mya" to "Burmese", "bur" to "Burmese", "my" to "Burmese",
        "khm" to "Khmer", "km" to "Khmer",
        "lao" to "Lao", "lo" to "Lao",
        "mon" to "Mongolian", "mn" to "Mongolian",
        // Middle East & Caucasus
        "fas" to "Persian", "per" to "Persian", "fa" to "Persian",
        "tur" to "Turkish", "tr" to "Turkish",
        "heb" to "Hebrew", "he" to "Hebrew", "iw" to "Hebrew",
        "kur" to "Kurdish", "ku" to "Kurdish",
        "aze" to "Azerbaijani", "az" to "Azerbaijani",
        "hye" to "Armenian", "arm" to "Armenian", "hy" to "Armenian",
        "kat" to "Georgian", "geo" to "Georgian", "ka" to "Georgian",
        "kaz" to "Kazakh", "kk" to "Kazakh",
        "uzb" to "Uzbek", "uz" to "Uzbek",
        // European
        "nld" to "Dutch", "dut" to "Dutch", "nl" to "Dutch",
        "swe" to "Swedish", "sv" to "Swedish",
        "nor" to "Norwegian", "nob" to "Norwegian", "nno" to "Norwegian", "no" to "Norwegian", "nb" to "Norwegian", "nn" to "Norwegian",
        "dan" to "Danish", "da" to "Danish",
        "fin" to "Finnish", "fi" to "Finnish",
        "isl" to "Icelandic", "ice" to "Icelandic", "is" to "Icelandic",
        "pol" to "Polish", "pl" to "Polish",
        "ukr" to "Ukrainian", "uk" to "Ukrainian",
        "ces" to "Czech", "cze" to "Czech", "cs" to "Czech",
        "slk" to "Slovak", "slo" to "Slovak", "sk" to "Slovak",
        "ron" to "Romanian", "rum" to "Romanian", "ro" to "Romanian",
        "hun" to "Hungarian", "hu" to "Hungarian",
        "ell" to "Greek", "gre" to "Greek", "el" to "Greek",
        "bul" to "Bulgarian", "bg" to "Bulgarian",
        "hrv" to "Croatian", "hr" to "Croatian",
        "srp" to "Serbian", "sr" to "Serbian",
        "bos" to "Bosnian", "bs" to "Bosnian",
        "slv" to "Slovenian", "sl" to "Slovenian",
        "lit" to "Lithuanian", "lt" to "Lithuanian",
        "lav" to "Latvian", "lv" to "Latvian",
        "est" to "Estonian", "et" to "Estonian",
        "cat" to "Catalan", "ca" to "Catalan",
        "eus" to "Basque", "baq" to "Basque", "eu" to "Basque",
        "glg" to "Galician", "gl" to "Galician",
        "gle" to "Irish", "ga" to "Irish",
        "cym" to "Welsh", "wel" to "Welsh", "cy" to "Welsh",
        "sqi" to "Albanian", "alb" to "Albanian", "sq" to "Albanian",
        // African
        "swa" to "Swahili", "sw" to "Swahili",
        "yor" to "Yoruba", "yo" to "Yoruba",
        "ibo" to "Igbo", "ig" to "Igbo",
        "hau" to "Hausa", "ha" to "Hausa",
        "zul" to "Zulu", "zu" to "Zulu",
        "afr" to "Afrikaans", "af" to "Afrikaans",
        "amh" to "Amharic", "am" to "Amharic",
        "som" to "Somali", "so" to "Somali",
        // Classical / Non-linguistic
        "lat" to "Latin", "la" to "Latin",
        "zxx" to "Instrumental"
    )

    // Unambiguous artist country codes used ONLY as a low-priority tie-breaker (never overrides
    // lyrics, MusicBrainz Work, non-Latin script, regional genre/tags, non-English titles, or album peers).
    private val COUNTRY_TO_LANGUAGE = mapOf(
        "US" to "English", "GB" to "English", "AU" to "English", "NZ" to "English", "IE" to "English", "JM" to "English",
        "MX" to "Spanish", "ES" to "Spanish", "AR" to "Spanish", "CO" to "Spanish",
        "CL" to "Spanish", "PE" to "Spanish", "VE" to "Spanish", "PR" to "Spanish",
        "DO" to "Spanish", "UY" to "Spanish", "EC" to "Spanish", "GT" to "Spanish",
        "CR" to "Spanish", "PA" to "Spanish", "CU" to "Spanish", "BO" to "Spanish",
        "PY" to "Spanish", "SV" to "Spanish", "HN" to "Spanish", "NI" to "Spanish",
        "JP" to "Japanese",
        "KR" to "Korean",
        "CN" to "Chinese", "TW" to "Chinese", "HK" to "Chinese",
        "IN" to "Hindi",
        "TH" to "Thai",
        "VN" to "Vietnamese",
        "ID" to "Indonesian",
        "PH" to "Tagalog",
        "BR" to "Portuguese", "PT" to "Portuguese",
        "FR" to "French",
        "IT" to "Italian",
        "DE" to "German", "AT" to "German",
        "NL" to "Dutch",
        "SE" to "Swedish", "NO" to "Norwegian", "DK" to "Danish", "FI" to "Finnish", "IS" to "Icelandic",
        "RU" to "Russian", "UA" to "Ukrainian",
        "PL" to "Polish", "CZ" to "Czech", "SK" to "Slovak", "HU" to "Hungarian", "RO" to "Romanian",
        "GR" to "Greek", "IL" to "Hebrew",
        "TR" to "Turkish", "IR" to "Persian",
        "EG" to "Arabic", "SA" to "Arabic", "LB" to "Arabic", "MA" to "Arabic", "AE" to "Arabic"
    )

    // Weighted word lexicons across European + Romanized Asian/Global languages
    private val LEXICON: Map<String, Map<String, Int>> = mapOf(
        "English" to mapOf(
            "the" to 3, "you" to 3, "your" to 3, "yours" to 3, "that" to 3, "this" to 3, "with" to 3, "from" to 3,
            "have" to 3, "they" to 3, "their" to 3, "there" to 3, "where" to 3, "when" to 3, "what" to 3, "which" to 3,
            "would" to 3, "could" to 3, "should" to 3, "don't" to 3, "i'm" to 3, "can't" to 3, "we're" to 3,
            "you're" to 3, "they're" to 3, "it's" to 3, "that's" to 3, "there's" to 3, "here's" to 3, "what's" to 3,
            "who's" to 3, "he's" to 3, "she's" to 3, "let's" to 3, "i've" to 3, "you've" to 3, "we've" to 3,
            "i'll" to 3, "you'll" to 3, "we'll" to 3, "i'd" to 3, "you'd" to 3, "won't" to 3, "didn't" to 3,
            "doesn't" to 3, "isn't" to 3, "aren't" to 3, "wasn't" to 3, "weren't" to 3, "haven't" to 3, "ain't" to 3,
            "couldn't" to 3, "wouldn't" to 3, "shouldn't" to 3, "gonna" to 3, "wanna" to 3, "gotta" to 3, "kinda" to 3,
            "and" to 2, "just" to 2, "know" to 2, "like" to 2, "never" to 2, "been" to 2, "heart" to 2,
            "night" to 2, "love" to 2, "about" to 2, "through" to 2, "before" to 2, "after" to 2, "without" to 3,
            "again" to 2, "always" to 2, "every" to 2, "everything" to 3, "nothing" to 3, "something" to 3,
            "someone" to 3, "everyone" to 3, "nobody" to 3, "somebody" to 3, "forever" to 2, "together" to 3,
            "tonight" to 3, "today" to 3, "tomorrow" to 3, "yesterday" to 3, "morning" to 2, "midnight" to 2,
            "because" to 3, "around" to 2, "down" to 2, "away" to 2, "back" to 2, "feel" to 2, "want" to 2,
            "need" to 2, "make" to 2, "take" to 2, "eyes" to 2, "time" to 2, "life" to 2, "world" to 2,
            "she" to 2, "her" to 2, "his" to 2, "him" to 2, "our" to 2, "out" to 2, "into" to 2, "over" to 2,
            "under" to 2, "inside" to 2, "outside" to 2, "behind" to 2, "between" to 3, "still" to 2, "only" to 2,
            "really" to 3, "maybe" to 2, "remember" to 2, "forget" to 2, "broken" to 2, "lonely" to 2, "sorry" to 2,
            "please" to 2, "goodbye" to 2, "waiting" to 2, "falling" to 2, "running" to 2, "dancing" to 2,
            "crying" to 2, "trying" to 2, "dreaming" to 2, "thinking" to 2, "feeling" to 2, "holding" to 2,
            "looking" to 2, "coming" to 2, "going" to 2, "leaving" to 2, "staying" to 2, "saying" to 2,
            "are" to 2, "was" to 2, "were" to 2, "will" to 2, "all" to 1, "for" to 1, "not" to 2, "but" to 2,
            "my" to 2, "we" to 2, "of" to 1, "is" to 1, "it" to 1, "i" to 1
        ),
        "Spanish" to mapOf(
            "estoy" to 3, "estás" to 3, "estas" to 2, "está" to 2, "están" to 3, "estaba" to 3, "eres" to 3, "soy" to 3, "somos" to 3,
            "quiero" to 3, "quieres" to 3, "quiere" to 3, "quería" to 3, "tengo" to 3, "tienes" to 3, "tiene" to 3, "tenía" to 3,
            "puedo" to 3, "puedes" to 3, "puede" to 3, "siento" to 3, "sientes" to 3, "siente" to 3, "contigo" to 3, "conmigo" to 3,
            "siempre" to 3, "también" to 3, "tambien" to 3, "corazón" to 3, "corazon" to 3,
            "mañana" to 3, "manana" to 3, "canción" to 3, "cancion" to 3, "perdón" to 3, "perdon" to 3,
            "pasión" to 3, "pasion" to 3, "razón" to 3, "razon" to 3, "ilusión" to 3, "ilusion" to 3,
            "noche" to 3, "noches" to 3, "anoche" to 3, "madrugada" to 3, "cuando" to 3, "cuándo" to 3, "donde" to 3, "dónde" to 3,
            "quien" to 3, "quién" to 3, "quienes" to 3, "porque" to 2, "porqué" to 3, "pero" to 3, "aunque" to 3, "mientras" to 3,
            "más" to 3, "mas" to 1, "así" to 3, "asi" to 2, "aquí" to 3, "aqui" to 2, "ahora" to 3, "todavía" to 3, "todavia" to 3,
            "hoy" to 3, "ayer" to 3, "muy" to 3, "nadie" to 3, "alguien" to 3, "nada" to 2, "algo" to 2, "jamás" to 3, "jamas" to 3,
            "nunca" to 2, "todo" to 2, "toda" to 2, "todos" to 2, "todas" to 2, "sin" to 3, "hacia" to 3,
            "hasta" to 3, "desde" to 2, "entre" to 2, "sobre" to 2, "ojalá" to 3, "ojala" to 3, "quizás" to 3, "quizas" to 3,
            "nosotros" to 3, "ustedes" to 3, "ellos" to 3, "ellas" to 3, "ella" to 3, "él" to 3,
            "tú" to 3, "yo" to 3, "mí" to 3, "mis" to 3, "tus" to 3, "sus" to 3, "los" to 3, "las" to 3,
            "del" to 2, "el" to 2, "la" to 1, "lo" to 1, "le" to 1, "un" to 1, "una" to 1, "unos" to 3, "unas" to 3,
            "de" to 1, "en" to 1, "es" to 1, "al" to 1, "su" to 1, "son" to 2, "han" to 2,
            "que" to 2, "qué" to 3, "con" to 2, "por" to 1, "para" to 1, "como" to 1, "cómo" to 3,
            "voy" to 3, "vas" to 3, "vamos" to 3, "fui" to 3, "fue" to 3, "era" to 2, "será" to 3, "hay" to 3, "hubo" to 3,
            "veo" to 3, "ves" to 2, "hace" to 3, "haces" to 3, "hago" to 3, "hecho" to 3, "dice" to 3, "dices" to 3, "digo" to 3, "dijo" to 3,
            "sabe" to 3, "sabes" to 3, "sé" to 3, "viene" to 3, "vienes" to 3, "pasa" to 3, "pasó" to 3, "queda" to 3, "quédate" to 3,
            "llama" to 3, "llamas" to 3, "llamo" to 3, "duele" to 3, "extraño" to 3, "olvido" to 3, "olvides" to 3, "pienso" to 3, "piensas" to 3,
            "solo" to 2, "sola" to 3, "sólo" to 3, "vida" to 1, "amor" to 1, "alma" to 2, "ojos" to 3, "ojitos" to 3, "cielo" to 3,
            "tiempo" to 3, "mundo" to 2, "fuego" to 3, "lluvia" to 3, "beso" to 3, "besos" to 3, "labios" to 3,
            "bésame" to 3, "dime" to 3, "mira" to 3, "sigue" to 3, "vuelve" to 3, "olvida" to 3, "espera" to 3, "escucha" to 3,
            "sueño" to 3, "sueños" to 3, "niña" to 3, "niño" to 3, "español" to 3, "música" to 3, "mamá" to 3, "papá" to 3, "mami" to 3, "papi" to 3,
            "días" to 3, "frío" to 3, "vacío" to 3, "latino" to 2, "baila" to 3, "bailar" to 3, "bailando" to 3, "perreo" to 3, "bellakeo" to 3,
            "bonito" to 3, "bonita" to 3, "lindo" to 3, "linda" to 3, "lindos" to 3, "hermosa" to 3, "hermoso" to 3, "bella" to 2,
            "loco" to 2, "loca" to 3, "triste" to 2, "feliz" to 3, "enamorado" to 3, "enamorada" to 3, "perdido" to 3, "perdida" to 3,
            "bueno" to 3, "buena" to 3, "malo" to 2, "mala" to 2, "chica" to 3, "chico" to 3, "mujer" to 3, "hombre" to 3,
            "bebé" to 3, "dios" to 3, "reina" to 3, "rey" to 2, "calle" to 3, "playa" to 3, "vacaciones" to 3, "fiesta" to 3,
            "viento" to 3, "flores" to 3, "flor" to 2, "luz" to 2, "sombra" to 3, "sangre" to 3, "lágrimas" to 3, "sonrisa" to 3,
            "miedo" to 3, "dolor" to 3, "culpa" to 2, "mentira" to 3, "verdad" to 3, "historia" to 3, "promesa" to 3,
            "recuerdo" to 3, "recuerdos" to 3, "camino" to 3, "destino" to 2, "secreto" to 3, "silencio" to 3,
            "llorar" to 3, "llorando" to 3, "soñar" to 3, "soñando" to 3, "volar" to 3, "cantar" to 3, "cantando" to 3,
            "vivir" to 3, "morir" to 3, "volver" to 3, "buscar" to 3, "buscando" to 3, "sentir" to 3, "pensar" to 3, "pensando" to 3,
            "mirar" to 3, "mirando" to 3, "dejar" to 3, "perder" to 3, "esperar" to 3, "esperando" to 3, "gente" to 3, "calma" to 2,
            "dulce" to 3, "suave" to 2, "fuerte" to 3, "nuevo" to 3, "nueva" to 3, "negro" to 3,
            "negra" to 3, "blanco" to 3, "blanca" to 3, "rojo" to 3, "roja" to 3, "azul" to 3,
            "juntos" to 3, "juntas" to 3, "lejos" to 3, "cerca" to 3, "después" to 3, "despues" to 3,
            "antes" to 2, "entonces" to 3, "luego" to 3, "pronto" to 2, "tarde" to 2, "despacio" to 3, "despacito" to 3,
            "mejor" to 3, "peor" to 3, "mucho" to 3, "mucha" to 3, "poco" to 2, "otro" to 3, "otra" to 3, "otros" to 3, "otras" to 3,
            "mismo" to 3, "misma" to 3, "cada" to 2, "verano" to 3, "invierno" to 3, "estrella" to 3, "estrellas" to 3,
            "luna" to 2, "sol" to 2, "mar" to 2, "ciudad" to 3, "puerta" to 3, "ventana" to 3, "tierra" to 3, "cuerpo" to 3,
            "piel" to 3, "boca" to 2, "mano" to 2, "manos" to 3, "voz" to 3, "espacio" to 3, "dinero" to 3, "cuarto" to 3, "cama" to 3,
            "pa'l" to 3, "toa" to 3, "toas" to 3, "mi" to 2, "tu" to 2, "me" to 1, "te" to 2, "se" to 1, "nos" to 2, "ya" to 2, "sí" to 3
        ),
        "Portuguese" to mapOf(
            "você" to 3, "voce" to 3, "vocês" to 3, "não" to 3, "nao" to 3, "são" to 3, "estão" to 3,
            "então" to 3, "entao" to 3, "também" to 3, "coração" to 3, "saudade" to 3, "saudades" to 3,
            "paixão" to 3, "canção" to 3, "ninguém" to 3, "alguém" to 3, "amanhã" to 3, "hoje" to 3,
            "ontem" to 3, "agora" to 3, "muito" to 3, "muita" to 3, "meu" to 3, "minha" to 3, "meus" to 3,
            "minhas" to 3, "teu" to 3, "tua" to 3, "nosso" to 3, "nossa" to 3, "isso" to 3, "isto" to 3,
            "aquele" to 3, "aquela" to 3, "aqui" to 2, "onde" to 3, "quando" to 3, "quem" to 3,
            "pelo" to 3, "pela" to 3, "dos" to 3, "das" to 3, "aos" to 3, "nas" to 3, "uma" to 2,
            "umas" to 3, "uns" to 3, "com" to 3, "sem" to 3, "mais" to 3, "mas" to 3, "tudo" to 3,
            "sempre" to 2, "quero" to 3, "tenho" to 3, "posso" to 3, "sei" to 3, "vou" to 3, "vai" to 3, "vamos" to 2,
            "eu" to 3, "ele" to 3, "ela" to 3, "nós" to 3, "eles" to 3, "elas" to 3, "sou" to 3,
            "estou" to 3, "está" to 2, "assim" to 3, "olhos" to 3, "noite" to 3, "beijo" to 3, "beijos" to 3,
            "menina" to 3, "garota" to 3, "mulher" to 3, "tempo" to 2, "sonho" to 3, "chuva" to 3, "estrela" to 3,
            "fazer" to 3, "dizer" to 3, "viver" to 3, "amar" to 2, "chorar" to 3, "voltar" to 3, "ficar" to 3, "deixar" to 3,
            "de" to 1, "em" to 2, "por" to 1, "para" to 1, "pra" to 3, "pro" to 3, "como" to 1, "amor" to 1, "vida" to 1
        ),
        "French" to mapOf(
            "les" to 3, "des" to 3, "une" to 3, "dans" to 3, "pour" to 3, "avec" to 3, "pas" to 3,
            "plus" to 3, "tout" to 3, "tous" to 3, "toute" to 3, "mais" to 3, "suis" to 3, "sont" to 3, "c'est" to 3,
            "j'ai" to 3, "je" to 3, "moi" to 3, "toi" to 3, "nous" to 3, "vous" to 3, "elle" to 3,
            "ils" to 3, "elles" to 3, "toujours" to 3, "jamais" to 3, "cœur" to 3, "coeur" to 3,
            "nuit" to 3, "amour" to 3, "l'amour" to 3, "t'aime" to 3, "j'aime" to 3, "rien" to 3, "encore" to 3, "sans" to 3, "comme" to 3,
            "quand" to 3, "aussi" to 3, "très" to 3, "bien" to 3, "mon" to 3, "ton" to 3, "son" to 2,
            "mes" to 3, "tes" to 3, "ses" to 3, "notre" to 3, "votre" to 3, "leur" to 3, "aux" to 3,
            "vie" to 3, "yeux" to 3, "temps" to 3, "monde" to 3, "soleil" to 3, "lune" to 3, "pluie" to 3, "rêve" to 3,
            "veux" to 3, "peux" to 3, "sais" to 3, "vais" to 3, "fait" to 3, "dit" to 3, "voir" to 3, "n'est" to 3, "qu'on" to 3, "qu'il" to 3,
            "est" to 2, "sur" to 2, "sous" to 3, "chez" to 3, "qui" to 2, "que" to 1, "ou" to 2, "où" to 3, "de" to 1, "en" to 1
        ),
        "Italian" to mapOf(
            "che" to 3, "non" to 3, "per" to 3, "sono" to 3, "siamo" to 3, "siete" to 3, "sei" to 2,
            "tutto" to 3, "tutta" to 3, "tutti" to 3, "sempre" to 2, "quando" to 3, "dove" to 3,
            "perché" to 3, "perche" to 3, "questo" to 3, "questa" to 3, "quello" to 3, "quella" to 3,
            "della" to 3, "delle" to 3, "degli" to 3, "nella" to 3, "sulla" to 3, "voglio" to 3, "posso" to 3,
            "amore" to 3, "cuore" to 3, "notte" to 3, "ancora" to 3, "senza" to 3, "mai" to 3,
            "così" to 3, "cosi" to 3, "più" to 3, "piu" to 3, "occhi" to 3, "mondo" to 3, "tempo" to 3,
            "mio" to 3, "mia" to 2, "tuo" to 3, "tua" to 2, "noi" to 3, "voi" to 3, "loro" to 3,
            "sole" to 3, "cielo" to 2, "stella" to 3, "sogno" to 3, "bacio" to 3, "parole" to 3, "mentre" to 3, "adesso" to 3,
            "come" to 2, "con" to 1, "una" to 1, "vita" to 3
        ),
        "German" to mapOf(
            "und" to 3, "ich" to 3, "nicht" to 3, "die" to 2, "der" to 3, "das" to 3, "ein" to 3,
            "eine" to 3, "einen" to 3, "einem" to 3, "mit" to 3, "für" to 3, "fur" to 2, "auf" to 3,
            "ist" to 3, "sind" to 3, "war" to 2, "aber" to 3, "wenn" to 3, "noch" to 3, "mein" to 3,
            "meine" to 3, "dein" to 3, "deine" to 3, "dich" to 3, "mich" to 3, "sich" to 3, "wir" to 3,
            "ihr" to 3, "euch" to 3, "uns" to 3, "hier" to 3, "jetzt" to 3, "immer" to 3, "alles" to 3,
            "nichts" to 3, "herz" to 3, "nacht" to 3, "liebe" to 3, "leben" to 3, "welt" to 3, "zeit" to 3,
            "kann" to 3, "will" to 2, "bin" to 3, "bist" to 3, "über" to 3, "schon" to 3, "nur" to 3, "doch" to 3, "wieder" to 3
        ),
        // Romanized Japanese (common in anime/J-Pop/J-Rock titles & romaji lyrics)
        "Japanese" to mapOf(
            "kimi" to 3, "boku" to 3, "watashi" to 3, "anata" to 3, "kokoro" to 3, "sekai" to 3,
            "yoru" to 3, "hikari" to 3, "namida" to 3, "yume" to 3, "sora" to 3, "kaze" to 3,
            "mirai" to 3, "sakura" to 3, "sayonara" to 3, "arigatou" to 3, "aishiteru" to 3,
            "daisuki" to 3, "suki" to 3, "kakeru" to 3, "mitai" to 3, "baka" to 3, "zankoku" to 3,
            "tenshi" to 3, "gurenge" to 3, "kaibutsu" to 3, "kanashimi" to 3, "yasashii" to 3,
            "tsuki" to 3, "hoshi" to 3, "umi" to 2, "hana" to 2, "koi" to 2, "ai" to 1,
            "kono" to 2, "sono" to 2, "ano" to 2, "kara" to 2, "made" to 1, "dake" to 3,
            "dakara" to 3, "demo" to 1, "zutto" to 3, "motto" to 3, "kitto" to 3, "itsumo" to 3,
            "ima" to 2, "mata" to 2, "mou" to 2, "nani" to 3, "doko" to 3, "dare" to 1,
            "kedo" to 3, "datte" to 3, "janai" to 3, "deshou" to 3, "hontou" to 3, "tsuyoku" to 3, "nareru" to 3,
            "wa" to 1, "ga" to 1, "wo" to 2, "ni" to 1, "no" to 1, "de" to 1, "to" to 1, "yo" to 1
        ),
        // Romanized Korean (common in K-Pop / K-R&B / K-Indie titles & romanized lyrics)
        "Korean" to mapOf(
            "sarang" to 3, "saranghae" to 3, "saranghaeyo" to 3, "bogoshipda" to 3, "bogosipeo" to 3,
            "neomu" to 3, "jinjja" to 3, "jeongmal" to 3, "uri" to 3, "neoui" to 3, "naega" to 3,
            "niga" to 3, "geudae" to 3, "haru" to 3, "bam" to 2, "byeol" to 3, "dal" to 2,
            "gaseum" to 3, "nunmul" to 3, "maeum" to 3, "gieok" to 3, "chueok" to 3, "sigan" to 3,
            "hago" to 3, "sipeo" to 3, "eopseo" to 3, "isseo" to 3, "gajima" to 3, "mianhae" to 3,
            "gomawo" to 3, "annyeong" to 3, "yeogi" to 3, "geogi" to 3, "jigeum" to 3, "dasi" to 3,
            "yeongwonhi" to 3, "honja" to 3, "hamkke" to 3, "mollasseo" to 3, "algesseo" to 3,
            "eotteoke" to 3, "wae" to 3, "naneun" to 3, "neoneun" to 3, "geureoke" to 3, "michin" to 3,
            "yeppeo" to 3, "johahae" to 3, "geurae" to 3, "hajima" to 3, "ttokbaro" to 3, "oppa" to 3,
            "geuman" to 3, "jebal" to 3, "doraon" to 3, "bogo" to 3, "neoreul" to 3, "nareul" to 3
        ),
        // Romanized Chinese (Pinyin)
        "Chinese" to mapOf(
            "wo" to 2, "ni" to 2, "women" to 2, "nimen" to 3, "zhende" to 3, "xihuan" to 3,
            "xiangni" to 3, "zhidao" to 3, "shijie" to 3, "huiyi" to 3, "yongyuan" to 3,
            "meiyou" to 3, "weishenme" to 3, "zenme" to 3, "ruge" to 2, "ruguo" to 3,
            "kexi" to 3, "xianzai" to 3, "mingtian" to 3, "zuotian" to 3, "yueliang" to 3,
            "tiankong" to 3, "fengyu" to 3, "yiding" to 3, "keyi" to 3, "bu" to 2, "shi" to 2, "de" to 1, "hen" to 2
        ),
        // Romanized Hindi / Hinglish (Bollywood, Hindi Pop, Indi-pop)
        "Hindi" to mapOf(
            "tum" to 3, "tumhara" to 3, "tumhari" to 3, "tumhe" to 3, "mera" to 3, "meri" to 3,
            "mere" to 3, "tera" to 3, "teri" to 3, "tere" to 3, "main" to 2, "mein" to 3, "hum" to 2,
            "hamara" to 3, "pyaar" to 3, "pyar" to 3, "ishq" to 3, "mohabbat" to 3, "dil" to 3,
            "jaan" to 3, "zindagi" to 3, "raat" to 3, "chand" to 3, "sapna" to 3, "sapne" to 3,
            "khuda" to 3, "rabba" to 3, "yaar" to 3, "yaara" to 3, "sanam" to 3, "sajna" to 3,
            "duniya" to 3, "khamoshi" to 3, "baarish" to 3, "baatein" to 3, "aankhein" to 3,
            "saath" to 3, "nahi" to 3, "nahin" to 3, "kyun" to 3, "kyunki" to 3, "kya" to 3,
            "kaise" to 3, "kabhi" to 3, "abhi" to 3, "yahan" to 3, "wahan" to 3, "kahan" to 3,
            "chale" to 3, "jaana" to 3, "jaunga" to 3, "hona" to 3, "chaiyya" to 3, "tujhe" to 3,
            "tujhse" to 3, "mujhe" to 3, "mujhse" to 3, "hai" to 3, "hain" to 3, "tha" to 3,
            "ho" to 2, "hi" to 1, "naa" to 3, "kal" to 2, "aaj" to 3, "bina" to 3, "liye" to 3,
            "se" to 1, "ko" to 1, "ki" to 1, "ke" to 1, "ka" to 1
        ),
        // Turkish
        "Turkish" to mapOf(
            "bir" to 3, "ben" to 2, "sen" to 3, "seni" to 3, "beni" to 3, "sana" to 3, "bana" to 3,
            "aşk" to 3, "ask" to 1, "kalp" to 3, "gece" to 3, "gün" to 3, "hayat" to 3, "dünya" to 3,
            "için" to 3, "icin" to 3, "gibi" to 3, "kadar" to 3, "değil" to 3, "degil" to 3,
            "yok" to 3, "var" to 3, "ama" to 2, "ve" to 2, "ile" to 2, "çok" to 3, "cok" to 3,
            "nasıl" to 3, "neden" to 3, "nerede" to 3, "zaman" to 3, "şimdi" to 3, "her" to 2,
            "hiç" to 3, "gel" to 3, "git" to 3, "sev" to 3, "seviyorum" to 3, "özledim" to 3
        ),
        // Indonesian / Malay
        "Indonesian" to mapOf(
            "aku" to 3, "kamu" to 3, "kau" to 3, "kita" to 3, "kami" to 3, "mereka" to 3,
            "yang" to 3, "dan" to 2, "untuk" to 3, "dengan" to 3, "tidak" to 3, "tak" to 3,
            "bisa" to 3, "cinta" to 3, "hati" to 3, "rindu" to 3, "malam" to 3, "hari" to 3,
            "hidup" to 3, "dunia" to 3, "selalu" to 3, "pernah" to 3, "jangan" to 3, "sampai" to 3,
            "dalam" to 3, "karena" to 3, "ingin" to 3, "akan" to 3, "sudah" to 3, "masih" to 3
        ),
        // Tagalog / Filipino
        "Tagalog" to mapOf(
            "ako" to 3, "ikaw" to 3, "ka" to 2, "ko" to 2, "mo" to 2, "tayo" to 3, "kami" to 2,
            "ang" to 3, "mga" to 3, "ng" to 3, "sa" to 2, "na" to 1, "at" to 1, "ay" to 2,
            "mahal" to 3, "kita" to 2, "puso" to 3, "buhay" to 3, "gabi" to 3, "araw" to 3,
            "hindi" to 3, "wala" to 3, "lang" to 3, "pa" to 1, "pero" to 1, "dahil" to 3,
            "sana" to 3, "bakit" to 3, "paano" to 3, "kailan" to 3, "palagi" to 3, "hanggang" to 3
        ),
        // Dutch
        "Dutch" to mapOf(
            "het" to 3, "een" to 3, "van" to 3, "ik" to 3, "jij" to 3, "je" to 2, "wij" to 3,
            "niet" to 3, "met" to 3, "voor" to 3, "maar" to 3, "naar" to 3, "ook" to 3, "nog" to 3,
            "als" to 3, "dan" to 2, "zijn" to 3, "ben" to 2, "heb" to 3, "kan" to 3, "alles" to 2,
            "liefde" to 3, "hart" to 3, "nacht" to 3, "altijd" to 3, "nooit" to 3, "mijn" to 3
        ),
        // Swedish
        "Swedish" to mapOf(
            "och" to 3, "jag" to 3, "du" to 2, "det" to 3, "att" to 3, "inte" to 3, "som" to 3,
            "för" to 3, "med" to 3, "på" to 3, "är" to 3, "har" to 3, "till" to 2, "av" to 2,
            "från" to 3, "men" to 2, "om" to 2, "när" to 3, "här" to 3, "där" to 3, "alla" to 3,
            "kärlek" to 3, "hjärta" to 3, "natt" to 3, "alltid" to 3, "aldrig" to 3, "mitt" to 3
        ),
        // Polish
        "Polish" to mapOf(
            "nie" to 3, "się" to 3, "jest" to 3, "jak" to 3, "ale" to 3, "czy" to 3, "już" to 3,
            "tylko" to 3, "mnie" to 3, "ciebie" to 3, "tobie" to 3, "moje" to 3, "twoje" to 3,
            "serce" to 3, "miłość" to 3, "noc" to 3, "dzień" to 3, "świat" to 3, "czas" to 3,
            "zawsze" to 3, "nigdy" to 3, "wszystko" to 3, "nic" to 3, "kiedy" to 3, "gdzie" to 3
        ),
        // Vietnamese
        "Vietnamese" to mapOf(
            "anh" to 3, "em" to 3, "yêu" to 3, "không" to 3, "của" to 3, "một" to 3, "những" to 3,
            "trong" to 3, "người" to 3, "trái" to 3, "tim" to 2, "đêm" to 3, "ngày" to 3,
            "nhớ" to 3, "thương" to 3, "với" to 3, "cho" to 3, "như" to 3, "khi" to 3, "đã" to 3,
            "đang" to 3, "sẽ" to 3, "này" to 3, "kia" to 3, "về" to 3, "đi" to 3, "lại" to 3
        )
    )

    private val SPANISH_SHORT_LEADERS = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "mi", "mis", "tu", "tus",
        "te", "me", "se", "nos", "de", "del", "en", "con", "sin", "por", "para", "al",
        "que", "qué", "como", "cómo", "cuando", "cuándo", "donde", "dónde", "quien", "quién",
        "siempre", "nunca", "todo", "toda", "todos", "nada", "solo", "sólo", "yo", "tú", "ya"
    )
    private val SPANISH_ACCENT_ENDINGS = Regex("""(?:ción|sión|ía|ías|án|ón|és|ás|ámos|éme|áme|ó)$""")

    private val NON_GENRE_TAGS = setOf(
        "seen live", "favorite", "favorites", "favourite", "favourites", "my favorite", "my favorites",
        "albums i own", "spotify", "love", "awesome", "beautiful", "chill out", "good", "best",
        "male vocalists", "female vocalists", "male vocalist", "female vocalist", "singer", "vocals",
        "usa", "uk", "american", "british", "canadian", "australian", "swedish", "norwegian",
        "german", "french", "spanish", "mexican", "colombian", "argentinian", "argentina", "mexico",
        "spain", "japan", "japanese", "korea", "korean", "brazil", "brazilian", "italy", "italian",
        "english", "latino", "latin america", "puerto rico", "chile", "peru", "cuba",
        "indian", "india", "china", "chinese", "taiwan", "taiwanese", "russian", "russia",
        "turkish", "turkey", "arabic", "egyptian", "thai", "vietnamese", "filipino", "indonesian",
        "polish", "dutch", "finnish", "greek", "hebrew", "israeli", "persian", "iranian", "ukrainian",
        "00s", "90s", "80s", "70s", "60s", "50s", "10s", "20s", "2000s", "2010s", "2020s",
        "under 2000 listeners", "all", "music", "musica", "música", "pop music", "rock music",
        "songs", "tracks", "playlist", "soundtracks", "party", "sad", "happy", "driving", "workout",
        "summer", "night", "romantic", "relax", "study", "sleep", "focus", "mood", "vibes", "classic"
    )

    private val CANONICAL_GENRES: Map<String, String> = mapOf(
        "rnb" to "R&B", "r&b" to "R&B", "r&b/soul" to "R&B", "rhythm and blues" to "R&B",
        "neo soul" to "Neo-Soul", "neo-soul" to "Neo-Soul",
        "hip hop" to "Hip-Hop", "hip-hop" to "Hip-Hop", "hiphop" to "Hip-Hop", "hip-hop/rap" to "Hip-Hop",
        "rap" to "Rap", "trap" to "Trap", "boom bap" to "Boom Bap", "lo-fi hip-hop" to "Lo-Fi Hip-Hop",
        "k-pop" to "K-Pop", "kpop" to "K-Pop", "k-rap" to "K-Rap", "k-indie" to "K-Indie",
        "j-pop" to "J-Pop", "jpop" to "J-Pop",
        "j-rock" to "J-Rock", "jrock" to "J-Rock",
        "c-pop" to "C-Pop", "cpop" to "C-Pop", "mandopop" to "Mandopop", "cantopop" to "Cantopop",
        "bollywood" to "Bollywood", "filmi" to "Bollywood", "bhangra" to "Bhangra",
        "lo-fi" to "Lo-Fi", "lofi" to "Lo-Fi",
        "synth-pop" to "Synth-Pop", "synthpop" to "Synth-Pop",
        "electropop" to "Electropop", "dream pop" to "Dream Pop", "indie pop" to "Indie Pop",
        "indie rock" to "Indie Rock", "alternative rock" to "Alternative Rock", "alt rock" to "Alternative Rock",
        "post-rock" to "Post-Rock", "post rock" to "Post-Rock",
        "post-punk" to "Post-Punk", "post punk" to "Post-Punk",
        "pop punk" to "Pop Punk", "pop-punk" to "Pop Punk",
        "post-hardcore" to "Post-Hardcore", "hardcore punk" to "Hardcore Punk",
        "progressive rock" to "Progressive Rock", "prog rock" to "Progressive Rock",
        "progressive metal" to "Progressive Metal", "prog metal" to "Progressive Metal",
        "heavy metal" to "Heavy Metal", "thrash metal" to "Thrash Metal",
        "death metal" to "Death Metal", "black metal" to "Black Metal",
        "doom metal" to "Doom Metal", "power metal" to "Power Metal",
        "symphonic metal" to "Symphonic Metal", "nu metal" to "Nu Metal", "nu-metal" to "Nu Metal",
        "metalcore" to "Metalcore", "hard rock" to "Hard Rock", "classic rock" to "Classic Rock",
        "psychedelic rock" to "Psychedelic Rock", "garage rock" to "Garage Rock",
        "soft rock" to "Soft Rock", "folk rock" to "Folk Rock", "math rock" to "Math Rock",
        "rock en espanol" to "Rock en Español", "rock en español" to "Rock en Español",
        "rock y alternativo" to "Rock en Español", "latin rock" to "Latin Rock",
        "pop latino" to "Latin Pop", "latin pop" to "Latin Pop", "pop en español" to "Latin Pop",
        "urbano latino" to "Latin Urban", "latin urban" to "Latin Urban",
        "reggaeton" to "Reggaeton", "reguetón" to "Reggaeton", "regueton" to "Reggaeton",
        "musica mexicana" to "Regional Mexican", "música mexicana" to "Regional Mexican",
        "regional mexican" to "Regional Mexican", "regional mexicano" to "Regional Mexican",
        "corridos" to "Corridos", "corridos tumbados" to "Corridos",
        "salsa y tropical" to "Tropical", "musica tropical" to "Tropical", "música tropical" to "Tropical",
        "baladas y boleros" to "Latin Ballad", "bolero" to "Bolero",
        "bachata" to "Bachata", "salsa" to "Salsa", "cumbia" to "Cumbia", "vallenato" to "Vallenato",
        "merengue" to "Merengue", "flamenco" to "Flamenco", "bossa nova" to "Bossa Nova",
        "mpb" to "MPB", "edm" to "EDM", "idm" to "IDM",
        "dnb" to "Drum and Bass", "drum and bass" to "Drum and Bass", "drum & bass" to "Drum and Bass",
        "uk garage" to "UK Garage", "deep house" to "Deep House", "tech house" to "Tech House",
        "nu-disco" to "Nu-Disco", "nu disco" to "Nu-Disco", "city pop" to "City Pop",
        "trip-hop" to "Trip-Hop", "trip hop" to "Trip-Hop",
        "singer-songwriter" to "Singer-Songwriter", "singer/songwriter" to "Singer-Songwriter",
        "ost" to "Soundtrack", "film score" to "Soundtrack", "movie soundtrack" to "Soundtrack"
    )

    private val BROAD_GENRES = setOf(
        "rock", "pop", "metal", "electronic", "indie", "alternative", "latin", "hip-hop", "jazz", "folk", "classical", "world"
    )

    fun stripLrcTimestamps(raw: String): String =
        raw.replace(LRC_TAG_REGEX, " ")

    /**
     * Normalizes a raw language tag (ISO-639-1/2/3 code, BCP-47 tag, native spelling, or English
     * display name) to a canonical full English language name (e.g. `"es"` / `"spa"` / `"Español"`
     * -> `"Spanish"`). Returns null for blank, placeholder, or undetermined (`und`, `xxx`, `mul`) values.
     */
    fun normalizeLanguageLabel(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in PLACEHOLDER_LANGUAGES) return null
        LANGUAGE_DISPLAY_ALIASES[lower]?.let { return it }
        if (BCP47_CODE_REGEX.matches(trimmed)) {
            codeToLanguage(trimmed)?.let { return it }
        }
        return if (trimmed == lower) {
            trimmed.replaceFirstChar { it.titlecase(Locale.ROOT) }
        } else {
            trimmed
        }
    }

    /**
     * Resolves any BCP-47, ISO-639-1, ISO-639-2, or ISO-639-3 code (including romanized tags like
     * `ja-Latn`, `hi-Latn`, `zh-Latn`, `ar-Latn`) to a clean English display language name.
     */
    fun codeToLanguage(code: String?): String? {
        if (code.isNullOrBlank()) return null
        val clean = code.trim().lowercase(Locale.US)
        if (clean in UNDETERMINED_CODES) return null
        ISO_CODE_TO_LANGUAGE[clean]?.let { return it }

        val primary = clean.substringBefore('-').substringBefore('_')
        if (primary in UNDETERMINED_CODES) return null
        ISO_CODE_TO_LANGUAGE[primary]?.let { return it }

        // Dynamic fallback for all remaining 100+ ML Kit / ISO-639 codes via JVM/Android Locale tables
        val display = Locale.forLanguageTag(primary).getDisplayLanguage(Locale.ENGLISH).trim()
        if (display.isNotEmpty() && !display.equals(primary, ignoreCase = true) && !display.equals("unknown", ignoreCase = true)) {
            return display.replaceFirstChar { it.titlecase(Locale.US) }
        }
        return null
    }

    fun countryToLanguage(countryCode: String?): String? =
        countryCode?.trim()?.uppercase(Locale.US)?.let { COUNTRY_TO_LANGUAGE[it] }

    fun cleanTitleForSearch(raw: String): String {
        val cleaned = raw
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace(TITLE_PARENS_CLUTTER, " ")
            .replace(TITLE_DASH_CLUTTER, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifEmpty { raw.trim() }
    }

    fun cleanArtistForSearch(raw: String): String {
        val cleaned = raw
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace(ARTIST_FEAT_SUFFIX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifEmpty { raw.trim() }
    }

    fun foldForCompare(raw: String): String {
        if (raw.isBlank()) return ""
        val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val stripped = COMBINING_MARKS.replace(nfd, "")
        return NON_ALNUM_REGEX.replace(stripped.lowercase(Locale.ROOT), " ").trim()
    }

    fun containsNonLatinLetters(text: String): Boolean =
        text.any { ch -> ch.isLetter() && ch.code > 0x024F }

    private fun charBigramDice(a: String, b: String): Float {
        if (a.length < 2 || b.length < 2) return if (a == b && a.isNotEmpty()) 1f else 0f
        val ba = HashMap<String, Int>()
        for (i in 0 until a.length - 1) {
            val bg = a.substring(i, i + 2)
            ba[bg] = (ba[bg] ?: 0) + 1
        }
        val bb = HashMap<String, Int>()
        for (i in 0 until b.length - 1) {
            val bg = b.substring(i, i + 2)
            bb[bg] = (bb[bg] ?: 0) + 1
        }
        var overlap = 0
        for ((bg, ca) in ba) {
            val cb = bb[bg] ?: continue
            overlap += minOf(ca, cb)
        }
        return (2f * overlap.toFloat()) / ((a.length - 1) + (b.length - 1)).toFloat()
    }

    /**
     * Script-aware title/artist similarity supporting both space-delimited Latin languages and
     * non-space-delimited scripts (Japanese, Chinese, Korean, Thai, Indic) via character bigrams.
     */
    fun tokenSimilarity(a: String, b: String): Float {
        val fa = foldForCompare(a)
        val fb = foldForCompare(b)
        if (fa.isEmpty() || fb.isEmpty()) return 0f
        if (fa == fb) return 1f

        val sa = fa.replace(" ", "")
        val sb = fb.replace(" ", "")
        if (sa == sb && sa.isNotEmpty()) return 0.96f

        val ta = fa.split(' ').filter { it.isNotEmpty() }.toSet()
        val tb = fb.split(' ').filter { it.isNotEmpty() }.toSet()
        var wordScore = 0f
        if (ta.isNotEmpty() && tb.isNotEmpty()) {
            val intersection = ta.intersect(tb).size
            if (intersection > 0) {
                val union = ta.union(tb).size
                val jaccard = intersection.toFloat() / union.toFloat()
                val minSet = minOf(ta.size, tb.size)
                wordScore = if (minSet == 1) {
                    // Never inflate single-word subset overlaps (e.g. "Home" vs "Hold On We're Going Home"
                    // or "Drake" vs "Drake Bell") above true Jaccard similarity.
                    jaccard
                } else {
                    val containment = intersection.toFloat() / minSet.toFloat()
                    maxOf(jaccard, jaccard * 0.45f + containment * 0.55f)
                }
            }
        }

        // For CJK / Kana / Hangul / Thai / Indic scripts (where words often lack spaces or differ in spacing)
        if (containsNonLatinLetters(sa) || containsNonLatinLetters(sb)) {
            val dice = charBigramDice(sa, sb)
            val minLen = minOf(sa.length, sb.length)
            val prefixMatch = if (minLen >= 2 && (sa.startsWith(sb) || sb.startsWith(sa))) {
                0.84f
            } else 0f
            return maxOf(wordScore, dice, prefixMatch)
        }

        return wordScore
    }

    fun durationScoreDelta(targetDurationMs: Long, candidateDurationMs: Long): Int {
        if (targetDurationMs <= 10_000L || candidateDurationMs <= 10_000L) return 0
        val diff = abs(targetDurationMs - candidateDurationMs)
        return when {
            diff <= 6_000L -> 2
            diff <= 15_000L -> 1
            diff >= 45_000L -> -2
            else -> 0
        }
    }

    fun normalizeGenreLabel(raw: String?, artistName: String = ""): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase(Locale.ROOT)
        val folded = foldForCompare(trimmed)
        if (!Track.isValidGenreTag(trimmed)) return null
        if (lower in NON_GENRE_TAGS || folded in NON_GENRE_TAGS) return null
        if (folded.length < 2 || folded.length > 36) return null
        if (folded.matches(Regex("""^\d{2,4}s?$"""))) return null
        if (artistName.isNotBlank() && folded == foldForCompare(artistName)) return null

        CANONICAL_GENRES[lower]?.let { return it }
        CANONICAL_GENRES[folded]?.let { return it }

        return trimmed.split(Regex("""\s+""")).joinToString(" ") { w ->
            when (val wl = w.lowercase(Locale.ROOT)) {
                "en", "y", "de", "del", "la", "and", "of" -> wl
                "r&b", "edm", "idm", "mpb", "uk", "dnb" -> wl.uppercase(Locale.US)
                else -> wl.replaceFirstChar { c -> c.titlecase(Locale.ROOT) }
            }
        }
    }

    fun isBroadGenre(genre: String): Boolean =
        foldForCompare(genre) in BROAD_GENRES

    /**
     * Cleans raw synced/unsynced lyrics for language identification: strips timestamps, section
     * headers, writer credits, short parenthetical ad-libs, pure vocalization lines (`oh oh`,
     * `la la`, `yeah yeah`), and deduplicates repeated chorus lines so a repeated hook never
     * outweighs unique verses.
     */
    fun prepareLyricsForLanguageId(rawLyrics: String): List<String> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (rawLine in rawLyrics.lineSequence()) {
            val noTags = rawLine.replace(LRC_TAG_REGEX, " ").trim()
            if (noTags.isEmpty()) continue
            if (LYRICS_SECTION_LINE_REGEX.matches(noTags)) continue
            if (LYRICS_CREDIT_LINE_REGEX.matches(noTags)) continue

            val cleaned = noTags
                .replace(SHORT_PARENS_ADLIB_REGEX, " ")
                .replace("♪", " ")
                .replace("♫", " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleaned.length < 2) continue

            // Drop pure interjection lines (e.g. "Ooh, yeah, yeah, la la la")
            val words = WORD_REGEX.findAll(cleaned.lowercase(Locale.ROOT)).map { it.value }.toList()
            if (words.isNotEmpty() && !containsNonLatinLetters(cleaned) && words.all { it in VOCALIZE_INTERJECTIONS }) {
                continue
            }

            val dedupKey = cleaned.lowercase(Locale.ROOT)
            if (seen.add(dedupKey)) {
                result.add(cleaned)
            }
        }
        return result
    }

    /**
     * Script-level detector calibrated for full song lyrics: ignores a stray single foreign credit
     * character in an English song while reliably catching both native-script and bilingual songs
     * (e.g. K-Pop with Hangul verses + English chorus, J-Pop with Kana + English hooks).
     */
    fun detectLyricsScriptLanguage(cleanedLines: List<String>): String? {
        if (cleanedLines.isEmpty()) return null
        val joined = cleanedLines.joinToString("\n")
        val totalLetters = joined.count { it.isLetter() }
        if (totalLetters == 0) return null
        if (totalLetters < 25) {
            return detectLanguageFromScript(joined, allowAmbiguousCjk = true)
        }

        var kana = 0; var hangul = 0; var cjk = 0; var cyrillic = 0; var ukrainianMarkers = 0
        var arabic = 0; var persianMarkers = 0; var urduMarkers = 0
        var devanagari = 0; var bengali = 0; var gurmukhi = 0; var gujarati = 0
        var tamil = 0; var telugu = 0; var kannada = 0; var malayalam = 0; var sinhala = 0
        var thai = 0; var greek = 0; var hebrew = 0; var armenian = 0; var georgian = 0
        var ethiopic = 0; var khmer = 0; var myanmar = 0

        for (ch in joined) {
            when (ch) {
                in '\u3040'..'\u30FF' -> kana++
                in '\uAC00'..'\uD7AF', in '\u1100'..'\u11FF', in '\u3130'..'\u318F' -> hangul++
                in '\u4E00'..'\u9FFF', in '\u3400'..'\u4DBF' -> cjk++
                in '\u0400'..'\u04FF' -> { cyrillic++; if (ch in "їєґіЇЄҐІ") ukrainianMarkers++ }
                in '\u0600'..'\u06FF', in '\u0750'..'\u077F' -> {
                    arabic++
                    if (ch in "پچژگکی") persianMarkers++
                    if (ch in "ٹڈڑںےھ") urduMarkers++
                }
                in '\u0900'..'\u097F' -> devanagari++
                in '\u0980'..'\u09FF' -> bengali++
                in '\u0A00'..'\u0A7F' -> gurmukhi++
                in '\u0A80'..'\u0AFF' -> gujarati++
                in '\u0B80'..'\u0BFF' -> tamil++
                in '\u0C00'..'\u0C7F' -> telugu++
                in '\u0C80'..'\u0CFF' -> kannada++
                in '\u0D00'..'\u0D7F' -> malayalam++
                in '\u0D80'..'\u0DFF' -> sinhala++
                in '\u0E00'..'\u0E7F' -> thai++
                in '\u0370'..'\u03FF' -> greek++
                in '\u0590'..'\u05FF' -> hebrew++
                in '\u0530'..'\u058F' -> armenian++
                in '\u10A0'..'\u10FF' -> georgian++
                in '\u1200'..'\u137F' -> ethiopic++
                in '\u1780'..'\u17FF' -> khmer++
                in '\u1000'..'\u109F' -> myanmar++
            }
        }

        fun qualifies(count: Int, minChars: Int = 6, minShare: Float = 0.06f): Boolean =
            count >= minChars && (count.toFloat() / totalLetters.toFloat() >= minShare || count >= 18)

        return when {
            qualifies(kana) -> "Japanese"
            qualifies(hangul) -> "Korean"
            qualifies(devanagari) -> "Hindi"
            qualifies(bengali) -> "Bengali"
            qualifies(gurmukhi) -> "Punjabi"
            qualifies(gujarati) -> "Gujarati"
            qualifies(tamil) -> "Tamil"
            qualifies(telugu) -> "Telugu"
            qualifies(kannada) -> "Kannada"
            qualifies(malayalam) -> "Malayalam"
            qualifies(sinhala) -> "Sinhala"
            qualifies(thai) -> "Thai"
            qualifies(greek) -> "Greek"
            qualifies(hebrew) -> "Hebrew"
            qualifies(armenian) -> "Armenian"
            qualifies(georgian) -> "Georgian"
            qualifies(ethiopic) -> "Amharic"
            qualifies(khmer) -> "Khmer"
            qualifies(myanmar) -> "Burmese"
            qualifies(arabic) && urduMarkers >= 2 -> "Urdu"
            qualifies(arabic) && persianMarkers >= 2 -> "Persian"
            qualifies(arabic) -> "Arabic"
            qualifies(cyrillic) && ukrainianMarkers >= 2 -> "Ukrainian"
            qualifies(cyrillic) -> "Russian"
            qualifies(cjk, minChars = 8, minShare = 0.10f) -> "Chinese"
            else -> null
        }
    }

    /**
     * Multi-chunk lyrics language identification fusing script detection, ML Kit neural language ID
     * across deduplicated chunks, and our deterministic lexicon classifier (handling bilingual
     * songs cleanly and preventing ML Kit Catalan/Galician/Latin confusion on Spanish/Romance lyrics).
     */
    suspend fun identifyLyricsLanguage(
        rawLyrics: String,
        identifier: TextLanguageIdentifier
    ): String? {
        val lines = prepareLyricsForLanguageId(rawLyrics)
        if (lines.isEmpty()) return null

        detectLyricsScriptLanguage(lines)?.let { return it }

        val fullSample = lines.joinToString("\n")
        val lexiconDetail = detectLanguageWithScore(fullSample, strictShortText = false)

        // Build up to 3 balanced chunks across the song so bilingual lyrics (e.g. English intro + Spanish verses)
        // don't get drowned out by whichever language happens to appear in the first 1,000 chars.
        val chunks = if (lines.size >= 12) {
            val third = lines.size / 3
            listOf(
                lines.subList(0, third).joinToString("\n"),
                lines.subList(third, third * 2).joinToString("\n"),
                lines.subList(third * 2, lines.size).joinToString("\n")
            )
        } else {
            listOf(fullSample)
        }

        val aggregatedVotes = HashMap<String, Float>()
        val chunkWins = HashMap<String, Int>()
        val topCandidatesAll = LinkedHashMap<String, Float>()

        for (chunk in chunks) {
            val cands = runCatching { identifier.identifyCandidates(chunk, minConfidence = 0.25f) }
                .getOrDefault(emptyList())
            if (cands.isEmpty()) continue
            val top = cands.first()
            if (top.second >= 0.40f) {
                chunkWins[top.first] = (chunkWins[top.first] ?: 0) + 1
            }
            for ((lang, conf) in cands) {
                aggregatedVotes[lang] = (aggregatedVotes[lang] ?: 0f) + conf
                val prev = topCandidatesAll[lang] ?: 0f
                if (conf > prev) topCandidatesAll[lang] = conf
            }
        }

        if (aggregatedVotes.isNotEmpty()) {
            val sortedVotes = aggregatedVotes.entries.sortedByDescending { it.value }
            val best = sortedVotes.first()
            val avgConf = best.value / chunks.size.toFloat()
            val bestPeak = topCandidatesAll[best.key] ?: 0f
            val wins = chunkWins[best.key] ?: 0

            // Cross-check against our deterministic lexicon when ML Kit isn't overwhelmingly confident:
            // catches ML Kit confusing Spanish/Portuguese slang with Catalan/Galician/Latin/Esperanto,
            // and catches bilingual Spanish+English songs where Spanish has strong lexicon dominance.
            if (lexiconDetail != null) {
                val (lexLang, lexScore) = lexiconDetail
                if (lexLang == best.key) {
                    return lexLang
                }
                val lexInMlKit = topCandidatesAll[lexLang] ?: 0f
                if (lexScore >= 14 && bestPeak < 0.78f && lexInMlKit >= 0.20f) {
                    return lexLang
                }
            }

            if (bestPeak >= 0.55f || avgConf >= 0.42f || (chunks.size >= 2 && wins >= 2)) {
                return best.key
            }
        }

        return lexiconDetail?.first
    }

    /**
     * Identifies non-Latin writing systems across East Asian, South Asian, Middle Eastern, Cyrillic,
     * Greek, Hebrew, and African scripts.
     *
     * When [allowAmbiguousCjk] is false (used on short titles before lyrics/MusicBrainz are checked),
     * pure Han/Kanji with zero Japanese Kana returns null so Kanji-only Japanese song titles
     * (e.g. "紅蓮華", "怪物", "群青") aren't prematurely misclassified as Chinese before lyrics are fetched.
     */
    fun detectLanguageFromScript(text: String?, allowAmbiguousCjk: Boolean = true): String? {
        if (text.isNullOrBlank()) return null
        var kana = 0
        var hangul = 0
        var cjk = 0
        var cyrillic = 0
        var ukrainianMarkers = 0
        var arabic = 0
        var persianMarkers = 0
        var urduMarkers = 0
        var devanagari = 0
        var bengali = 0
        var gurmukhi = 0
        var gujarati = 0
        var tamil = 0
        var telugu = 0
        var kannada = 0
        var malayalam = 0
        var sinhala = 0
        var thai = 0
        var greek = 0
        var hebrew = 0
        var armenian = 0
        var georgian = 0
        var ethiopic = 0
        var khmer = 0
        var myanmar = 0

        for (ch in text) {
            when (ch) {
                in '\u3040'..'\u30FF' -> kana++
                in '\uAC00'..'\uD7AF', in '\u1100'..'\u11FF', in '\u3130'..'\u318F' -> hangul++
                in '\u4E00'..'\u9FFF', in '\u3400'..'\u4DBF' -> cjk++
                in '\u0400'..'\u04FF' -> {
                    cyrillic++
                    if (ch in "їєґіЇЄҐІ") ukrainianMarkers++
                }
                in '\u0600'..'\u06FF', in '\u0750'..'\u077F' -> {
                    arabic++
                    if (ch in "پچژگکی") persianMarkers++
                    if (ch in "ٹڈڑںےھ") urduMarkers++
                }
                in '\u0900'..'\u097F' -> devanagari++
                in '\u0980'..'\u09FF' -> bengali++
                in '\u0A00'..'\u0A7F' -> gurmukhi++
                in '\u0A80'..'\u0AFF' -> gujarati++
                in '\u0B80'..'\u0BFF' -> tamil++
                in '\u0C00'..'\u0C7F' -> telugu++
                in '\u0C80'..'\u0CFF' -> kannada++
                in '\u0D00'..'\u0D7F' -> malayalam++
                in '\u0D80'..'\u0DFF' -> sinhala++
                in '\u0E00'..'\u0E7F' -> thai++
                in '\u0370'..'\u03FF' -> greek++
                in '\u0590'..'\u05FF' -> hebrew++
                in '\u0530'..'\u058F' -> armenian++
                in '\u10A0'..'\u10FF' -> georgian++
                in '\u1200'..'\u137F' -> ethiopic++
                in '\u1780'..'\u17FF' -> khmer++
                in '\u1000'..'\u109F' -> myanmar++
            }
        }
        return when {
            kana >= 1 -> "Japanese"
            hangul >= 1 -> "Korean"
            devanagari >= 2 -> "Hindi"
            bengali >= 2 -> "Bengali"
            gurmukhi >= 2 -> "Punjabi"
            gujarati >= 2 -> "Gujarati"
            tamil >= 2 -> "Tamil"
            telugu >= 2 -> "Telugu"
            kannada >= 2 -> "Kannada"
            malayalam >= 2 -> "Malayalam"
            sinhala >= 2 -> "Sinhala"
            thai >= 2 -> "Thai"
            greek >= 2 -> "Greek"
            hebrew >= 2 -> "Hebrew"
            armenian >= 2 -> "Armenian"
            georgian >= 2 -> "Georgian"
            ethiopic >= 2 -> "Amharic"
            khmer >= 2 -> "Khmer"
            myanmar >= 2 -> "Burmese"
            arabic >= 2 && urduMarkers >= 1 -> "Urdu"
            arabic >= 2 && persianMarkers >= 1 -> "Persian"
            arabic >= 2 -> "Arabic"
            cyrillic >= 2 && ukrainianMarkers >= 1 -> "Ukrainian"
            cyrillic >= 2 -> "Russian"
            allowAmbiguousCjk && cjk >= 2 -> "Chinese"
            else -> null
        }
    }

    /**
     * Deterministic offline language classifier supporting full lyrics (`strictShortText = false`)
     * and short song/album titles (`strictShortText = true`), across non-Latin scripts, European
     * languages, and romanized Japanese / Korean / Hindi / Chinese.
     */
    fun detectLanguageFromText(text: String?, strictShortText: Boolean = false): String? =
        detectLanguageWithScore(text, strictShortText)?.first

    /**
     * High-precision non-English short-title detector (never returns `"English"` so English-titled
     * K-Pop / J-Pop / Latin songs cannot be prematurely labeled English before structured metadata
     * is consulted).
     */
    fun detectNonEnglishShortTitle(text: String?): String? {
        val hit = detectLanguageFromText(text, strictShortText = true) ?: return null
        return hit.takeIf { it != "English" }
    }

    /**
     * Last-resort English short-title detector (only invoked AFTER lyrics, MusicBrainz Work,
     * regional genre/tags, non-English cues, album consensus, and artist country all returned null).
     */
    fun detectEnglishShortTitle(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val lowered = text.lowercase(Locale.ROOT)
        val words = WORD_REGEX.findAll(lowered).map { it.value }.toList()
        if (words.size < 2) return null
        val enMap = LEXICON["English"] ?: return null
        val enScore = words.sumOf { enMap[it] ?: 0 }
        // Ensure no other language scores close to English
        val maxOther = LEXICON.entries
            .filter { it.key != "English" }
            .maxOfOrNull { (_, map) -> words.sumOf { map[it] ?: 0 } } ?: 0
        if (maxOther > 0 && enScore < maxOther * 2) return null
        val hasStrongContraction = words.any { '\'' in it && (enMap[it] ?: 0) >= 3 }
        return if ((words.size >= 3 && enScore >= 5) || (words.size == 2 && (hasStrongContraction || enScore >= 5))) {
            "English"
        } else null
    }

    fun detectLanguageWithScore(text: String?, strictShortText: Boolean = false): Pair<String, Int>? {
        if (text.isNullOrBlank()) return null
        detectLanguageFromScript(text, allowAmbiguousCjk = !strictShortText)?.let { return it to 100 }

        val lowered = text.lowercase(Locale.ROOT)
        val foldedWhole = foldForCompare(text)
        if (strictShortText && foldedWhole in FALSE_POSITIVE_PHRASES) return null

        val words = WORD_REGEX.findAll(lowered).map { it.value }.toList()
        if (words.isEmpty()) return null

        // Distinct Latin-extension orthography fast-paths (work even on 1–2 word titles)
        val vietUnique = lowered.count { it in "ăđơưệộứờằảũữựợớầậểễổỗ" }
        if (vietUnique >= 1 && (words.size >= 2 || vietUnique >= 2)) return "Vietnamese" to 20
        val turkishUnique = lowered.count { it in "ğşı" }
        if (turkishUnique >= 2 || (turkishUnique >= 1 && words.size >= 2)) return "Turkish" to 20
        val polishUnique = lowered.count { it in "łąęśźćżń" }
        if (polishUnique >= 2) return "Polish" to 20

        if (strictShortText) {
            if (lowered.any { it in "ñ¿¡" }) return "Spanish" to 20
            if (lowered.any { it in "ãõ" }) return "Portuguese" to 20
            if ('ß' in lowered) return "German" to 20
            if ('œ' in lowered) return "French" to 20

            val hasSpanishAccent = words.any { w ->
                w.any { it in "áéíóú" } && (
                    SPANISH_ACCENT_ENDINGS.containsMatchIn(w) ||
                        (LEXICON["Spanish"]?.get(w) ?: 0) >= 3
                    )
            }
            val hasPortugueseOnly = words.any { (LEXICON["Portuguese"]?.get(it) ?: 0) >= 3 && (LEXICON["Spanish"]?.get(it) ?: 0) == 0 }
            val hasFrenchOnly = words.any { it.any { c -> c in "àâèêëîïôùûç" } || (LEXICON["French"]?.get(it) ?: 0) >= 3 }
            if (hasSpanishAccent && !hasPortugueseOnly && !hasFrenchOnly) {
                return "Spanish" to 12
            }

            if (words.size == 2) {
                val w0 = words[0]
                val w1 = words[1]
                // Check strong non-English 2-word hits (including romanized Japanese, Korean, Hindi, Spanish, etc.)
                val pairScores = LEXICON.mapValues { (_, wMap) -> (wMap[w0] ?: 0) + (wMap[w1] ?: 0) }
                val sortedPairs = pairScores.entries.sortedByDescending { it.value }
                val topPair = sortedPairs.first()
                val secondPair = sortedPairs.getOrNull(1)?.value ?: 0
                if (topPair.key != "English" && topPair.value >= 5 && topPair.value > secondPair) {
                    return topPair.key to topPair.value
                }

                val spTotal = pairScores["Spanish"] ?: 0
                val enTotal = pairScores["English"] ?: 0
                val ptTotal = pairScores["Portuguese"] ?: 0
                val frTotal = pairScores["French"] ?: 0
                val itTotal = pairScores["Italian"] ?: 0
                val looksSpanishSecond = w1.length >= 4 &&
                    (w1.endsWith("a") || w1.endsWith("o") || w1.endsWith("as") || w1.endsWith("os") ||
                        w1.endsWith("ar") || w1.endsWith("er") || w1.endsWith("ir") || w1.endsWith("ado") ||
                        w1.endsWith("ido") || w1.endsWith("ito") || w1.endsWith("ita") || w1.endsWith("ón") ||
                        w1.endsWith("ía") || w1.any { it in "áéíóúñ" })
                if (spTotal >= 4 && spTotal > maxOf(enTotal, ptTotal, frTotal, itTotal)) {
                    return "Spanish" to spTotal
                }
                if (w0 in SPANISH_SHORT_LEADERS && w0 != "a" && w0 != "la" && looksSpanishSecond &&
                    enTotal == 0 && frTotal <= 1 && ptTotal <= spTotal && itTotal <= spTotal
                ) {
                    return "Spanish" to maxOf(spTotal, 6)
                }
                if ((w0 == "la" || w0 == "el" || w0 == "los" || w0 == "las") && looksSpanishSecond &&
                    enTotal == 0 && frTotal == 0 && ptTotal == 0 && itTotal == 0 &&
                    foldedWhole !in FALSE_POSITIVE_PHRASES
                ) {
                    return "Spanish" to maxOf(spTotal, 6)
                }
            }
            if (words.size < 3) {
                if (words.size == 1) {
                    val w = words[0]
                    // Unmistakable single-word hits (e.g. "Corazón", "Despacito", "Saranghae", "Aishiteru", "Gurenge")
                    val matchingLangs = LEXICON.entries
                        .filter { (lang, map) -> lang != "English" && (map[w] ?: 0) >= 3 }
                        .map { it.key }
                    if (matchingLangs.size == 1 && (LEXICON["English"]?.get(w) ?: 0) == 0 && w.length >= 6) {
                        return matchingLangs.first() to 6
                    }
                }
                return null
            }
        } else if (words.size < 5) {
            return null
        }

        val scores = HashMap<String, Int>()
        for ((lang, weights) in LEXICON) {
            var score = 0
            for (w in words) {
                score += weights[w] ?: 0
            }
            if (score > 0) scores[lang] = score
        }

        val spanishDiaCount = lowered.count { it in "ñ¿¡" }
        if (spanishDiaCount > 0) scores["Spanish"] = (scores["Spanish"] ?: 0) + 5 * spanishDiaCount.coerceAtMost(4)
        val spanishAcuteCount = words.count { it.any { c -> c in "áéíóú" } && SPANISH_ACCENT_ENDINGS.containsMatchIn(it) }
        if (spanishAcuteCount > 0) scores["Spanish"] = (scores["Spanish"] ?: 0) + 3 * spanishAcuteCount.coerceAtMost(4)
        val spanishMorphCount = words.count { w ->
            w.length >= 6 && (
                w.endsWith("ito") || w.endsWith("ita") || w.endsWith("itos") || w.endsWith("itas") ||
                    w.endsWith("ando") || w.endsWith("iendo") || w.endsWith("mente") ||
                    w.endsWith("ción") || w.endsWith("sión")
                ) && (LEXICON["English"]?.get(w) ?: 0) == 0 && (LEXICON["Italian"]?.get(w) ?: 0) == 0
        }
        if (spanishMorphCount > 0 && (scores["Spanish"] ?: 0) > 0) {
            scores["Spanish"] = (scores["Spanish"] ?: 0) + 2 * spanishMorphCount.coerceAtMost(3)
        }

        val ptDiaCount = lowered.count { it in "ãõ" }
        if (ptDiaCount > 0) scores["Portuguese"] = (scores["Portuguese"] ?: 0) + 5 * ptDiaCount.coerceAtMost(4)
        val deDiaCount = lowered.count { it in "ßäöü" }
        if (deDiaCount > 0) scores["German"] = (scores["German"] ?: 0) + 4 * deDiaCount.coerceAtMost(4)
        val frDiaCount = lowered.count { it in "œàâèêëîïôùûç" }
        if (frDiaCount > 0 && ptDiaCount == 0) scores["French"] = (scores["French"] ?: 0) + 2 * frDiaCount.coerceAtMost(4)
        if (turkishUnique > 0) scores["Turkish"] = (scores["Turkish"] ?: 0) + 4 * turkishUnique.coerceAtMost(4)
        if (polishUnique > 0) scores["Polish"] = (scores["Polish"] ?: 0) + 4 * polishUnique.coerceAtMost(4)
        val swedishUnique = lowered.count { it in "åäö" }
        if (swedishUnique > 0 && (scores["Swedish"] ?: 0) > 0) scores["Swedish"] = (scores["Swedish"] ?: 0) + 3 * swedishUnique.coerceAtMost(3)

        val sorted = scores.entries.sortedByDescending { it.value }
        val top = sorted.firstOrNull() ?: return null
        val runnerUp = sorted.getOrNull(1)?.value ?: 0

        val minScore = if (strictShortText) 4 else 6
        if (top.value < minScore) return null
        if (top.value <= runnerUp || (runnerUp > 0 && top.value.toFloat() / runnerUp.toFloat() < 1.25f)) {
            return null
        }
        return top.key to top.value
    }

    /**
     * Maps regional/language-specific genres or Last.fm/iTunes/Deezer tags across all global regions
     * to the song's language.
     */
    fun inferLanguageFromGenre(genre: String?): String? {
        val raw = genre?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val g = foldForCompare(raw)
        return when {
            // East Asian
            "k pop" in g || "kpop" in g || "k rap" in g || "k indie" in g || "k rock" in g ||
                "k r b" in g || "korean" in g || "trot" in g -> "Korean"
            "j pop" in g || "jpop" in g || "j rock" in g || "jrock" in g || "j rap" in g || "j indie" in g ||
                "anime" in g || "anisong" in g || "vocaloid" in g || "enka" in g || "japanese" in g ||
                "kayokyoku" in g || "shibuya" in g || "visual kei" in g || "touhou" in g -> "Japanese"
            "c pop" in g || "cpop" in g || "mandopop" in g || "cantopop" in g || "chinese" in g ||
                "guofeng" in g || "taiwanese" in g || "hokkien" in g -> "Chinese"
            // South Asian
            "punjabi" in g || "bhangra" in g -> "Punjabi"
            "tamil" in g || "kollywood" in g -> "Tamil"
            "telugu" in g || "tollywood" in g -> "Telugu"
            "bengali" in g || "rabindra" in g -> "Bengali"
            "malayalam" in g || "mollywood" in g -> "Malayalam"
            "kannada" in g || "sandalwood" in g -> "Kannada"
            "marathi" in g -> "Marathi"
            "urdu" in g || "qawwali" in g || "ghazal" in g -> "Urdu"
            "bollywood" in g || "hindi" in g || "filmi" in g || "indian pop" in g || "desi" in g ||
                g == "indian" || "hindustani" in g -> "Hindi"
            // Southeast Asian
            "thai" in g || "t pop" in g || "luk thung" in g || "mor lam" in g -> "Thai"
            "vietnamese" in g || "v pop" in g -> "Vietnamese"
            "tagalog" in g || "pinoy" in g || "opm" in g || "p pop" in g || "filipino" in g -> "Tagalog"
            "indonesian" in g || "dangdut" in g || "indo pop" in g -> "Indonesian"
            "malay" in g -> "Malay"
            // Spanish / Latin
            "latin" in g || "reggaeton" in g || "regueton" in g || "urbano" in g || "bachata" in g ||
                "salsa" in g || "cumbia" in g || "merengue" in g || "vallenato" in g || "bolero" in g ||
                "corrido" in g || "norteno" in g || "banda" in g || "mariachi" in g || "ranchera" in g ||
                "tejano" in g || "grupera" in g || "sierreno" in g ||
                "regional mexican" in g || "musica mexicana" in g || "mexicana" in g ||
                "espanol" in g || "spanish" in g || "flamenco" in g || "trova" in g ||
                "dembow" in g || "guaracha" in g || "chicha" in g || "rock y alternativo" in g ||
                "baladas y boleros" in g || "musica tropical" in g || "latino" in g -> "Spanish"
            // Portuguese / Brazilian
            "bossa" in g || "mpb" in g || "sertanejo" in g || "pagode" in g || "forro" in g ||
                "samba" in g || "funk carioca" in g || "funk brasileiro" in g || "baile funk" in g ||
                "axe" == g || "brega" in g || "brazilian" in g || "portuguese" in g || "fado" in g -> "Portuguese"
            // European
            "french" in g || "chanson" in g || "variete" in g -> "French"
            "italian" in g || "italo" in g || "canzone" in g -> "Italian"
            "german" in g || "schlager" in g || "krautrock" in g || "deutschrock" in g || "deutschrap" in g -> "German"
            "russian" in g -> "Russian"
            "ukrainian" in g -> "Ukrainian"
            "polish" in g -> "Polish"
            "dutch" in g || "nederpop" in g -> "Dutch"
            "swedish" in g -> "Swedish"
            "norwegian" in g -> "Norwegian"
            "finnish" in g -> "Finnish"
            "danish" in g -> "Danish"
            "greek" in g || "rebetiko" in g || "laiko" in g -> "Greek"
            "romanian" in g || "manele" in g -> "Romanian"
            "hungarian" in g -> "Hungarian"
            "czech" in g -> "Czech"
            "catalan" in g -> "Catalan"
            // Middle East & Africa
            "arabic" in g || "khaliji" in g || "dabke" in g || "rai" == g || "egyptian" in g || "lebanese" in g -> "Arabic"
            "persian" in g || "iranian" in g || "farsi" in g -> "Persian"
            "turkish" in g || "arabesk" in g || "anatolian" in g -> "Turkish"
            "hebrew" in g || "israeli" in g || "mizrahi" in g -> "Hebrew"
            "swahili" in g || "bongo flava" in g -> "Swahili"
            "amharic" in g || "ethiopian" in g -> "Amharic"
            "instrumental" == g -> "Instrumental"
            else -> null
        }
    }

    /**
     * Infers a language hint from a list of Last.fm / MusicBrainz tags (ordered highest-vote first).
     */
    fun inferLanguageFromTags(tags: List<Pair<String, Int>>): String? {
        for ((name, count) in tags) {
            if (count <= 0) continue
            val g = foldForCompare(name)
            val mapped = when {
                g == "spanish" || g == "espanol" || g == "en espanol" || g == "cantautor" ||
                    g == "musica en espanol" || g == "spanish rock" || g == "spanish pop" ||
                    g == "mexican" || g == "colombian" || g == "argentinian" || g == "puerto rican" -> "Spanish"
                g == "portuguese" || g == "brazilian" || g == "brasil" -> "Portuguese"
                g == "french" || g == "francais" || g == "french pop" || g == "french rock" -> "French"
                g == "japanese" || g == "japan" || g == "nippon" -> "Japanese"
                g == "korean" || g == "korea" || g == "south korea" -> "Korean"
                g == "chinese" || g == "china" || g == "mandarin" || g == "cantonese" || g == "taiwanese" -> "Chinese"
                g == "hindi" || g == "indian" || g == "bollywood" -> "Hindi"
                g == "punjabi" -> "Punjabi"
                g == "tamil" -> "Tamil"
                g == "telugu" -> "Telugu"
                g == "bengali" -> "Bengali"
                g == "urdu" -> "Urdu"
                g == "german" || g == "deutsch" -> "German"
                g == "italian" || g == "italiano" -> "Italian"
                g == "russian" || g == "russia" -> "Russian"
                g == "ukrainian" || g == "ukraine" -> "Ukrainian"
                g == "arabic" || g == "arab" -> "Arabic"
                g == "persian" || g == "iranian" || g == "farsi" -> "Persian"
                g == "turkish" || g == "turkey" -> "Turkish"
                g == "thai" || g == "thailand" -> "Thai"
                g == "vietnamese" || g == "vietnam" -> "Vietnamese"
                g == "indonesian" || g == "indonesia" -> "Indonesian"
                g == "filipino" || g == "tagalog" || g == "opm" -> "Tagalog"
                g == "greek" || g == "greece" -> "Greek"
                g == "hebrew" || g == "israeli" -> "Hebrew"
                g == "polish" || g == "poland" -> "Polish"
                g == "dutch" || g == "netherlands" -> "Dutch"
                g == "swedish" || g == "sweden" -> "Swedish"
                g == "instrumental" -> "Instrumental"
                else -> inferLanguageFromGenre(name)
            }
            if (mapped != null) return mapped
        }
        return null
    }
}
