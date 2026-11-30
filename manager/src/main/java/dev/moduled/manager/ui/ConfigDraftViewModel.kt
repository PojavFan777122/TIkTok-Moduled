package dev.moduled.manager.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel

/** Saved config draft shared by the Compose editor and legacy editor entry point. */
class ConfigDraftViewModel(private val savedState: SavedStateHandle? = null) : ViewModel() {
    private var draftValue: String = savedState?.get<String>(STATE_DRAFT) ?: ""
    private var baselineValue: String = savedState?.get<String>(STATE_BASELINE) ?: ""
    private var loadedValue: Boolean = savedState?.get<Boolean>(STATE_LOADED) ?: false

    fun draft(): String = draftValue

    fun setDraft(value: String?) {
        draftValue = value ?: ""
        savedState?.set(STATE_DRAFT, draftValue)
        savedState?.set(STATE_DIRTY, isDirty())
    }

    fun baseline(): String = baselineValue

    fun setBaseline(value: String?) {
        baselineValue = value ?: ""
        savedState?.set(STATE_BASELINE, baselineValue)
        if (!loadedValue) {
            draftValue = baselineValue
            savedState?.set(STATE_DRAFT, draftValue)
            loadedValue = true
            savedState?.set(STATE_LOADED, true)
        }
        savedState?.set(STATE_DIRTY, isDirty())
    }

    fun isDirty(): Boolean = draftValue != baselineValue

    fun isLoaded(): Boolean = loadedValue

    fun markSaved(savedText: String?) {
        baselineValue = savedText ?: ""
        draftValue = baselineValue
        loadedValue = true
        savedState?.set(STATE_DRAFT, draftValue)
        savedState?.set(STATE_BASELINE, baselineValue)
        savedState?.set(STATE_LOADED, true)
        savedState?.set(STATE_DIRTY, false)
    }

    companion object {
        const val STATE_DRAFT = "config-draft"
        const val STATE_DIRTY = "config-dirty"
        const val STATE_BASELINE = "config-baseline"
        private const val STATE_LOADED = "config-loaded"
    }
}
