package io.github.abdurazaaqmohammed.medback

import android.content.SharedPreferences
import io.github.abdurazaaqmohammed.agent.ProviderRequestPolicy

/**
 * Which loop answers a chat turn.
 *
 * The switch is a setting, so putting him back on the old loop is a toggle and not a rebuild.
 * It is on by default, but only a keyed provider or the on-device model actually takes the new
 * path: a free provider keeps the old loop exactly as it is, because that path is what he has
 * today and nothing about it may change under him.
 */
object MedBackEngine {

    /** The setting, in the assistant's own preferences. */
    const val PREF_ENGINE = "medback_engine"

    /** Which downloaded model to run when the answer comes from the phone. */
    const val PREF_LOCAL_MODEL = "medback_local_model"

    /** Where the answer comes from: hosted, or the model on the phone. */
    const val PREF_BACKEND = "medback_backend"
    const val BACKEND_HOSTED = "hosted"
    const val BACKEND_LOCAL = "local"

    /** On unless he turns it off. */
    fun enabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(PREF_ENGINE, true)

    fun setEnabled(prefs: SharedPreferences, on: Boolean) {
        prefs.edit().putBoolean(PREF_ENGINE, on).apply()
    }

    fun backend(prefs: SharedPreferences): String = prefs.getString(PREF_BACKEND, BACKEND_HOSTED) ?: BACKEND_HOSTED

    fun usesLocalModel(prefs: SharedPreferences): Boolean =
        enabled(prefs) && backend(prefs) == BACKEND_LOCAL

    /**
     * The rule the whole switch rests on: the new loop never takes a free provider. Those
     * endpoints reject a tool list and pace at one reply per 45 seconds, and the code that
     * handles that today is the old loop, untouched.
     */
    fun usesNewLoop(prefs: SharedPreferences, baseUrl: String?): Boolean {
        if (!enabled(prefs)) return false
        if (usesLocalModel(prefs)) return true
        return !ProviderRequestPolicy.isFreeProvider(baseUrl ?: "")
    }
}
