package com.music.bitchord.data.lyrics

/**
 * One stamped run of text as a provider wrote it, its spacing untouched: a
 * word, or one syllable of one. [raw] keeps whatever whitespace sat around it,
 * because that whitespace is the only thing saying where one word stops.
 */
internal class TimedRun(val startMs: Long, val endMs: Long, val raw: String)

/**
 * Glues [runs] into words, each one keeping its runs as [LyricSyllable]s.
 *
 * Every format that times syllables says which ones belong together the same
 * way, by leaving the space out: Apple's `<span>e</span><span>nough</span>`,
 * an A2 line's `<00:31.83>e<00:31.99>nough `, QQ's `e(31839,157)nough(31996,533)`.
 * A run that neither ends in whitespace nor is followed by a run starting with
 * it is therefore the front of a word that carries on. A blank run — a lone
 * space, or the bare stamp that closes an A2 line — ends the word in hand.
 *
 * Two cases where a missing space says nothing:
 *
 *  - Han, kana and Thai are written without spaces at all, so leaving them out
 *    is not a decision about words. Each run there stays a word of its own, as
 *    it always was; glued, a whole line would become one word and lift as one.
 *  - A writer that puts no whitespace anywhere in the line is not stating word
 *    boundaries either, just omitting them. Each run stays a word, which is
 *    what these lines read as before syllables were looked for at all. Passing
 *    [spacingIsExplicit] says the caller rebuilt the spacing from a flag of its
 *    own, so even a line that is one long split word is believed.
 */
internal fun wordsFromRuns(runs: List<TimedRun>, spacingIsExplicit: Boolean = false): List<LyricWord> {
    val glue = spacingIsExplicit || runs.any { run -> run.raw.any(Char::isWhitespace) }

    val words = ArrayList<LyricWord>()
    val current = StringBuilder()
    val parts = ArrayList<LyricSyllable>()
    var start = 0L
    var end = 0L

    fun flush() {
        if (current.isNotEmpty()) {
            val text = current.toString()
            words += LyricWord(start, maxOf(start, end), text, LyricSyllable.normalized(parts, text.length))
        }
        current.setLength(0)
        parts.clear()
    }

    for (run in runs) {
        val content = run.raw.trim()
        if (content.isEmpty()) {
            flush()
            continue
        }
        val joins = glue && current.isNotEmpty() && !run.raw.first().isWhitespace() &&
            !current.last().isUnspacedScript() && !content.first().isUnspacedScript()
        if (!joins) flush()
        if (current.isEmpty()) {
            start = run.startMs
            end = run.startMs
        }
        val from = current.length
        current.append(content)
        val runEnd = maxOf(run.startMs, run.endMs)
        parts += LyricSyllable(run.startMs, runEnd, from, current.length)
        end = maxOf(end, runEnd)
        if (!glue || run.raw.last().isWhitespace()) flush()
    }
    flush()
    return words
}

/**
 * [this] without the stamps that only close the run before them.
 *
 * BetterLyrics-style LRC states both ends of every syllable, so between two
 * of them sit two stamps with nothing in between, the first one's end and the
 * next one's start:
 *
 * ```
 * <00:19.29><00:19.29>(Let <00:19.584><00:19.584>eve<00:19.822><00:19.822>ry
 * ```
 *
 * Read one run per stamp, every second run is empty, and [wordsFromRuns] takes
 * an empty run as the end of a word, so "every" came apart into "eve" and "ry".
 * The empty run has already done its job by this point: it is the end of the
 * run before it, which the caller took from the next stamp. Only the last run,
 * the closing stamp of the line, stays, since there it ends the line's last word.
 */
internal fun List<TimedRun>.withoutClosingStamps(): List<TimedRun> =
    filterIndexed { index, run -> run.raw.isNotEmpty() || index == lastIndex }

/** Scripts written without spaces between words. */
private fun Char.isUnspacedScript(): Boolean =
    this in '\u3400'..'\u9FFF' || // Han
        this in '\u3040'..'\u30FF' || // hiragana and katakana
        this in '\u3000'..'\u303F' || // CJK punctuation
        this in '\uFF00'..'\uFFEF' || // full-width forms
        this in '\u0E00'..'\u0E7F' // Thai

/** The `<mm:ss.xx>` stamp that opens each run of an "enhanced" A2 line. */
internal val WORD_STAMP = Regex("""<(\d{1,3}):(\d{2})[.:](\d{2,3})>""")

/**
 * The `<mm:ss.xx>` runs of an "enhanced" A2 line, as words.
 *
 * Each run ends where the next one starts, which is why a line written by
 * [toEnhancedLrc] closes with a bare stamp: that last one names no word, it
 * just states where the previous one stopped. A run with no text is
 * therefore a terminator rather than a word, here and in the files other
 * A2 writers produce.
 *
 * Empty for a plain line, which is what keeps [LyricLine.isWordSynced]
 * honest — a line-synced source stays line-synced through this.
 */
internal fun parseWordRuns(body: String): List<LyricWord> {
    val marks = WORD_STAMP.findAll(body).toList()
    if (marks.isEmpty()) return emptyList()
    val runs = marks.mapIndexed { index, mark ->
        val until = marks.getOrNull(index + 1)?.range?.first ?: body.length
        msOf(mark) to body.substring(mark.range.last + 1, until)
    }
    // The next run's stamp is this one's end — including when that run is
    // the closing terminator, which is the only thing that gives the last
    // word of a line an end at all. A run with no space after it is one
    // syllable of a word that carries on, which is how [toEnhancedLrc]
    // writes a word whose syllables were timed apart.
    return wordsFromRuns(
        runs.mapIndexed { index, (startMs, text) ->
            TimedRun(startMs, runs.getOrNull(index + 1)?.first ?: startMs, EnhancedLrc.decodeEntities(text))
        }.withoutClosingStamps(),
    )
}

private fun msOf(mark: MatchResult): Long {
    val (minutes, seconds, fraction) = mark.destructured
    val fractionMs = when (fraction.length) {
        2 -> fraction.toLong() * 10
        3 -> fraction.toLong()
        else -> 0L
    }
    return minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fractionMs
}

/**
 * The body of a `[bg:…]` row as the backing line it is: its own words and
 * stamps where it has them, else its text at [leadMs], the stamp of the
 * line it answers. Null when it carries no words.
 */
internal fun backgroundLine(body: String, leadMs: Long): LyricLine? {
    val text = EnhancedLrc.decodeEntities(body.replace(WORD_STAMP, "")).trim()
    if (text.isEmpty()) return null
    val words = parseWordRuns(body)
    return LyricLine(timeMs = words.firstOrNull()?.startMs ?: leadMs, text = text, words = words)
}
