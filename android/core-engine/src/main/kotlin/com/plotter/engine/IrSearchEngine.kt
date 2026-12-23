package com.plotter.engine

import kotlin.math.ln
import kotlin.math.sqrt

data class IrDocument(val id: String, val title: String, val body: String, val tags: List<String> = emptyList())
data class IrSearchHit(val id: String, val score: Float)
data class IrSearchResponse(val hits: List<IrSearchHit>, val suggestion: String? = null)

class IrSearchEngine(documents: List<IrDocument>) {
    private val docs = documents
    private val gapEncodedIndex: Map<String, List<Int>>
    private val tfVectors: List<Map<String, Float>>
    private val tfNorms: FloatArray
    private val idf: Map<String, Float>
    private val vocabulary: List<String>
    private val stemToDisplay: Map<String, String>

    init {
        val postings = HashMap<String, MutableList<Int>>()
        val termFreqs = ArrayList<MutableMap<String, Int>>(docs.size)
        val displayMap = HashMap<String, String>()
        for (idx in docs.indices) {
            val tf = HashMap<String, Int>()
            val rawWords = "${docs[idx].title} ${docs[idx].body} ${docs[idx].tags.joinToString(" ")}"
                .lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && it !in STOP_WORDS }
            for (w in rawWords) {
                val term = stem(w)
                tf[term] = (tf[term] ?: 0) + 1
                val prev = displayMap[term]
                if (prev == null || w.length < prev.length) displayMap[term] = w
            }
            termFreqs.add(tf)
            for (term in tf.keys) postings.getOrPut(term) { ArrayList() }.add(idx)
        }
        stemToDisplay = displayMap
        gapEncodedIndex = postings.mapValues { (_, ids) -> encodeGaps(ids) }
        val n = docs.size.coerceAtLeast(1)
        idf = postings.mapValues { (_, ids) -> (ln((n + 1.0) / (ids.size + 1.0)) + 1.0).toFloat() }
        tfNorms = FloatArray(docs.size)
        tfVectors = termFreqs.mapIndexed { idx, tf ->
            var sumSq = 0.0
            val vec = HashMap<String, Float>(tf.size)
            for ((term, count) in tf) {
                val w = ((1.0 + ln(count.toDouble())) * (idf[term] ?: 1f)).toFloat()
                vec[term] = w; sumSq += w * w
            }
            tfNorms[idx] = sqrt(sumSq).toFloat()
            vec
        }
        vocabulary = postings.keys.sorted()
    }

    fun getGapEncodedPosting(term: String): List<Int> = gapEncodedIndex[stem(term.lowercase())] ?: emptyList()

    fun search(rawQuery: String): IrSearchResponse {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return IrSearchResponse(docs.map { IrSearchHit(it.id, 1f) })
        val isBool = Regex("\\b(AND|OR|NOT|not)\\b").containsMatchIn(trimmed)
        val candidates = if (isBool) evaluateBoolean(trimmed) else {
            val set = LinkedHashSet<Int>()
            for (t in tokenize(trimmed)) gapEncodedIndex[t]?.let { set.addAll(decodeGaps(it)) }
            set
        }
        val qTerms = tokenize(trimmed.replace(Regex("\\b(AND|OR|NOT|not)\\b"), " "))
        val scored = if (qTerms.isEmpty()) candidates.map { IrSearchHit(docs[it].id, 1f) } else {
            val qCounts = HashMap<String, Int>(); for (t in qTerms) qCounts[t] = (qCounts[t] ?: 0) + 1
            val qVec = HashMap<String, Float>(); var qSq = 0.0
            for ((t, c) in qCounts) { val w = ((1.0 + ln(c.toDouble())) * (idf[t] ?: 1f)).toFloat(); qVec[t] = w; qSq += w * w }
            val qNorm = sqrt(qSq).toFloat().coerceAtLeast(1e-6f)
            candidates.map { idx ->
                val dVec = tfVectors[idx]; val dNorm = tfNorms[idx].coerceAtLeast(1e-6f); var dot = 0f
                for ((t, qw) in qVec) dot += qw * (dVec[t] ?: 0f)
                IrSearchHit(docs[idx].id, (dot / (qNorm * dNorm)).coerceIn(0f, 1f))
            }.sortedByDescending { it.score }
        }
        return IrSearchResponse(scored, didYouMean(trimmed))
    }

    fun didYouMean(rawQuery: String): String? {
        val rawTokens = rawQuery.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() && it !in STOP_WORDS }
        if (rawTokens.isEmpty()) return null
        var changed = false
        val fixed = rawTokens.map { tok ->
            val st = stem(tok)
            if (gapEncodedIndex.containsKey(st)) tok else suggestTerm(st)?.also { changed = true } ?: tok
        }
        return if (changed) fixed.joinToString(" ") else null
    }

    fun suggestTerm(term: String, maxDistance: Int = 2): String? {
        var best: String? = null; var bestD = maxDistance + 1
        for (v in vocabulary) { val d = levenshteinDistance(term, v); if (d in 1 until bestD) { bestD = d; best = v } }
        return best?.let { stemToDisplay[it] ?: it }
    }

    private fun evaluateBoolean(query: String): Set<Int> {
        val tokens = query.replace("(", " ( ").replace(")", " ) ").split(Regex("\\s+")).filter { it.isNotBlank() }
        val allIds = docs.indices.toSet(); var pos = 0
        fun posting(word: String): Set<Int> = gapEncodedIndex[stem(word.lowercase().replace(Regex("[^a-z0-9]"), ""))]?.let { decodeGaps(it).toSet() } ?: emptySet()
        lateinit var parseOr: () -> Set<Int>
        fun parseAtom(): Set<Int> {
            if (pos >= tokens.size) return emptySet()
            val tok = tokens[pos++]
            return if (tok == "(") { val r = parseOr(); if (pos < tokens.size && tokens[pos] == ")") pos++; r } else posting(tok)
        }
        fun parseNot(): Set<Int> = if (pos < tokens.size && tokens[pos].equals("NOT", ignoreCase = true)) { pos++; allIds - parseNot() } else parseAtom()
        fun parseAnd(): Set<Int> {
            var l = parseNot()
            while (pos < tokens.size) {
                val next = tokens[pos]
                if (next == "AND") {
                    pos++
                    l = l intersect parseNot()
                } else if (next != "OR" && next != ")") {
                    l = l intersect parseNot()
                } else {
                    break
                }
            }
            return l
        }
        parseOr = { var l = parseAnd(); while (pos < tokens.size && tokens[pos] == "OR") { pos++; l = l union parseAnd() }; l }
        return parseOr()
    }

    companion object {
        val STOP_WORDS = setOf("a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "in", "is", "it", "not", "of", "on", "or", "that", "the", "to", "with")
        fun tokenize(text: String): List<String> = text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && it !in STOP_WORDS }.map(::stem)
        fun encodeGaps(sortedIds: List<Int>): List<Int> { var prev = 0; return sortedIds.map { id -> (id - prev).also { prev = id } } }
        fun decodeGaps(gaps: List<Int>): List<Int> { var acc = 0; return gaps.map { g -> (acc + g).also { acc = it } } }
        fun levenshteinDistance(a: String, b: String): Int = levenshteinMatrix(a, b)[a.length][b.length]
        fun levenshteinMatrix(a: String, b: String): Array<IntArray> {
            val dp = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) dp[i][0] = i; for (j in 0..b.length) dp[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            return dp
        }
        fun stem(raw: String): String {
            if (raw.length <= 2) return raw; var s = raw
            s = when { s.endsWith("sses") -> s.dropLast(2); s.endsWith("ies") -> s.dropLast(2); s.endsWith("ss") -> s; s.endsWith("s") -> s.dropLast(1); else -> s }
            s = when { s.endsWith("eed") -> if (measure(s.dropLast(3)) > 0) s.dropLast(1) else s; s.endsWith("ed") && hasVowel(s.dropLast(2)) -> clean1b(s.dropLast(2)); s.endsWith("ing") && hasVowel(s.dropLast(3)) -> clean1b(s.dropLast(3)); else -> s }
            if (s.endsWith("y") && hasVowel(s.dropLast(1))) s = s.dropLast(1) + "i"
            for ((suf, rep) in listOf("ational" to "ate", "tional" to "tion", "enci" to "ence", "anci" to "ance", "izer" to "ize", "ation" to "ate", "ator" to "ate", "alism" to "al", "iveness" to "ive", "fulness" to "ful", "ousness" to "ous", "aliti" to "al", "iviti" to "ive", "biliti" to "ble")) if (s.endsWith(suf)) { val b = s.dropLast(suf.length); if (measure(b) > 0) s = b + rep; break }
            for ((suf, rep) in listOf("icate" to "ic", "ative" to "", "alize" to "al", "iciti" to "ic", "ical" to "ic", "ful" to "", "ness" to "")) if (s.endsWith(suf)) { val b = s.dropLast(suf.length); if (measure(b) > 0) s = b + rep; break }
            for (suf in listOf("al", "ance", "ence", "er", "ic", "able", "ible", "ant", "ement", "ment", "ent", "ion", "ou", "ism", "ate", "iti", "ous", "ive", "ize")) if (s.endsWith(suf)) { val b = s.dropLast(suf.length); if (measure(b) > 1 && (suf != "ion" || b.endsWith("s") || b.endsWith("t"))) s = b; break }
            if (s.endsWith("e")) { val b = s.dropLast(1); if (measure(b) > 1 || (measure(b) == 1 && !endsCvc(b))) s = b }
            if (s.endsWith("ll") && measure(s.dropLast(1)) > 1) s = s.dropLast(1)
            return s
        }
        private fun isCons(s: String, i: Int): Boolean = when (s[i]) { 'a', 'e', 'i', 'o', 'u' -> false; 'y' -> i == 0 || !isCons(s, i - 1); else -> true }
        private fun hasVowel(s: String) = s.indices.any { !isCons(s, it) }
        private fun measure(s: String): Int {
            var m = 0; var i = 0; while (i < s.length && isCons(s, i)) i++
            while (i < s.length) { while (i < s.length && !isCons(s, i)) i++; if (i >= s.length) break; while (i < s.length && isCons(s, i)) i++; m++ }
            return m
        }
        private fun endsCvc(s: String) = s.length >= 3 && isCons(s, s.length - 1) && !isCons(s, s.length - 2) && isCons(s, s.length - 3) && s.last() !in setOf('w', 'x', 'y')
        private fun clean1b(b: String) = when {
            b.endsWith("at") || b.endsWith("bl") || b.endsWith("iz") -> b + "e"
            b.length >= 2 && b.last() == b[b.length - 2] && isCons(b, b.length - 1) && b.last() !in setOf('l', 's', 'z') -> b.dropLast(1)
            measure(b) == 1 && endsCvc(b) -> b + "e"; else -> b
        }
    }
}