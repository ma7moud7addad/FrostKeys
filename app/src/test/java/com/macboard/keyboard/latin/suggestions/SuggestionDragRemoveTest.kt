// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin.suggestions

import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuggestionDragRemoveTest {

    private val directExecutor = Executor { runnable -> runnable.run() }

    @Test
    fun dropZoneHitDetectionMatchesCenterAndHitSlop() {
        val targetX = 540f
        val targetY = 600f
        val radius = 96f
        val slop = 48f

        // Direct hit with finger at target center.
        assertTrue(
            SuggestionDragRemoveGeometry.isInsideTrashDropZone(
                fingerX = 540f,
                fingerY = 600f,
                pillCenterX = 540f,
                pillCenterY = 420f,
                targetCenterX = targetX,
                targetCenterY = targetY,
                targetRadiusPx = radius,
                hitSlopPx = slop,
            )
        )

        // Finger below target, but floating pill center enters target hit zone.
        assertTrue(
            SuggestionDragRemoveGeometry.isInsideTrashDropZone(
                fingerX = 540f,
                fingerY = 820f,
                pillCenterX = 540f,
                pillCenterY = 720f, // 120px from targetY <= 96 + 48 = 144
                targetCenterX = targetX,
                targetCenterY = targetY,
                targetRadiusPx = radius,
                hitSlopPx = slop,
            )
        )

        // Both finger and pill outside target radius + slop.
        assertFalse(
            SuggestionDragRemoveGeometry.isInsideTrashDropZone(
                fingerX = 200f,
                fingerY = 950f,
                pillCenterX = 200f,
                pillCenterY = 800f,
                targetCenterX = targetX,
                targetCenterY = targetY,
                targetRadiusPx = radius,
                hitSlopPx = slop,
            )
        )
    }

    @Test
    fun dropZoneHitDetectionHandlesZeroRadiusGracefully() {
        assertFalse(
            SuggestionDragRemoveGeometry.isInsideTrashDropZone(
                fingerX = 100f,
                fingerY = 100f,
                pillCenterX = 100f,
                pillCenterY = 100f,
                targetCenterX = 100f,
                targetCenterY = 100f,
                targetRadiusPx = 0f,
                hitSlopPx = 30f,
            )
        )
    }

    @Test
    fun floatingPillPositionsAboveFingerAndClampsToOverlayBounds() {
        val (cx, cy) = SuggestionDragRemoveGeometry.computeFloatingPillCenter(
            fingerLocalX = 540f,
            fingerLocalY = 1200f,
            pillWidthPx = 200f,
            pillHeightPx = 80f,
            verticalOffsetAboveFingerPx = 150f,
            overlayWidthPx = 1080f,
            overlayHeightPx = 2200f,
            horizontalMarginPx = 24f,
            topMarginPx = 32f,
        )
        assertEquals(540f, cx, 0.01f)
        assertEquals(1050f, cy, 0.01f)

        // Clamped near left edge and top edge.
        val (clampedLeftX, clampedTopY) = SuggestionDragRemoveGeometry.computeFloatingPillCenter(
            fingerLocalX = 10f,
            fingerLocalY = 40f,
            pillWidthPx = 200f,
            pillHeightPx = 80f,
            verticalOffsetAboveFingerPx = 150f,
            overlayWidthPx = 1080f,
            overlayHeightPx = 2200f,
            horizontalMarginPx = 24f,
            topMarginPx = 32f,
        )
        assertEquals(124f, clampedLeftX, 0.01f) // 24 + 200/2
        assertEquals(72f, clampedTopY, 0.01f)   // 32 + 80/2
    }

    @Test
    fun suppressedStorePersistsAcrossInstancesAndRespectsLocale() {
        val tempDir = Files.createTempDirectory("suppressed-suggestions-test").toFile()
        try {
            val enUs = Locale.US
            val enGb = Locale.UK
            val ar = Locale("ar")

            val store1 = SuppressedSuggestionsStore(tempDir, directExecutor)
            store1.suppress("Hello", enUs)
            store1.suppress("مرحبا", ar)

            // Same language (en-US / en-GB) shares suppression; case-insensitive for Latin.
            assertTrue(store1.isSuppressed("hello", enUs))
            assertTrue(store1.isSuppressed("HELLO", enGb))
            assertFalse(store1.isSuppressed("hello", ar))

            // Arabic word suppressed in Arabic locale only.
            assertTrue(store1.isSuppressed("مرحبا", ar))
            assertFalse(store1.isSuppressed("مرحبا", enUs))

            // Reload from disk in a brand-new store instance.
            val store2 = SuppressedSuggestionsStore(tempDir, directExecutor)
            assertTrue(store2.isSuppressed("hello", enUs))
            assertTrue(store2.isSuppressed("Hello", enGb))
            assertTrue(store2.isSuppressed("مرحبا", ar))

            // Filtering removes suppressed words while keeping others in order.
            assertEquals(
                listOf("world", "keyboard"),
                store2.filterSuppressedWords(listOf("Hello", "world", "hello", "keyboard"), enUs)
            )
            assertEquals(
                listOf("أهلاً"),
                store2.filterSuppressedWords(listOf("مرحبا", "أهلاً"), ar)
            )

            // Unsuppress removes from memory and disk.
            store2.unsuppress("hello", enUs)
            val store3 = SuppressedSuggestionsStore(tempDir, directExecutor)
            assertFalse(store3.isSuppressed("hello", enUs))
            assertTrue(store3.isSuppressed("مرحبا", ar))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
