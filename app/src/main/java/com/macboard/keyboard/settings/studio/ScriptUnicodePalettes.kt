// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import com.macboard.keyboard.latin.utils.ScriptUtils
import com.macboard.keyboard.latin.utils.ScriptUtils.script
import java.util.Locale

data class UnicodePaletteSection(
    val title: String,
    val chars: List<String>,
)

/**
 * Provides script-aware Unicode character palettes for the Visual Layout Studio's "Unicodes" tab.
 */
object ScriptUnicodePalettes {

    fun sectionsForLocale(locale: Locale): List<UnicodePaletteSection> =
        sectionsForScript(locale.script())

    fun sectionsForScript(script: String): List<UnicodePaletteSection> = when (script) {
        ScriptUtils.SCRIPT_ARABIC -> arabicSections
        ScriptUtils.SCRIPT_CYRILLIC -> cyrillicSections
        ScriptUtils.SCRIPT_GREEK -> greekSections
        ScriptUtils.SCRIPT_HEBREW -> hebrewSections
        ScriptUtils.SCRIPT_DEVANAGARI -> devanagariSections
        ScriptUtils.SCRIPT_HANGUL -> hangulSections
        ScriptUtils.SCRIPT_THAI -> thaiSections
        else -> latinSections
    }

    private val arabicSections = listOf(
        UnicodePaletteSection(
            "Arabic Letters",
            listOf(
                "ا", "ب", "ت", "ث", "ج", "ح", "خ", "د", "ذ", "ر", "ز", "س", "ش", "ص",
                "ض", "ط", "ظ", "ع", "غ", "ف", "ق", "ك", "ل", "م", "ن", "ه", "و", "ي",
                "ة", "ى", "أ", "إ", "آ", "ء", "ؤ", "ئ", "ٱ", "لا",
            )
        ),
        UnicodePaletteSection(
            "Harakat & Tatweel",
            listOf("َ", "ً", "ُ", "ٌ", "ِ", "ٍ", "ّ", "ْ", "ٰ", "ـ")
        ),
        UnicodePaletteSection(
            "Persian / Kurdish / Urdu",
            listOf("پ", "چ", "ژ", "گ", "ک", "ی", "ڤ", "ڵ", "ڕ", "ۆ", "ێ", "ە", "ٹ", "ڈ", "ڑ", "ں", "ہ", "ھ", "ے")
        ),
        UnicodePaletteSection(
            "Arabic Digits & Punctuation",
            listOf("٠", "١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "،", "؛", "؟", "«", "»", "٪", "﷼")
        ),
    )

    private val latinSections = listOf(
        UnicodePaletteSection(
            "Latin Letters",
            listOf(
                "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l", "m",
                "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z",
            )
        ),
        UnicodePaletteSection(
            "Accented & Extended Latin",
            listOf(
                "á", "à", "â", "ä", "ã", "å", "æ", "ç", "é", "è", "ê", "ë",
                "í", "ì", "î", "ï", "ñ", "ó", "ò", "ô", "ö", "õ", "ø", "œ",
                "ú", "ù", "û", "ü", "ý", "ÿ", "ß", "š", "ž", "č", "ć", "ł",
                "ğ", "ş", "ı", "đ", "þ", "ð",
            )
        ),
        UnicodePaletteSection(
            "Symbols & Punctuation",
            listOf(
                ".", ",", "!", "?", ":", ";", "-", "_", "'", "\"", "(", ")",
                "[", "]", "{", "}", "/", "\\", "@", "#", "$", "€", "£", "%",
                "&", "*", "+", "=", "<", ">", "~", "`", "^", "|", "…", "—",
            )
        ),
    )

    private val cyrillicSections = listOf(
        UnicodePaletteSection(
            "Cyrillic Letters",
            listOf(
                "а", "б", "в", "г", "д", "е", "ё", "ж", "з", "и", "й", "к", "л", "м",
                "н", "о", "п", "р", "с", "т", "у", "ф", "х", "ц", "ч", "ш", "щ", "ъ",
                "ы", "ь", "э", "ю", "я",
            )
        ),
        UnicodePaletteSection(
            "Extended Cyrillic",
            listOf("є", "і", "ї", "ґ", "ў", "ђ", "ј", "љ", "њ", "ћ", "џ", "ә", "ғ", "қ", "ң", "ө", "ұ", "ү", "һ")
        ),
        UnicodePaletteSection(
            "Punctuation & Currency",
            listOf("«", "»", "—", "…", "№", "₽", "₴", "₸", ".", ",", "!", "?", ":", ";")
        ),
    )

    private val greekSections = listOf(
        UnicodePaletteSection(
            "Greek Letters",
            listOf(
                "α", "β", "γ", "δ", "ε", "ζ", "η", "θ", "ι", "κ", "λ", "μ",
                "ν", "ξ", "ο", "π", "ρ", "σ", "ς", "τ", "υ", "φ", "χ", "ψ", "ω",
                "ά", "έ", "ή", "ί", "ό", "ύ", "ώ", "ϊ", "ϋ",
            )
        ),
        UnicodePaletteSection("Symbols", listOf(".", ",", ";", "·", "«", "»", "€", "—", "…")),
    )

    private val hebrewSections = listOf(
        UnicodePaletteSection(
            "Hebrew Letters",
            listOf(
                "א", "ב", "ג", "ד", "ה", "ו", "ז", "ח", "ט", "י", "כ", "ך", "ל", "מ",
                "ם", "נ", "ן", "ס", "ע", "פ", "ף", "צ", "ץ", "ק", "ר", "ש", "ת",
            )
        ),
        UnicodePaletteSection("Punctuation & Currency", listOf("׳", "״", "₪", ".", ",", "!", "?", ":", ";")),
    )

    private val devanagariSections = listOf(
        UnicodePaletteSection(
            "Devanagari Letters",
            listOf(
                "अ", "आ", "इ", "ई", "उ", "ऊ", "ए", "ऐ", "ओ", "औ",
                "क", "ख", "ग", "घ", "च", "छ", "ज", "झ", "ट", "ठ",
                "ड", "ढ", "ण", "त", "थ", "द", "ध", "न", "प", "फ",
                "ब", "भ", "म", "य", "र", "ल", "व", "श", "ष", "स", "ह",
            )
        ),
        UnicodePaletteSection("Matras & Symbols", listOf("ा", "ि", "ी", "ु", "ू", "े", "ै", "ो", "ौ", "ं", "ः", "्", "ँ", "।", "₹")),
    )

    private val hangulSections = listOf(
        UnicodePaletteSection(
            "Hangul Jamo",
            listOf(
                "ㄱ", "ㄴ", "ㄷ", "ㄹ", "ㅁ", "ㅂ", "ㅅ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
                "ㄲ", "ㄸ", "ㅃ", "ㅆ", "ㅉ",
                "ㅏ", "ㅑ", "ㅓ", "ㅕ", "ㅗ", "ㅛ", "ㅜ", "ㅠ", "ㅡ", "ㅣ", "ㅐ", "ㅔ",
            )
        ),
        UnicodePaletteSection("Punctuation & Currency", listOf("￦", ".", ",", "!", "?", "~", "…")),
    )

    private val thaiSections = listOf(
        UnicodePaletteSection(
            "Thai Consonants & Vowels",
            listOf(
                "ก", "ข", "ค", "ง", "จ", "ช", "ซ", "ด", "ต", "ถ", "ท", "น", "บ", "ป",
                "ผ", "พ", "ฟ", "ม", "ย", "ร", "ล", "ว", "ศ", "ส", "ห", "อ", "ฮ",
                "ะ", "า", "ิ", "ี", "ึ", "ื", "ุ", "ู", "เ", "แ", "โ", "ไ", "ใ", "่", "้", "๊", "๋", "์", "฿",
            )
        ),
    )
}
