package com.janreins.tonnage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.janreins.tonnage.data.repository.HintFillStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class HintFillStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("hint_fills", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun persistentStoreKeepsHintFilledIdsAcrossInstances() {
        HintFillStore.persistent(context).add(listOf(11L, 12L, 13L))
        assertEquals(setOf(11L, 12L, 13L), HintFillStore.persistent(context).ids())
        HintFillStore.persistent(context).remove(listOf(12L))
        assertEquals(setOf(11L, 13L), HintFillStore.persistent(context).ids())
    }
}
