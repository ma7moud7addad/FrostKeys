// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin.utils

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast
import androidx.core.app.LocaleManagerCompat
import androidx.core.content.edit
import com.macboard.keyboard.compat.locale
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.latin.RichInputMethodManager
import com.macboard.keyboard.latin.common.Constants.Separators
import com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue
import com.macboard.keyboard.latin.common.LocaleUtils
import com.macboard.keyboard.latin.common.LocaleUtils.constructLocale
import com.macboard.keyboard.latin.define.DebugFlags
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsSubtype
import com.macboard.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import com.macboard.keyboard.latin.utils.ScriptUtils.script
import java.util.Locale

object SubtypeSettings {
    /** @return enabled subtypes. If no subtypes are enabled, but a contextForFallback is provided,
     *  subtypes for system locales will be returned, or English if none found. */
    fun getEnabledSubtypes(fallback: Boolean = false): List<InputMethodSubtype> {
        if (fallback && enabledSubtypes.isEmpty())
            return getDefaultEnabledSubtypes()
        return enabledSubtypes
    }

    fun isEnabled(subtype: InputMethodSubtype?): Boolean = subtype in enabledSubtypes || subtype in getDefaultEnabledSubtypes()

    fun getAllAvailableSubtypes(): List<InputMethodSubtype> {
        val hasAdditionalArabic = additionalSubtypes.any { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        val resources = if (hasAdditionalArabic) {
            resourceSubtypesByLocale.values.flatten().filterNot { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        } else {
            resourceSubtypesByLocale.values.flatten()
        }
        return resources + additionalSubtypes
    }

    fun getMatchingMainLayoutNameForLocale(locale: Locale): String {
        val subtypes = resourceSubtypesByLocale.values.flatten()
        val name = LocaleUtils.getBestMatch(locale, subtypes) { it.locale() }?.mainLayoutName()
        if (name != null) return name
        return when (locale.script()) {
            ScriptUtils.SCRIPT_LATIN -> "qwerty"
            ScriptUtils.SCRIPT_ARMENIAN -> "armenian_phonetic"
            ScriptUtils.SCRIPT_CYRILLIC -> "ru"
            ScriptUtils.SCRIPT_GREEK -> "greek"
            ScriptUtils.SCRIPT_HEBREW -> "hebrew"
            ScriptUtils.SCRIPT_GEORGIAN -> "georgian"
            ScriptUtils.SCRIPT_BENGALI -> "bengali_unijoy"
            else -> throw RuntimeException("Wrong script supplied: ${locale.script()}")
        }
    }

    fun addEnabledSubtype(prefs: SharedPreferences, newSubtype: InputMethodSubtype) {
        val subtype = newSubtype.toSettingsSubtype()
        val existing = createSettingsSubtypes(prefs.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES)!!)
        val filtered = if (subtype.locale.language == LayoutUtils.LANGUAGE_ARABIC) {
            existing.filterNot { it.locale.language == LayoutUtils.LANGUAGE_ARABIC }
        } else {
            existing
        }
        val subtypes = filtered + subtype
        val newString = createPrefSubtypes(subtypes)
        prefs.edit { putString(Settings.PREF_ENABLED_SUBTYPES, newString) }

        if (newSubtype.locale().language == LayoutUtils.LANGUAGE_ARABIC) {
            enabledSubtypes.removeAll { it.locale().language == LayoutUtils.LANGUAGE_ARABIC && it != newSubtype }
        }
        if (newSubtype !in enabledSubtypes) {
            enabledSubtypes.add(newSubtype)
            enabledSubtypes.sortBy { it.locale().toLanguageTag() } // for consistent order
            RichInputMethodManager.getInstance().refreshSubtypeCaches()
        }
    }

    /** @return whether subtype was actually removed */
    fun removeEnabledSubtype(context: Context, subtype: InputMethodSubtype): Boolean {
        val prefs = context.prefs()
        if (!removeEnabledSubtype(prefs, subtype.toSettingsSubtype())) {
            if (SubtypeUtilsAdditional.isAdditionalSubtype(subtype))
                return false
            // We want to disable a built-in subtype, but can't. This might be because it was changed in method.xml, and we definitely should disable it
            val enabledFromSettings = createSettingsSubtypes(context.prefs().getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES)!!)
            val match = enabledFromSettings.firstOrNull {
                !it.isAdditionalSubtype(context.prefs())
                    && it.locale == subtype.locale()
                    && it.mainLayoutName() == subtype.mainLayoutNameOrQwerty()
            }
            // the match is done on locale and main layout name, like in loadEnabledSubtypes
            if (match == null || !removeEnabledSubtype(prefs, match)) {
                Log.e(TAG, "tried to disable built-in ${subtype.toSettingsSubtype()}, but failed")
                return false
            }
            else {
                Log.w(TAG, "had to do some workaround to actually disable $match")
            }
        }
        if (!enabledSubtypes.remove(subtype)) reloadEnabledSubtypes(context)
        else RichInputMethodManager.getInstance().refreshSubtypeCaches()
        return true
    }

