package io.github.cyberowl7.nagare.core.model

import java.text.Normalizer
import kotlin.math.abs

/**
 * How closely a search matches a show's titles: romaji, English and native together, any part of any of them,
 * forgiving small typos, missing spaces and long-vowel spellings ("shounen" finds "Shōnen").
 *
 * [score] is 0 for no match and up to 1 for an exact title; sort by it to put the closest first.
 */
class TitleQuery(raw: String) {
    private val forms: List<Form> = forms(raw)

    /** True when there is nothing to look for (blank or only punctuation). */
    val isEmpty: Boolean get() = forms.first().text.isEmpty()

    fun score(title: AnimeTitle): Double = score(listOfNotNull(title.romaji, title.english, title.native))

    fun score(titles: Iterable<String>): Double {
        if (isEmpty) return 0.0
        var best = 0.0
        for (t in titles) {
            if (t.isBlank()) continue
            val candidates = forms(t)
            // The plain query against the plain title, the long-vowel-folded one against the folded title.
            for (i in forms.indices) best = maxOf(best, match(forms[i], candidates[i]) * if (i == 0) 1.0 else LOOSE_FACTOR)
            if (best >= 1.0) return 1.0
        }
        return best
    }

    fun matches(title: AnimeTitle): Boolean = score(title) >= MIN_SCORE

    private class Form(val text: String) {
        val compact: String = text.replace(" ", "")
        val words: List<String> = if (text.isEmpty()) emptyList() else text.split(' ')
    }

    companion object {
        /** Whether [text] is worth sending as a search: two characters or more once punctuation is dropped. */
        fun isSearchable(text: String): Boolean = normalize(text).trim().let { it.codePointCount(0, it.length) >= 2 }

        /** Below this, a title isn't shown as a match. */
        const val MIN_SCORE = 0.3

        /** The folded forms ("ou" → "o") match a little lower than the spelling as typed. */
        private const val LOOSE_FACTOR = 0.98

        private const val LATIN_END = 0x0250
        private val LONG_VOWELS = listOf("ou" to "o", "oo" to "o", "uu" to "u", "aa" to "a", "ii" to "i", "ee" to "e")

        /** Lower case, accents dropped, punctuation turned into single spaces: "Re:Zero − Starting Life" → "re zero starting life". */
        fun normalize(s: String): String {
            // Plain ASCII, as most titles are, has no accents to take apart: a search normalizes every show on the device.
            val ascii = s.all { it.code < 0x80 }
            val decomposed = (if (ascii) s else Normalizer.normalize(s, Normalizer.Form.NFD)).lowercase()
            val out = StringBuilder(decomposed.length)
            var space = false
            var base = ' '.code
            var i = 0
            // By code point, so kanji outside the Basic Multilingual Plane ("𠮟") count as letters, not two breaks.
            while (i < decomposed.length) {
                val c = decomposed.codePointAt(i)
                i += Character.charCount(c)
                // Accents come off Latin letters ("ō" → "o"); other scripts keep theirs (kana's dakuten).
                if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) {
                    if (base >= LATIN_END) out.appendCodePoint(c)
                    continue
                }
                base = c
                if (Character.isLetterOrDigit(c)) {
                    if (space && out.isNotEmpty()) out.append(' ')
                    out.appendCodePoint(c)
                    space = false
                } else {
                    space = true
                }
            }
            return if (ascii) out.toString() else Normalizer.normalize(out, Normalizer.Form.NFC)
        }

        private fun fold(s: String): String = LONG_VOWELS.fold(s) { acc, (from, to) -> acc.replace(from, to) }

        private fun forms(s: String): List<Form> {
            val n = normalize(s)
            return listOf(Form(n), Form(fold(n)))
        }

        /** Orders [items] by how well their titles match [query], closest first, dropping those that don't match. */
        fun <T> rank(query: String, items: Iterable<T>, titles: (T) -> AnimeTitle): List<T> {
            val q = TitleQuery(query)
            if (q.isEmpty) return emptyList()
            return items.map { it to q.score(titles(it)) }
                .filter { it.second >= MIN_SCORE }
                .sortedByDescending { it.second } // stable: equal scores keep their order
                .map { it.first }
        }

