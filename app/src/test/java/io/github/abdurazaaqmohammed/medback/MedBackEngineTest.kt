package io.github.abdurazaaqmohammed.medback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The switch, and the one rule it must never break: a free provider keeps the old loop.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MedBackEngineTest {

    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("medback_engine_test", Context.MODE_PRIVATE)

    @Test
    fun `the engine is on by default`() {
        prefs.edit().clear().commit()
        assertTrue(MedBackEngine.enabled(prefs))
    }

    @Test
    fun `a free provider never takes the new loop, whatever the setting says`() {
        prefs.edit().clear().commit()
        assertTrue(MedBackEngine.enabled(prefs))
        assertFalse("pollinations is the free default", MedBackEngine.usesNewLoop(prefs, "https://text.pollinations.ai/openai"))
        assertFalse(MedBackEngine.usesNewLoop(prefs, "https://flm.stonech.at/v1"))
        assertFalse(MedBackEngine.usesNewLoop(prefs, "https://blockrun.ai/api/v1"))
    }

    @Test
    fun `a keyed provider takes the new loop`() {
        prefs.edit().clear().commit()
        assertTrue(MedBackEngine.usesNewLoop(prefs, "https://api.openai.com/v1"))
        assertTrue(MedBackEngine.usesNewLoop(prefs, "https://generativelanguage.googleapis.com/v1beta/openai"))
    }

    @Test
    fun `turning the setting off puts every route back on the old loop`() {
        prefs.edit().clear().commit()
        MedBackEngine.setEnabled(prefs, false)
        assertFalse(MedBackEngine.usesNewLoop(prefs, "https://api.openai.com/v1"))
        assertFalse(MedBackEngine.usesNewLoop(prefs, "https://text.pollinations.ai/openai"))
        MedBackEngine.setEnabled(prefs, true)
        assertTrue(MedBackEngine.usesNewLoop(prefs, "https://api.openai.com/v1"))
    }

    @Test
    fun `the on-device model always takes the new loop, free or not`() {
        prefs.edit().clear().commit()
        prefs.edit().putString(MedBackEngine.PREF_BACKEND, MedBackEngine.BACKEND_LOCAL).commit()
        assertTrue(MedBackEngine.usesLocalModel(prefs))
        assertTrue(MedBackEngine.usesNewLoop(prefs, "https://text.pollinations.ai/openai"))
    }

    @Test
    fun `a backend left at hosted is hosted`() {
        prefs.edit().clear().commit()
        assertFalse(MedBackEngine.usesLocalModel(prefs))
        assertTrue(MedBackEngine.backend(prefs) == MedBackEngine.BACKEND_HOSTED)
    }
}