    fun getSelectedSubtype(prefs: SharedPreferences): InputMethodSubtype {
        val selectedSubtype = prefs.getString(Settings.PREF_SELECTED_SUBTYPE, Defaults.PREF_SELECTED_SUBTYPE)!!.toSettingsSubtype()
        if (selectedSubtype.isAdditionalSubtype(prefs))
            return selectedSubtype.toAdditionalSubtype()
        // no additional subtype, must be a resource subtype

        val subtype = enabledSubtypes.firstOrNull { it.toSettingsSubtype() == selectedSubtype }
        if (subtype != null) {
            return subtype
        } else if (enabledSubtypes.isNotEmpty()) {
            Log.w(TAG, "selected subtype $selectedSubtype / ${prefs.getString(Settings.PREF_SELECTED_SUBTYPE, Defaults.PREF_SELECTED_SUBTYPE)} not found")
        }
        if (enabledSubtypes.isNotEmpty())
            return enabledSubtypes.first()
        val defaultSubtypes = getDefaultEnabledSubtypes()
        return defaultSubtypes.firstOrNull { it.locale() == selectedSubtype.locale && it.mainLayoutName() == it.mainLayoutName() }
            ?: defaultSubtypes.firstOrNull { it.locale().language == selectedSubtype.locale.language }
            ?: defaultSubtypes.first()
    }

    fun setSelectedSubtype(prefs: SharedPreferences, subtype: InputMethodSubtype) {
        val settingsSubtype = subtype.toSettingsSubtype()
        if (settingsSubtype.locale.toLanguageTag().isEmpty()) {
            Log.w(TAG, "tried to set subtype with empty locale: $settingsSubtype")
            return
        }
        prefs.edit { putString(Settings.PREF_SELECTED_SUBTYPE, settingsSubtype.toPref()) }
    }

    fun isAdditionalSubtype(subtype: InputMethodSubtype): Boolean = subtype in additionalSubtypes

    fun getAdditionalSubtypes(): List<InputMethodSubtype> = additionalSubtypes.toList()

    fun reloadSystemLocales(context: Context) {
        systemLocales.clear()
        try {
            val localeList = LocaleManagerCompat.getSystemLocales(context)
            (0 until localeList.size()).forEach {
                val locale = localeList[it]
                if (locale != null) systemLocales.add(locale)
            }
        } catch (_: Throwable) {
            systemLocales.add(context.resources.configuration.locale())
        }
        systemSubtypes.clear()
    }

    fun getSystemLocales(): List<Locale> = systemLocales.toList()

    fun getResourceSubtypesForLocale(locale: Locale): List<InputMethodSubtype> = resourceSubtypesByLocale[locale].orEmpty()

    fun getAvailableSubtypeLocales(): List<Locale> = resourceSubtypesByLocale.keys.toList()

