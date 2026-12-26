package app.bysmuth.lyrics

import kotlin.math.max
import kotlin.math.min

/** Part of a line, sung between two moments. [from] and [to] are places in the line's text. */
class Word(val at: Long, val end: Long, val from: Int, val to: Int)

/** Times are milliseconds into the song. A line without text is a stretch without singing. [more] is the same line in another language. */
class Line(val at: Long, val end: Long, val text: String, val more: String = "", val words: List<Word> = emptyList())

class Lyrics(val lines: List<Line>, val timed: Boolean) {
    /** The line at this moment, or -1 before the first one. */
    fun at(ms: Long): Int {
        var lo = 0
        var hi = lines.size
        while (lo < hi) { val mid = (lo + hi) / 2; if (lines[mid].at <= ms) lo = mid + 1 else hi = mid }
        return lo - 1
    }

    companion object {
        /** Shorter pauses are not worth pointing out. */
        const val BREAK = 5000L

        private val stamp = Regex("""[\[<](\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?[]>]""")
        private val label = Regex("""\[(ti|ar|al|au|lr|by|offset|re|ve|length|la|tool|id|#)\s*:(.*)]""", RegexOption.IGNORE_CASE)

        private class Raw(val at: Long, val text: String, val words: List<Pair<Long, IntRange>>, val end: Long?)

        /** Reads plain text or LRC, also with a time for every word. null when there is nothing to show. */
        fun parse(source: String): Lyrics? {
            val rows = source.take(500_000).removePrefix("\uFEFF").lineSequence().map { it.replace('\u0000', ' ').trim() }.take(5000).toList()
            var offset = 0L
            val raw = ArrayList<Raw>()
            val plain = ArrayList<String>()
            for (row in rows) {
                val tag = label.matchEntire(row)
                if (tag != null) { if (tag.groupValues[1].equals("offset", true)) offset = tag.groupValues[2].trim().toLongOrNull() ?: 0; continue }
                plain += stamp.replace(row, "").trim()
                row(row, raw)
            }
            if (plain.all { it.isEmpty() }) return null
            // some files give every line the same time, which says nothing
            val timed = raw.any { it.text.isNotEmpty() } && (raw.size == 1 || raw.distinctBy { it.at }.size > 1)
            return if (timed) Lyrics(lines(raw, offset), true) else Lyrics(verses(plain), false)
        }

        /** One line of LRC. It may start with several times, for a line that comes back later. */
        private fun row(row: String, out: MutableList<Raw>) {
            val starts = ArrayList<Long>()
            var i = 0
            while (true) {
                while (i < row.length && row[i] == ' ') i++
                val m = stamp.matchAt(row, i)?.takeIf { row[i] == '[' } ?: break
                starts += ms(m)
                i = m.range.last + 1
            }
            val text = StringBuilder()
            val words = ArrayList<Pair<Long, IntRange>>()
            var at = starts.firstOrNull()
            var end: Long? = null
            fun piece(s: String) {
                val part = if (text.isEmpty() || text.last() == ' ') s.trimStart() else s
                val from = text.length
                text.append(part)
                val to = from + part.trimEnd().length
                val t = at
                if (to > from) { if (t != null) words += t to (from until to); end = null }
            }
            for (m in stamp.findAll(row, i)) {
                piece(row.substring(i, m.range.first))
                at = ms(m); end = at
                if (starts.isEmpty()) starts += ms(m)
                i = m.range.last + 1
            }
            piece(row.substring(i))
            if (starts.isEmpty()) return
            val line = text.trimEnd().toString()
            for (start in starts) {
                val later = start - starts[0]
                out += Raw(start, line, if (words.size > 1) words.map { it.first + later to it.second } else emptyList(), end?.plus(later))
            }
        }

        private fun ms(m: MatchResult): Long {
            val (min, sec, part) = m.destructured
            return min.toLong() * 60_000 + sec.toLong() * 1000 + part.padEnd(3, '0').ifBlank { "0" }.toLong()
        }

        private fun lines(raw: List<Raw>, offset: Long): List<Line> {
            val sorted = raw.sortedBy { it.at }
            val out = ArrayList<Line>()
            fun time(ms: Long) = max(0, ms - offset)
            var i = 0
            while (i < sorted.size) {
                // the same moment twice: a translation, or a stray empty line
                val same = sorted.subList(i, sorted.size).takeWhile { it.at == sorted[i].at }
                i += same.size
                val start = time(same[0].at)
                val next = sorted.getOrNull(i)?.let { time(it.at) }
                val texts = same.filter { it.text.isNotEmpty() }.distinctBy { it.text }
                val first = texts.firstOrNull()
                if (first == null) {
                    if (next != null && next - start >= BREAK) out += Line(start, next, "")
                    continue
                }
                val end = first.end?.let { time(it) } ?: next ?: (start + 5000)
                val words = first.words.mapIndexed { n, (at, range) ->
                    val from = time(at)
                    val to = first.words.getOrNull(n + 1)?.let { time(it.first) } ?: max(from, min(end, from + 250 + 90L * (range.last - range.first + 1)))
                    Word(from, max(from, to), range.first, range.last + 1)
                }
                out += Line(start, max(start, end), first.text, texts.drop(1).joinToString("\n") { it.text }, words)
                // the singing stops long before the next line starts
                if (first.end != null && next != null && next - end >= BREAK) out += Line(end, next, "")
            }
            if (out.isNotEmpty() && out[0].text.isNotEmpty() && out[0].at >= BREAK) out.add(0, Line(0, out[0].at, ""))
            return out
        }

        /** Without times, an empty line separates two verses. */
        private fun verses(rows: List<String>): List<Line> =
            rows.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }.let { r -> r.filterIndexed { i, s -> s.isNotEmpty() || r[i - 1].isNotEmpty() } }.map { Line(0, 0, it) }
    }
}
