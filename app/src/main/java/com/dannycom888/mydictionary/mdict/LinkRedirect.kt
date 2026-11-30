package com.dannycom888.mydictionary.mdict

/**
 * MDX "@@@LINK=" redirect stubs (v1.0.5).
 *
 * Some dictionaries (Longman Language Activator heavily: 1,261 of its
 * 19,312 entries) store no content for a headword, only a stub whose
 * whole text is "@@@LINK=<target headword>" pointing at the real entry
 * in the SAME dictionary. Rendering the stub literally shows the user
 * "@@@LINK=have/not have" — resolve it instead.
 *
 * Pure logic over a lookup lambda so it is unit-testable without an
 * MDX fixture: chains are followed up to [MAX_HOPS] hops; a loop, a
 * missing target, or an over-long chain falls back to the ORIGINAL
 * stub text (never null, never blank, never a crash).
 */
object LinkRedirect {

    const val PREFIX = "@@@LINK="
    const val MAX_HOPS = 5

    /** Redirect target if [text] is a link stub, else null. */
    fun targetOf(text: String): String? {
        val t = text.trim()
        if (!t.startsWith(PREFIX)) return null
        return t.substring(PREFIX.length).trim().takeIf { it.isNotEmpty() }
    }

    fun isStub(text: String): Boolean = targetOf(text) != null

    /**
     * Resolve [firstText] (the raw entry text for the looked-up word)
     * through any chain of stubs, using [lookup] for same-dictionary
     * lookups of the targets.
     */
    fun resolve(
        firstText: String,
        lookup: (String) -> String?,
        maxHops: Int = MAX_HOPS,
    ): String {
        var current = firstText
        val seenTargets = HashSet<String>()
        var hops = 0
        while (true) {
            val target = targetOf(current) ?: return current
            if (hops >= maxHops) return firstText
            if (!seenTargets.add(target.uppercase())) return firstText // loop
            current = lookup(target) ?: return firstText // missing target
            hops++
        }
    }
}