    /**
     * Update subtypes that contain the layout. If new name is null (layout deleted) and the
     * subtype is now identical to a resource subtype, remove the subtype from additional subtypes.
     */
    @SuppressLint("UseKtx") // easier to read
    fun onRenameLayout(type: LayoutType, from: String, to: String?, context: Context) {
        val prefs = context.prefs()
        val editor = prefs.edit() // calling apply for each separate setting would result in an invalid intermediate state
        listOf(
            Settings.PREF_ADDITIONAL_SUBTYPES to Defaults.PREF_ADDITIONAL_SUBTYPES,
            Settings.PREF_ENABLED_SUBTYPES to Defaults.PREF_ENABLED_SUBTYPES,
            Settings.PREF_SELECTED_SUBTYPE to Defaults.PREF_SELECTED_SUBTYPE
        ).forEach { (key, default) ->
            val new = prefs.getString(key, default)!!.split(Separators.SETS).mapNotNullTo(mutableSetOf()) {
                if (it.isEmpty()) return@mapNotNullTo null
                val subtype = it.toSettingsSubtype()
                if (subtype.layoutName(type) == from) {
                    if (to == null) {
                        val defaultLayout = if (type !== LayoutType.MAIN) null
                            // if we just delete a main layout, we may end up with something like Hindi (QWERTY)
                            // so better replace it with a default layout for that locale
                            else resourceSubtypesByLocale[subtype.locale]?.first()?.mainLayoutName()
                        val newSubtype = if (defaultLayout == null) subtype.withoutLayout(type)
                            else subtype.withLayout(type, defaultLayout)
                        if (newSubtype.isSameAsDefault() && key == Settings.PREF_ADDITIONAL_SUBTYPES) null
                        else newSubtype.toPref()
                    }
                    else subtype.withLayout(type, to).toPref()
                }
                else subtype.toPref()
            }.joinToString(Separators.SETS)
            editor.putString(key, new)
        }
        editor.apply()
        if (Settings.readDefaultLayoutName(type, prefs) == from)
            Settings.writeDefaultLayoutName(to, type, prefs)
        reloadEnabledSubtypes(context)
    }

    fun reloadEnabledSubtypes(context: Context) {
        val prefs = context.prefs()
        migrateArabicSubtypes(prefs)
        enabledSubtypes.clear()
        loadAdditionalSubtypes(prefs)
        loadEnabledSubtypes(context)
        if (RichInputMethodManager.isInitialized())
            RichInputMethodManager.getInstance().refreshSubtypeCaches()
        updateSystemSubtypes(context)
    }

    fun createSettingsSubtypes(prefSubtypes: String): List<SettingsSubtype> =
        prefSubtypes.split(Separators.SETS).mapNotNull {
            if (it.isEmpty()) null
            else it.toSettingsSubtype()
        }

    fun createPrefSubtypes(subtypes: Collection<SettingsSubtype>): String =
        subtypes.map { it.toPref() }.toSortedSet().joinToString(Separators.SETS)

    fun init(context: Context) {
        SubtypeLocaleUtils.init(context) // necessary to get the correct getKeyboardLayoutSetName

        // necessary to set system locales at start, because for some weird reason (bug?)
        // LocaleManagerCompat.getSystemLocales(context) sometimes doesn't return all system locales
        reloadSystemLocales(context)

        val prefs = context.prefs()
        loadResourceSubtypes(context.resources)
        migrateArabicSubtypes(prefs)
        loadAdditionalSubtypes(prefs)
        loadEnabledSubtypes(context)
        updateSystemSubtypes(context)
    }

    fun shouldPreserveNoShiftKey(locale: Locale, mainLayoutName: String?): Boolean {
        if (locale.language == LayoutUtils.LANGUAGE_ARABIC && LayoutUtils.isArabicPresetLayout(mainLayoutName)) {
            return true
        }
        val subtypes = resourceSubtypesByLocale[locale] ?: return false
        subtypes.firstOrNull { it.mainLayoutName() == mainLayoutName }?.let {
            return it.containsExtraValueKey(ExtraValue.NO_SHIFT_KEY)
        }
        return false
    }

    fun isArabicPresetSubtype(subtype: SettingsSubtype): Boolean =
        subtype.locale.language == LayoutUtils.LANGUAGE_ARABIC
            && LayoutUtils.isArabicPresetLayout(subtype.mainLayoutName())

    fun showsAsCustomSubtype(subtype: InputMethodSubtype): Boolean =
        isAdditionalSubtype(subtype) && !isArabicPresetSubtype(subtype.toSettingsSubtype())

    @Suppress("SameReturnValue")
    private fun getDefaultEnabledSubtypes(): List<InputMethodSubtype> {
        if (systemSubtypes.isNotEmpty()) return systemSubtypes
        val subtypes = systemLocales.mapNotNull { locale ->
            val subtypesOfLocale = resourceSubtypesByLocale[locale]
            // get best match
                ?: LocaleUtils.getBestMatch(locale, resourceSubtypesByLocale.keys) {it}?.let { resourceSubtypesByLocale[it] }
            subtypesOfLocale?.firstOrNull()
        }
        if (subtypes.isEmpty()) {
            // hardcoded fallback to en-US for weird cases
            systemSubtypes.add(resourceSubtypesByLocale[Locale.US]!!.first())
        } else {
            systemSubtypes.addAll(subtypes)
        }
        return systemSubtypes
    }

