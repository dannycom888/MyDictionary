package com.dannycom888.mydictionary

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The _.keep cleanup matcher (Storage.isStrayKeepPlaceholder) must be
 * conservative: it owns name + size only (folder scoping lives in the
 * caller, Storage.deleteStrayKeepPlaceholders). Only the app's own
 * 1-byte MediaStore placeholders may match — anything else on the
 * user's storage must be rejected.
 */
class KeepPlaceholderTest {

    @Test
    fun acceptsOwnPlaceholders() {
        assertTrue(Storage.isStrayKeepPlaceholder("_.keep", 1))
        assertTrue(Storage.isStrayKeepPlaceholder("_.keep", 0))
        assertTrue(Storage.isStrayKeepPlaceholder("_ (1).keep", 1))
        assertTrue(Storage.isStrayKeepPlaceholder("_ (3).keep", 1))
        assertTrue(Storage.isStrayKeepPlaceholder("_ (12).keep", 1))
    }

    @Test
    fun rejectsEverythingElse() {
        // wrong names
        assertFalse(Storage.isStrayKeepPlaceholder("keep", 1))
        assertFalse(Storage.isStrayKeepPlaceholder("a.keep", 1))
        assertFalse(Storage.isStrayKeepPlaceholder(".keep", 1))
        assertFalse(Storage.isStrayKeepPlaceholder("_.keep.txt", 1))
        assertFalse(Storage.isStrayKeepPlaceholder("_ (3).keep ", 1))
        assertFalse(Storage.isStrayKeepPlaceholder("_ ().keep", 1))
        assertFalse(Storage.isStrayKeepPlaceholder("_ (x).keep", 1))
        assertFalse(Storage.isStrayKeepPlaceholder("__(3).keep", 1))
        // right name, wrong size — a real file must never be deleted
        assertFalse(Storage.isStrayKeepPlaceholder("_ (3).keep", 100))
        assertFalse(Storage.isStrayKeepPlaceholder("_.keep", 2))
    }
}
