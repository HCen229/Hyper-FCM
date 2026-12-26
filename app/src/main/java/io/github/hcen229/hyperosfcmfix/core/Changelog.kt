package io.github.hcen229.hyperosfcmfix.core

import android.content.Context
import io.github.hcen229.hyperosfcmfix.R

object Changelog {
    const val CURRENT_VERSION_TAG = "v0.1.3"
    const val CURRENT_RELEASE_DATE = "2026-12-26"

    fun currentNotes(context: Context): String = context.getString(R.string.changelog_current_notes)
}
