// A line-for-line port of the backend's position.rs, kept in its shape so the two can be
// compared side by side; restructuring it for these rules would make that harder.
@file:Suppress("ReturnCount", "CyclomaticComplexMethod", "ComplexCondition", "TooManyFunctions")

package org.daycompass.android.missions

// Fractional index keys for `Task.position`, ported from the backend's
// `src/missions/position.rs`: David Greenspan's scheme as in the `fractional-indexing`
// packages' `generateKeyBetween` (base 62, `a0` as the first key). An integer part whose
// first character encodes its length, then a fraction without trailing zeros. Using the same
// scheme lets the app and the dashboard insert between each other's keys. Keys are ASCII, so
// String comparison here is the wire format's bytewise order.

private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
private const val ZERO = '0'
private const val LAST = 'z'

/** The smallest integer part, which has no integer below it. */
private const val SMALLEST_INTEGER = "A00000000000000000000000000"

/** The wire format's limit on `position`. */
const val MAX_POSITION_CHARS = 64

/**
 * A key strictly between [a] and [b] (`null` meaning open-ended), or `null` if either is not a
 * key of this scheme, `a >= b`, or the result would be longer than a position may be.
 */
fun keyBetween(
    a: String?,
    b: String?,
): String? {
    if ((a != null && !isKey(a)) || (b != null && !isKey(b))) return null
    val key =
        when {
            a == null -> if (b == null) "a0" else before(b)
            b == null -> after(a)
            a >= b -> null
            else -> between(a, b)
        }
    return key?.takeIf { it.length <= MAX_POSITION_CHARS }
}

private fun before(b: String): String? {
    val (int, frac) = split(b) ?: return null
    return when {
        int == SMALLEST_INTEGER -> midpoint("", frac)?.let { int + it }
        int.length < b.length -> int
        else -> decrement(int)
    }
}

private fun after(a: String): String? {
    val (int, frac) = split(a) ?: return null
    return increment(int) ?: midpoint(frac, null)?.let { int + it }
}

private fun between(
    a: String,
    b: String,
): String? {
    val (intA, fracA) = split(a) ?: return null
    val (intB, fracB) = split(b) ?: return null
    if (intA == intB) return midpoint(fracA, fracB)?.let { intA + it }
    return increment(intA)?.takeIf { it < b } ?: midpoint(fracA, null)?.let { intA + it }
}

private fun digit(c: Char): Int? = DIGITS.indexOf(c).takeIf { it >= 0 }

/** How long the integer part is, from its first character. */
private fun integerLength(head: Char): Int? =
    when (head) {
        in 'a'..'z' -> head - 'a' + 2
        in 'A'..'Z' -> 'Z' - head + 2
        else -> null
    }

private fun split(key: String): Pair<String, String>? {
    val length = integerLength(key.firstOrNull() ?: return null) ?: return null
    return if (length <= key.length) key.take(length) to key.drop(length) else null
}

private fun isKey(key: String): Boolean {
    val (_, frac) = split(key) ?: return false
    // The smallest integer alone is no key: nothing could go before it.
    return key != SMALLEST_INTEGER && frac.lastOrNull() != ZERO && key.drop(1).all { digit(it) != null }
}

/** A fraction strictly between [a] and [b] (`null`: one), neither with a trailing zero. */
private fun midpoint(
    a: String,
    b: String?,
): String? {
    if ((b != null && a >= b) || a.lastOrNull() == ZERO || b?.lastOrNull() == ZERO) return null
    if (b != null) {
        // The common prefix, with `a` padded by zeros.
        val n = b.indices.takeWhile { a.getOrElse(it) { ZERO } == b[it] }.size
        if (n > 0) return midpoint(a.drop(n), b.drop(n))?.let { b.take(n) + it }
    }
    val digitA = if (a.isEmpty()) 0 else digit(a[0]) ?: return null
    val digitB = if (b == null) DIGITS.length else digit(b.firstOrNull() ?: return null) ?: return null
    return when {
        digitB > digitA + 1 -> DIGITS[(digitA + digitB + 1) / 2].toString()
        b != null && b.length > 1 -> b.take(1)
        else -> midpoint(a.drop(1), null)?.let { "${DIGITS[digitA]}$it" }
    }
}

/** The next integer part, or `null` past the largest. */
private fun increment(int: String): String? {
    val digits = StringBuilder(int.drop(1))
    for (i in digits.indices.reversed()) {
        val next = (digit(digits[i]) ?: return null) + 1
        if (next < DIGITS.length) {
            digits[i] = DIGITS[next]
            return "${int[0]}$digits"
        }
        digits[i] = ZERO
    }
    val head =
        when (int[0]) {
            'Z' -> return "a0"
            'z' -> return null
            else -> int[0] + 1
        }
    if (head > 'a') digits.append(ZERO) else digits.setLength(digits.length - 1)
    return "$head$digits"
}

/** The previous integer part, or `null` below the smallest. */
private fun decrement(int: String): String? {
    val digits = StringBuilder(int.drop(1))
    for (i in digits.indices.reversed()) {
        val current = digit(digits[i]) ?: return null
        if (current > 0) {
            digits[i] = DIGITS[current - 1]
            return "${int[0]}$digits"
        }
        digits[i] = LAST
    }
    val head =
        when (int[0]) {
            'a' -> return "Zz"
            'A' -> return null
            else -> int[0] - 1
        }
    if (head < 'Z') digits.append(LAST) else digits.setLength(digits.length - 1)
    return "$head$digits"
}