    private fun loadResourceSubtypes(resources: Resources) {
        resourceSubtypesByLocale.clear()
        getResourceSubtypes(resources).forEach {
            resourceSubtypesByLocale.getOrPut(it.locale()) { ArrayList(2) }.add(it)
        }
    }

    private fun loadAdditionalSubtypes(prefs: SharedPreferences) {
        additionalSubtypes.clear()
        val additionalSubtypeString = prefs.getString(Settings.PREF_ADDITIONAL_SUBTYPES, Defaults.PREF_ADDITIONAL_SUBTYPES)!!
        val subtypes = SubtypeUtilsAdditional.createAdditionalSubtypes(additionalSubtypeString)
        additionalSubtypes.addAll(subtypes)
    }

    // requires loadResourceSubtypes to be called before
    private fun loadEnabledSubtypes(context: Context) {
        enabledSubtypes.clear()
        val prefs = context.prefs()
        val settingsSubtypes = createSettingsSubtypes(prefs.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES)!!)
        for (settingsSubtype in settingsSubtypes) {
            if (settingsSubtype.isAdditionalSubtype(prefs)) {
                enabledSubtypes.add(settingsSubtype.toAdditionalSubtype())
                continue
            }
            val subtypesForLocale = resourceSubtypesByLocale[settingsSubtype.locale]
            if (subtypesForLocale == null) {
                val message = "no resource subtype for $settingsSubtype"
                Log.w(TAG, message)
                if (DebugFlags.DEBUG_ENABLED)
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                else // don't remove in debug mode
                    removeEnabledSubtype(prefs, settingsSubtype)
                continue
            }

            val subtype = subtypesForLocale.firstOrNull { it.mainLayoutNameOrQwerty() == (settingsSubtype.mainLayoutName() ?: SubtypeLocaleUtils.QWERTY) }
            if (subtype == null) {
                val message = "subtype $settingsSubtype could not be loaded"
                Log.w(TAG, message)
                if (DebugFlags.DEBUG_ENABLED)
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                else // don't remove in debug mode
                    removeEnabledSubtype(prefs, settingsSubtype)
                continue
            }

            enabledSubtypes.add(subtype)
        }
    }

    /**
     * Migrates legacy or duplicate Arabic subtypes (including the legacy PREF_ARABIC_PRESET_LAYOUT
     * preference and any orphaned additional/enabled Arabic entries) into at most one canonical
     * Arabic entry (resource subtype when default, or a single replacing additional subtype with
     * NoShiftKey preserved for built-in Arabic presets).
     */
    private fun migrateArabicSubtypes(prefs: SharedPreferences) {
        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        val base = resourceSubtypesByLocale[arLocale]?.firstOrNull()?.toSettingsSubtype() ?: return

        val additionalRaw = prefs.getString(Settings.PREF_ADDITIONAL_SUBTYPES, Defaults.PREF_ADDITIONAL_SUBTYPES) ?: ""
        val additionalList = createSettingsSubtypes(additionalRaw)
        val enabledRaw = prefs.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES) ?: ""
        val enabledList = createSettingsSubtypes(enabledRaw)
        val selectedRaw = prefs.getString(Settings.PREF_SELECTED_SUBTYPE, Defaults.PREF_SELECTED_SUBTYPE) ?: ""
        val selectedSubtype = selectedRaw.takeIf { it.isNotEmpty() }?.toSettingsSubtype()

        val hasLegacyPresetKey = prefs.contains(Settings.PREF_ARABIC_PRESET_LAYOUT)
        val legacyPreset = prefs.getString(Settings.PREF_ARABIC_PRESET_LAYOUT, null)
            ?.takeIf { LayoutUtils.isArabicPresetLayout(it) }

        val arAdditional = additionalList.filter { it.locale.language == LayoutUtils.LANGUAGE_ARABIC }
        val nonArAdditional = additionalList.filterNot { it.locale.language == LayoutUtils.LANGUAGE_ARABIC }

        val staleSelectedAr = selectedSubtype?.takeIf {
            isArabicPresetSubtype(it) && it.mainLayoutName() != base.mainLayoutName()
        }
        val staleEnabledAr = enabledList.firstOrNull {
            isArabicPresetSubtype(it) && it.mainLayoutName() != base.mainLayoutName()
        }

        val rawSurvivor: SettingsSubtype? = when {
            arAdditional.isNotEmpty() -> {
                arAdditional.firstOrNull { selectedSubtype != null && it == selectedSubtype }
                    ?: arAdditional.firstOrNull { it in enabledList }
                    ?: arAdditional.first()
            }
            staleSelectedAr != null -> staleSelectedAr
            staleEnabledAr != null -> staleEnabledAr
            legacyPreset != null && legacyPreset != base.mainLayoutName() ->
                base.withMainLayoutAndLocaleDefaults(legacyPreset)
            else -> null
        }

        val survivor = rawSurvivor
            ?.let { SubtypeUtilsAdditional.normalizeSubtypeForStorage(it) }
            ?.takeUnless { it == base }

        val newAdditional = nonArAdditional + listOfNotNull(survivor)
        val targetAr = survivor ?: base

        var changed = hasLegacyPresetKey || newAdditional != additionalList

        val migratedEnabled = LinkedHashSet<SettingsSubtype>(enabledList.size)
        for (st in enabledList) {
            if (st.locale.language == LayoutUtils.LANGUAGE_ARABIC) {
                if (st != targetAr) changed = true
                migratedEnabled.add(targetAr)
            } else {
                migratedEnabled.add(st)
            }
        }
        if (migratedEnabled.size != enabledList.size) changed = true

        var newSelected: String? = null
        if (selectedSubtype != null && selectedSubtype.locale.language == LayoutUtils.LANGUAGE_ARABIC && selectedSubtype != targetAr) {
            newSelected = targetAr.toPref()
            changed = true
        }

        val savedAppUpdates = mutableMapOf<String, String>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX) && value is String && value.isNotEmpty()) {
                val saved = value.toSettingsSubtype()
                if (saved.locale.language == LayoutUtils.LANGUAGE_ARABIC && saved != targetAr) {
                    savedAppUpdates[key] = targetAr.toPref()
                    changed = true
                }
            }
        }

        if (changed) {
            prefs.edit {
                putString(Settings.PREF_ADDITIONAL_SUBTYPES, createPrefSubtypes(newAdditional))
                putString(Settings.PREF_ENABLED_SUBTYPES, createPrefSubtypes(migratedEnabled))
                if (newSelected != null) {
                    putString(Settings.PREF_SELECTED_SUBTYPE, newSelected)
                }
                savedAppUpdates.forEach { (k, v) -> putString(k, v) }
                if (hasLegacyPresetKey) {
                    remove(Settings.PREF_ARABIC_PRESET_LAYOUT)
                }
            }
        }
    }

    /** @return whether pref was changed */
    private fun removeEnabledSubtype(prefs: SharedPreferences, subtype: SettingsSubtype): Boolean {
        val oldSubtypes = createSettingsSubtypes(prefs.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES)!!)
        val newSubtypes = oldSubtypes - subtype
        if (oldSubtypes == newSubtypes)
            return false // already removed
        prefs.edit { putString(Settings.PREF_ENABLED_SUBTYPES, createPrefSubtypes(newSubtypes)) }
        if (subtype == prefs.getString(Settings.PREF_SELECTED_SUBTYPE, Defaults.PREF_SELECTED_SUBTYPE)!!.toSettingsSubtype()) {
            // switch subtype if the currently used one has been disabled
            try {
                val nextSubtype = RichInputMethodManager.getInstance().getNextSubtypeInThisIme(true)
                if (subtype == nextSubtype?.toSettingsSubtype())
                    KeyboardSwitcher.getInstance().switchToSubtype(getDefaultEnabledSubtypes().first())
                else
                    KeyboardSwitcher.getInstance().switchToSubtype(nextSubtype)
            } catch (_: Exception) { } // do nothing if RichInputMethodManager isn't initialized
        }
        return true
    }

    private fun updateSystemSubtypes(context: Context) {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager ?: return
            val imePackageName = context.packageName
            val imi = imm.inputMethodList.firstOrNull { it.packageName == imePackageName } ?: return
            val subtypes = getEnabledSubtypes(fallback = true)
            imm.setAdditionalInputMethodSubtypes(imi.id, subtypes.toTypedArray())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update system subtypes", e)
        }
    }

    private val enabledSubtypes = mutableListOf<InputMethodSubtype>()
    private val resourceSubtypesByLocale = LinkedHashMap<Locale, MutableList<InputMethodSubtype>>(100)
    private val additionalSubtypes = mutableListOf<InputMethodSubtype>()
    private val systemLocales = mutableListOf<Locale>()
    private val systemSubtypes = mutableListOf<InputMethodSubtype>()
    private val TAG = SubtypeSettings::class.simpleName
}
