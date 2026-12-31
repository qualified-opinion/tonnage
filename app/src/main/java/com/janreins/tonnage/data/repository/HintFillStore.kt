package com.janreins.tonnage.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Remembers which sets a progression hint filled. Without this, later sets look like copies of
 * the first and "Tick them and save" drops them. Survives process death; not part of the database.
 */
class HintFillStore(private val prefs: SharedPreferences? = null) {
    private val memory = mutableSetOf<Long>()

    fun ids(): Set<Long> = synchronized(this) {
        if (prefs != null) prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        else memory.toSet()
    }

    fun add(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        synchronized(this) {
            if (prefs != null) {
                val next = ids().map { it.toString() }.toMutableSet()
                ids.forEach { next += it.toString() }
                prefs.edit(commit = true) { putStringSet(KEY, next) }
            } else {
                memory += ids
            }
        }
    }

    fun remove(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        synchronized(this) {
            if (prefs != null) {
                val next = ids().map { it.toString() }.toMutableSet()
                ids.forEach { next -= it.toString() }
                prefs.edit(commit = true) { putStringSet(KEY, next) }
            } else {
                memory -= ids.toSet()
            }
        }
    }

    companion object {
        private const val KEY = "set_ids"

        fun persistent(context: Context) =
            HintFillStore(context.applicationContext.getSharedPreferences("hint_fills", Context.MODE_PRIVATE))
    }
}
