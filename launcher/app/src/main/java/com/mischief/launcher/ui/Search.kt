package com.mischief.launcher.ui

import java.text.Normalizer
import java.util.Locale

// Plain Kotlin, no Android classes, so it is covered by fast JVM unit tests.

private val DIACRITICS = Regex("\\p{Mn}+")
private val WORD_SPLIT = Regex("[\\s\\-_.:/&+]+")

/** Lowercase without accents, so "Café" matches "cafe". */
fun normalizeForSearch(s: String): String =
    DIACRITICS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

/**
 * How well [label] matches [query]; lower is better, null is no match.
 * 0 starts with it, 1 a word starts with it, 2 contains it,
 * 3 the initials start with it ("gm" for Google Maps), 4 its letters appear in order.
 */
fun matchScore(label: String, query: String): Int? {
    val q = normalizeForSearch(query).trim()
    if (q.isEmpty()) return null
    val l = normalizeForSearch(label)
    if (l.startsWith(q)) return 0
    val words = l.split(WORD_SPLIT).filter { it.isNotEmpty() }
    if (words.any { it.startsWith(q) }) return 1
    if (l.contains(q)) return 2
    val initials = words.joinToString("") { it.take(1) }
    if (initials.startsWith(q.replace(" ", ""))) return 3
    var matched = 0
    for (c in l) {
        if (matched < q.length && c == q[matched]) matched++
    }
    return if (matched == q.length) 4 else null
}

/**
 * Items that match, best first. Among equally good matches, the one with the higher
 * [boost] (how often you open it) wins; then the original (alphabetical) order.
 */
fun <T> rankByQuery(items: List<T>, query: String, boost: (T) -> Int = { 0 }, label: (T) -> String): List<T> =
    items.mapNotNull { item -> matchScore(label(item), query)?.let { Triple(item, it, boost(item)) } }
        .sortedWith(compareBy<Triple<T, Int, Int>> { it.second }.thenByDescending { it.third })
        .map { it.first }

/** The drawer section an app belongs to: its first letter, or "#" for digits and symbols. */
fun sectionLetter(label: String): String {
    val c = normalizeForSearch(label).firstOrNull { !it.isWhitespace() } ?: return "#"
    return if (c.isLetter()) c.uppercaseChar().toString() else "#"
}
