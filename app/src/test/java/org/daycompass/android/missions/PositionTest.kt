package org.daycompass.android.missions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The backend's `src/missions/position.rs` tests, case for case. */
class PositionTest {
    /** The reference implementation's own base-62 cases. */
    @Test
    fun matchesTheReferenceImplementation() {
        val cases =
            listOf(
                Triple(null, null, "a0"),
                Triple(null, "a0", "Zz"),
                Triple(null, "Zz", "Zy"),
                Triple("a0", null, "a1"),
                Triple("a1", null, "a2"),
                Triple("a0", "a1", "a0V"),
                Triple("a1", "a2", "a1V"),
                Triple("a0V", "a1", "a0l"),
                Triple("Zz", "a0", "ZzV"),
                Triple("Zz", "a1", "a0"),
                Triple(null, "Y00", "Xzzz"),
                Triple("bzz", null, "c000"),
                Triple("a0", "a0V", "a0G"),
                Triple("a0", "a0G", "a08"),
                Triple("b125", "b129", "b127"),
                Triple("a0", "a1V", "a1"),
                Triple("Zz", "a01", "a0"),
                Triple(null, "a0V", "a0"),
                Triple(null, "b999", "b99"),
                Triple(null, "A000000000000000000000000001", "A000000000000000000000000000V"),
                Triple("zzzzzzzzzzzzzzzzzzzzzzzzzzy", null, "zzzzzzzzzzzzzzzzzzzzzzzzzzz"),
                Triple("zzzzzzzzzzzzzzzzzzzzzzzzzzz", null, "zzzzzzzzzzzzzzzzzzzzzzzzzzzV"),
            )
        for ((a, b, expected) in cases) assertEquals("$a $b", expected, keyBetween(a, b))
    }

    @Test
    fun refusesWhatIsNotAKeyOrNotInOrder() {
        val cases =
            listOf(
                null to "A00000000000000000000000000",
                "a00" to null,
                "a00" to "a1",
                "0" to "1",
                "a1" to "a0",
                "a1" to "a1",
                "a" to null,
                "a-" to null,
                "" to null,
            )
        for ((a, b) in cases) assertNull("$a $b", keyBetween(a, b))
    }

    @Test
    fun repeatedInsertsStayInOrderAndInBounds() {
        // Always between the first two: the worst case for key growth.
        var low = "a0"
        val high = "a1"
        repeat(100) {
            val key = keyBetween(low, high)!!
            assertTrue(low < key && key < high && key.length <= MAX_POSITION_CHARS)
            low = key
        }
        var last = "a0"
        repeat(1000) {
            val key = keyBetween(last, null)!!
            assertTrue(key > last)
            last = key
        }
    }
}
