package com.gym.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Guards against the bug that wiped remembered weights and bests (Dec 2026): Firestore replaces a
 * map with an empty one when it's merged, so every merge write must go through [toMerge], which
 * never sends an empty map. Reads the repository's source, since Firestore can't run in tests.
 */
class MergeWritesSourceTest {
    @Test
    fun everyMergeWriteSendsOnlyNonEmptyParts() {
        val source = listOf("src/commonMain/kotlin/com/gym/app/GymRepository.kt", "composeApp/src/commonMain/kotlin/com/gym/app/GymRepository.kt")
            .map(::File).first { it.exists() }.readLines()
        val merges = source.withIndex().filter { "merge = true" in it.value }
        assertTrue(merges.isNotEmpty(), "expected the remembered-weights merge writes")
        for ((i, line) in merges) {
            assertTrue(
                Regex("""merge\.(weights|last|best)\?\.let""").containsMatchIn(line),
                "GymRepository.kt:${i + 1} merges without toMerge(), so it could send an empty map and wipe stored data: ${line.trim()}",
            )
        }
    }
}
