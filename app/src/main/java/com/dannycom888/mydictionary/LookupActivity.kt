package com.dannycom888.mydictionary

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * External lookup entry: other apps (e.g. My Reading) offer 「查字典」 in
 * their text-selection toolbar via ACTION_PROCESS_TEXT; Android shows
 * this activity's label there. We only READ the selected text — we never
 * set a result, so EXTRA_PROCESS_TEXT_READONLY needs no special handling
 * and the caller's text is never replaced.
 *
 * The activity has no UI: it sanitises the text and forwards it to
 * MainActivity, which runs the exact same submitted-query flow as typing
 * the word in the search box (waiting for the initial dictionary scan if
 * the app was cold-started by this intent).
 */
class LookupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val query = LookupText.sanitize(
            intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
        val target = Intent(this, MainActivity::class.java).apply {
            // Reuse the existing MainActivity (singleTop → onNewIntent)
            // instead of stacking a second one over a results page.
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (query != null) {
            target.putExtra(MainActivity.EXTRA_LOOKUP_QUERY, query)
        }
        startActivity(target)
        finish()
    }
}
