package app.aks.journal

/**
 * Deterministic, schwa-deletion-aware Devanagari -> Roman Hinglish transliterator.
 *
 * Used in two places with zero extra models:
 * 1. Optional Roman Hinglish transcript output (easier to edit with an English keyboard).
 * 2. Cross-script phonetic indexing in [Search], so Roman queries ("papa ki tabiyat") find
 *    Devanagari transcripts ("पापा की तबीयत") and vice versa.
 *
 * Leaves Latin words, numbers, punctuation, and newlines untouched. Pure Kotlin, unit-tested.
 */
object HinglishScript {
    private val CONSONANTS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'ळ' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
        // Precomposed nukta forms (explicit Unicode escapes to avoid decomposed 2-char literals)
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "gh", '\u095B' to "z",
        '\u095C' to "r", '\u095D' to "rh", '\u095E' to "f", '\u095F' to "y",
    )

    private val NUKTA_MAP = mapOf(
        'क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z",
        'ड' to "r", 'ढ' to "rh", 'फ' to "f",
    )

    private val VOWELS = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee",
        'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri", 'ए' to "e",
        'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e",
    )

    private val MATRAS = mapOf(
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u",
        'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ॉ' to "o", 'ॅ' to "e",
    )

    private val LABIALS = setOf('प', 'फ', 'ब', 'भ', 'म')

    private const val HALANT = '्'
    private const val NUKTA = '़'

    private fun isDevanagari(c: Char): Boolean = c in '\u0900'..'\u097F'
    private fun isConsonant(c: Char): Boolean = c in CONSONANTS

    /** Converts Devanagari runs in [text] into natural Indian Roman Hinglish. */
    fun toRoman(text: String): String {
        if (text.none(::isDevanagari)) return text
        val out = StringBuilder(text.length + 16)
        var i = 0
        var sentenceStart = true
        while (i < text.length) {
            val c = text[i]
            when {
                c == '।' || c == '॥' -> {
                    out.append('.')
                    sentenceStart = true
                    i++
                }
                isDevanagari(c) -> {
                    val start = i
                    while (i < text.length && isDevanagari(text[i]) && text[i] != '।' && text[i] != '॥') i++
                    val roman = transliterateWord(text.substring(start, i))
                    if (sentenceStart && roman.isNotEmpty()) {
                        out.append(roman[0].uppercaseChar()).append(roman.substring(1))
                        sentenceStart = false
                    } else {
                        out.append(roman)
                    }
                }
                else -> {
                    out.append(c)
                    if (c in ".?!\n") sentenceStart = true
                    else if (!c.isWhitespace()) sentenceStart = false
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun transliterateWord(word: String): String {
        val sb = StringBuilder(word.length * 2)
        val n = word.length
        val consonantCount = word.count(::isConsonant)
        var i = 0
        while (i < n) {
            val c = word[i]
            when {
                c in VOWELS -> {
                    sb.append(VOWELS.getValue(c))
                    i++
                }
                c in CONSONANTS -> {
                    val hasNukta = i + 1 < n && word[i + 1] == NUKTA
                    val sound = if (hasNukta) NUKTA_MAP[c] ?: CONSONANTS.getValue(c) else CONSONANTS.getValue(c)
                    sb.append(sound)
                    i += if (hasNukta) 2 else 1

                    if (i < n && word[i] == HALANT) {
                        i++ // Explicit halant suppresses inherent schwa
                    } else if (i < n && word[i] in MATRAS) {
                        sb.append(MATRAS.getValue(word[i]))
                        i++
                    } else {
                        // Decide whether to emit inherent 'a' (schwa deletion for natural Hinglish).
                        val atWordEnd = i >= n || (i == n - 1 && (word[i] == 'ं' || word[i] == 'ँ' || word[i] == 'ः'))
                        val nextIsConsonantWithMatra = i < n && isConsonant(word[i]) && hasFollowingMatra(word, i)
                        val prevHadVowel = sb.length > sound.length && sb[sb.length - sound.length - 1] in "aeiou"
                        val deleteMedial = !atWordEnd && prevHadVowel && nextIsConsonantWithMatra
                        val emitSchwa = when {
                            atWordEnd -> consonantCount == 1 && !prevHadVowel
                            deleteMedial -> false
                            else -> true
                        }
                        if (emitSchwa) sb.append('a')
                    }
                }
                c == 'ं' || c == 'ँ' -> {
                    val next = if (i + 1 < n) word[i + 1] else '\u0000'
                    sb.append(if (next in LABIALS) 'm' else 'n')
                    i++
                }
                c == 'ः' -> {
                    sb.append('h')
                    i++
                }
                c in MATRAS -> {
                    sb.append(MATRAS.getValue(c))
                    i++
                }
                c in '०'..'९' -> {
                    sb.append(('0'.code + (c.code - '०'.code)).toChar())
                    i++
                }
                else -> i++
            }
        }
        return sb.toString()
    }

    private fun hasFollowingMatra(word: String, idx: Int): Boolean {
        var j = idx + 1
        if (j < word.length && word[j] == NUKTA) j++
        return j < word.length && word[j] in MATRAS
    }
}