        private fun match(q: Form, t: Form): Double {
            if (q.text.isEmpty() || t.text.isEmpty()) return 0.0
            // How much of the title the query covers, to put "Naruto" above "Naruto: Shippuden" within a band.
            val closeness = (q.compact.length.toDouble() / t.compact.length).coerceAtMost(1.0) * 0.04
            return when {
                q.text == t.text -> 1.0
                q.compact == t.compact -> 0.97
                t.text.startsWith(q.text) -> 0.9 + closeness
                t.compact.startsWith(q.compact) -> 0.86 + closeness
                " ${t.text}".contains(" ${q.text}") -> 0.8 + closeness
                t.compact.contains(q.compact) && q.compact.length >= 3 -> 0.7 + closeness
                else -> maxOf(words(q, t), acronym(q, t), typo(q, t))
            }
        }

        /** Each query word against the title's words, in any order: whole word, start of a word, inside one, or a typo of one. */
        private fun words(q: Form, t: Form): Double {
            var total = 0.0
            var found = 0
            for (w in q.words) {
                val s = t.words.maxOf { word(w, it) }
                if (s > 0) found++
                total += s
            }
            if (found == 0) return 0.0
            val coverage = found.toDouble() / q.words.size
            if (coverage < 0.5) return 0.0
            val avg = total / q.words.size
            return if (coverage == 1.0) 0.35 + 0.3 * avg else 0.5 * avg * coverage
        }

        private fun word(q: String, t: String): Double = when {
            q == t -> 1.0
            t.startsWith(q) -> 0.85
            q.length >= 3 && t.contains(q) -> 0.65
            else -> {
                val allowed = allowedEdits(q.length)
                if (allowed == 0) {
                    0.0
                } else {
                    // A typo in the whole word, or in the part typed so far.
                    val whole = editDistance(q, t, allowed)
                    val prefix = if (t.length > q.length) editDistance(q, t.substring(0, q.length), allowed) else whole
                    when {
                        whole <= allowed -> 0.75 * (1 - whole.toDouble() / maxOf(q.length, t.length))
                        prefix <= allowed -> 0.6 * (1 - prefix.toDouble() / q.length)
                        else -> 0.0
                    }
                }
            }
        }

        /** "aot" for "Attack on Titan", "kny" for "Kimetsu no Yaiba". */
        private fun acronym(q: Form, t: Form): Double {
            if (q.words.size != 1 || q.compact.length < 2 || t.words.size < 2) return 0.0
            val initials = t.words.joinToString("") { it.take(1) }
            return when {
                initials == q.compact -> 0.75
                initials.startsWith(q.compact) && q.compact.length >= 3 -> 0.55
                else -> 0.0
            }
        }

        /** The query with a typo or two, as a whole: "shingeki no kyojn", "steins gat". */
        private fun typo(q: Form, t: Form): Double {
            val qc = q.compact
            if (qc.length < 4) return 0.0
            val allowed = allowedEdits(qc.length) + qc.length / 10
            val whole = editDistance(qc, t.compact, allowed)
            val prefix = if (t.compact.length > qc.length) editDistance(qc, t.compact.substring(0, qc.length), allowed) else whole
            return when {
                whole <= allowed -> 0.7 * (1 - whole.toDouble() / maxOf(qc.length, t.compact.length))
                prefix <= allowed -> 0.6 * (1 - prefix.toDouble() / qc.length)
                else -> 0.0
            }
        }

        private fun allowedEdits(length: Int): Int = when {
            length <= 3 -> 0
            length <= 5 -> 1
            else -> 2
        }

        /**
         * Edits (insert, delete, replace, swap two neighbours) between [a] and [b]. Past [max] it stops counting and
         * returns some number above it: a search compares its words with every title, and hardly any come close.
         */
        internal fun editDistance(a: String, b: String, max: Int = Int.MAX_VALUE - 1): Int {
            if (a == b) return 0
            if (abs(a.length - b.length) > max) return max + 1
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            var prev2 = IntArray(b.length + 1)
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            var closestBefore = 0
            for (i in 1..a.length) {
                cur[0] = i
                var closest = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                    cur[j] = v
                    closest = minOf(closest, v)
                }
                // Every way to the end passes this row or, by a swap, the one before.
                if (closest > max && closestBefore > max) return max + 1
                closestBefore = closest
                val t = prev2
                prev2 = prev
                prev = cur
                cur = t
            }
            return prev[b.length]
        }
    }
}
