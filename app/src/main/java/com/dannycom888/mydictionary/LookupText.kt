package com.dannycom888.mydictionary

/**
 * Pure logic for the external lookup entry (PROCESS_TEXT from other apps,
 * e.g. My Reading's 「查字典」 selection action): turn the raw selected
 * text into a query for the normal in-app search flow.
 */
object LookupText {

    /** Hard cap so an absurd selection can't become an absurd intent. */
    const val MAX_QUERY_CHARS = 200

    /**
     * Trim the incoming text and cap its length. Returns null for
     * null/blank input — the caller then just opens the app normally.
     * Longer text is truncated, not rejected: the engine's matching
     * decides what to do with it, same as a pasted in-app query.
     */
    fun sanitize(raw: CharSequence?): String? {
        val trimmed = raw?.toString()?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        return trimmed.take(MAX_QUERY_CHARS)
    }
}
