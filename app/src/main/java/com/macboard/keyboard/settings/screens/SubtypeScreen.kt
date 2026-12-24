package com.macboard.keyboard.settings.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.macboard.keyboard.settings.preferences.SettingsSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_ALL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_MAIN
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_MORE
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_NORMAL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.hasLocalizedNumberRow
import com.macboard.keyboard.keyboard.internal.keyboard_parser.morePopupKeysResId
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.Constants.Separators
import com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue
import com.macboard.keyboard.latin.common.Links
import com.macboard.keyboard.latin.common.LocaleUtils.constructLocale
import com.macboard.keyboard.latin.common.LocaleUtils.localizedDisplayName
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsSubtype
import com.macboard.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutType.Companion.displayNameId
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.ScriptUtils
import com.macboard.keyboard.latin.utils.ScriptUtils.script
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils.displayName
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.SubtypeUtilsAdditional
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.getDictionaryLocales
import com.macboard.keyboard.latin.utils.getSecondaryLocales
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.latin.utils.htmlToAnnotated
import com.macboard.keyboard.latin.utils.mainLayoutName
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.latin.utils.withHtmlLink
import com.macboard.keyboard.latin.utils.withMainLayoutAndLocaleDefaults
import com.macboard.keyboard.settings.ActionRow
import com.macboard.keyboard.latin.utils.DefaultButton
import com.macboard.keyboard.latin.utils.DeleteButton
import com.macboard.keyboard.settings.DropDownField
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import dev.chrisbanes.haze.haze
import com.macboard.keyboard.settings.LocalHazeState
import com.macboard.keyboard.settings.LocalSearchInnerPadding
import com.macboard.keyboard.settings.LocalSearchState
import com.macboard.keyboard.settings.SearchScreen
import com.macboard.keyboard.settings.SettingsActivity
import com.macboard.keyboard.latin.utils.Theme
import com.macboard.keyboard.latin.utils.previewDark
import com.macboard.keyboard.settings.WithSmallTitle
import com.macboard.keyboard.settings.dialogs.ConfirmationDialog
import com.macboard.keyboard.settings.dialogs.LayoutEditDialog
import com.macboard.keyboard.settings.dialogs.ListPickerDialog
import com.macboard.keyboard.settings.dialogs.MultiListPickerDialog
import com.macboard.keyboard.settings.dialogs.ReorderDialog
import com.macboard.keyboard.settings.initPreview
import com.macboard.keyboard.settings.layoutFilePicker
import com.macboard.keyboard.settings.layoutIntent
import com.macboard.keyboard.settings.GetIconOrEmpty
import com.macboard.keyboard.settings.studio.StudioPage
import com.macboard.keyboard.settings.studio.VisualLayoutStudioDialog
import java.util.Locale

@Composable
fun SubtypeScreen(
    initialSubtype: SettingsSubtype,
    onClickBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    var currentSubtypeString by rememberSaveable { mutableStateOf(initialSubtype.toPref()) }
    val currentSubtype = currentSubtypeString.toSettingsSubtype()
    fun setCurrentSubtype(subtype: SettingsSubtype) {
        SubtypeUtilsAdditional.changeAdditionalSubtype(currentSubtype, subtype, ctx)
        currentSubtypeString = subtype.toPref()
    }
    LaunchedEffect(currentSubtypeString) {
        if (ScriptUtils.scriptSupportsUppercase(currentSubtype.locale)) return@LaunchedEffect
        // update the noShiftKey extra value
        val mainLayout = currentSubtype.mainLayoutName()
        val noShiftKey = if (mainLayout != null && LayoutUtilsCustom.isCustomLayout(mainLayout)) {
            // determine from layout
            val content = LayoutUtilsCustom.getLayoutFile(mainLayout, LayoutType.MAIN, ctx).readText()
            !content.contains("\"shift_state_selector\"")
        } else {
            // determine from subtype with same layout
            SubtypeSettings.getResourceSubtypesForLocale(currentSubtype.locale)
                .firstOrNull { it.mainLayoutName() == mainLayout }
                ?.containsExtraValueKey(ExtraValue.NO_SHIFT_KEY) ?: false
        }
        if (!noShiftKey && currentSubtype.hasExtraValueOf(ExtraValue.NO_SHIFT_KEY))
            setCurrentSubtype(currentSubtype.without(ExtraValue.NO_SHIFT_KEY))
        else if (noShiftKey && !currentSubtype.hasExtraValueOf(ExtraValue.NO_SHIFT_KEY))
            setCurrentSubtype(currentSubtype.with(ExtraValue.NO_SHIFT_KEY))
    }

    val availableLocalesForScript = getAvailableSecondaryLocales(ctx, currentSubtype.locale).sortedBy { it.toLanguageTag() }
    var showSecondaryLocaleDialog by remember { mutableStateOf(false) }
    var showKeyOrderDialog by remember { mutableStateOf(false) }
    var showHintOrderDialog by remember { mutableStateOf(false) }
    var showMorePopupsDialog by remember { mutableStateOf(false) }
    var showMasterStudio by remember { mutableStateOf(false) }
    var masterCodeEditor by remember { mutableStateOf<Triple<LayoutType, String, String?>?>(null) }
    var pendingDeleteSecondary by remember { mutableStateOf<Pair<LayoutType, String>?>(null) }
    val scrollState = rememberScrollState()
    val customMainLayouts = LayoutUtilsCustom.getLayoutFiles(LayoutType.MAIN, ctx, currentSubtype.locale).map { it.name }
    SearchScreen(
        onClickBack = onClickBack,
        icon = {
            IconButton(onClick = { showMasterStudio = true }) {
                Icon(
                    painterResource(R.drawable.ic_edit),
                    contentDescription = stringResource(R.string.edit_layout),
                )
            }
        },
        title = { Text(currentSubtype.toAdditionalSubtype().displayName()) },
        itemContent = { },
        filteredItems = { emptyList<String>() }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
                        MainLayoutRow(currentSubtype, customMainLayouts) { setCurrentSubtype(it) }
                if (availableLocalesForScript.size > 1) {
                    WithSmallTitle(stringResource(R.string.secondary_locale)) {
                        ActionRow(onClick = { showSecondaryLocaleDialog = true }) {
                            val text = getSecondaryLocales(currentSubtype.extraValues).joinToString(", ") {
                                it.localizedDisplayName(ctx.resources)
                            }.ifEmpty { stringResource(R.string.action_none) }
                            Text(text, modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp)
                            )
                        }
                    }
                }
                WithSmallTitle(stringResource(R.string.popup_order_and_hint_source)) {
                    ActionRow(onClick = { showKeyOrderDialog = true }) {
                        Text(stringResource(R.string.popup_order),
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp)
                        )
                        DefaultButton(currentSubtype.getExtraValueOf(ExtraValue.POPUP_ORDER) == null) {
                            setCurrentSubtype(currentSubtype.without(ExtraValue.POPUP_ORDER))
                        }
                    }
                    ActionRow(onClick = { showHintOrderDialog = true }) {
                        Text(stringResource(R.string.hint_source),
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp)
                        )
                        DefaultButton(currentSubtype.getExtraValueOf(ExtraValue.HINT_ORDER) == null) {
                            setCurrentSubtype(currentSubtype.without(ExtraValue.HINT_ORDER))
                        }
                    }
                }
                if (currentSubtype.locale.script() == ScriptUtils.SCRIPT_LATIN) {
                    WithSmallTitle(stringResource(R.string.show_popup_keys_title)) {
                        val explicitValue = currentSubtype.getExtraValueOf(ExtraValue.MORE_POPUPS)
                        val value = explicitValue ?: prefs.getString(
                            Settings.PREF_MORE_POPUP_KEYS,
                            Defaults.PREF_MORE_POPUP_KEYS
                        )!!
                        ActionRow(onClick = { showMorePopupsDialog = true }) {
                            Text(stringResource(morePopupKeysResId(value)),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp)
                            )
                            DefaultButton(explicitValue == null) {
                                setCurrentSubtype(currentSubtype.without(ExtraValue.MORE_POPUPS))
                            }
                        }
                    }
                }
                if (hasLocalizedNumberRow(currentSubtype.locale, ctx)) {
                    val checked = currentSubtype.getExtraValueOf(ExtraValue.LOCALIZED_NUMBER_ROW)?.toBoolean()
                    WithSmallTitle(stringResource(R.string.number_row)) {
                        ActionRow {
                            Text(stringResource(R.string.localized_number_row),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp)
                            )
                            SettingsSwitch(
                                checked = checked ?: prefs.getBoolean(
                                    Settings.PREF_LOCALIZED_NUMBER_ROW,
                                    Defaults.PREF_LOCALIZED_NUMBER_ROW
                                ),
                                onCheckedChange = {
                                    setCurrentSubtype(currentSubtype.with(ExtraValue.LOCALIZED_NUMBER_ROW, it.toString()))
                                }
                            )
                            DefaultButton(checked == null) {
                                setCurrentSubtype(currentSubtype.without(ExtraValue.LOCALIZED_NUMBER_ROW))
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text(
                    stringResource(R.string.settings_screen_secondary_layouts),
                    style = MaterialTheme.typography.titleMedium
                )
                LayoutType.entries.forEach { type ->
                    if (type == LayoutType.MAIN) return@forEach
                    WithSmallTitle(stringResource(type.displayNameId)) {
                        val explicitLayout = currentSubtype.layoutName(type)
                        val layout = explicitLayout ?: Settings.readDefaultLayoutName(type, prefs)
                        val defaultLayouts = LayoutUtils.getAvailableLayouts(type, ctx)
                        val customLayouts = LayoutUtilsCustom.getLayoutFiles(type, ctx).map { it.name }
                        DropDownField(
                            items = defaultLayouts + customLayouts,
                            selectedItem = layout,
                            onSelected = {
                                setCurrentSubtype(currentSubtype.withLayout(type, it))
                            },
                            extraButton = {
                                DefaultButton(explicitLayout == null) {
                                    setCurrentSubtype(currentSubtype.withoutLayout(type))
                                }
                            },
                            selectedItemContent = { selected ->
                                val selectedDisplay =
                                    if (LayoutUtilsCustom.isCustomLayout(selected)) LayoutUtilsCustom.getDisplayName(selected)
                                    else selected.getStringResourceOrName("layout_", ctx)
                                Text(selectedDisplay)
                            },
                        ) {
                            val isCustom = LayoutUtilsCustom.isCustomLayout(it)
                            val displayName =
                                if (isCustom) LayoutUtilsCustom.getDisplayName(it)
                                else it.getStringResourceOrName("layout_", ctx)
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.widthIn(min = 200.dp).fillMaxWidth()
                            ) {
                                Text(displayName)
                                if (isCustom) {
                                    IconButton(onClick = { pendingDeleteSecondary = type to it }) {
                                        Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.delete))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        if (pendingDeleteSecondary != null) {
            val (delType, delName) = pendingDeleteSecondary!!
            val others = SubtypeSettings.getAdditionalSubtypes()
                .filter { st -> st.toSettingsSubtype().layoutName(delType) == delName }
                .any { st -> st.toSettingsSubtype() != currentSubtype }
            ConfirmationDialog(
                onDismissRequest = { pendingDeleteSecondary = null },
                confirmButtonText = stringResource(R.string.delete),
                title = { Text(stringResource(R.string.delete_layout, LayoutUtilsCustom.getDisplayName(delName))) },
                content = { if (others) Text(stringResource(R.string.layout_in_use)) },
                onConfirmed = {
                    if (delName == currentSubtype.layoutName(delType)) {
                        setCurrentSubtype(currentSubtype.withoutLayout(delType))
                    }
                    LayoutUtilsCustom.deleteLayout(delName, delType, ctx)
                    (ctx.getActivity() as? SettingsActivity)?.prefChanged()
                    KeyboardSwitcher.getInstance().setThemeNeedsReload()
                }
            )
        }
        if (showMasterStudio) {
            val activeMainName = currentSubtype.mainLayoutName() ?: SubtypeLocaleUtils.QWERTY
            val activeMainContent = runCatching {
                if (LayoutUtilsCustom.isCustomLayout(activeMainName)) {
                    LayoutUtilsCustom.getLayoutFile(activeMainName, LayoutType.MAIN, ctx).readText()
                } else {
                    LayoutUtils.getContentWithPlus(activeMainName, currentSubtype.locale, ctx)
                }
            }.getOrDefault("")
            VisualLayoutStudioDialog(
                initialLayoutName = activeMainName,
                startContent = activeMainContent,
                locale = currentSubtype.locale,
                subtype = currentSubtype,
                initialPage = StudioPage.MAIN,
                initialSelectBottomRow = false,
                isNameValid = { it !in customMainLayouts },
                onDismissRequest = { showMasterStudio = false },
                onOpenCodeEditor = { codeType, codeName, compiledJson, _ ->
                    showMasterStudio = false
                    masterCodeEditor = Triple(codeType, codeName, compiledJson)
                },
                onSavedLayouts = { savedByType ->
                    var updated = currentSubtype
                    savedByType.forEach { (savedType, savedName) ->
                        updated = updated.withLayout(savedType, savedName)
                    }
                    if (updated != currentSubtype) setCurrentSubtype(updated)
                },
            )
        }
        if (masterCodeEditor != null) {
            val (editType, editName, editStart) = masterCodeEditor!!
            val typeCustomLayouts = LayoutUtilsCustom.getLayoutFiles(
                editType,
                ctx,
                if (editType == LayoutType.MAIN) currentSubtype.locale else null,
            ).map { it.name }
            LayoutEditDialog(
                onDismissRequest = { masterCodeEditor = null },
                layoutType = editType,
                initialLayoutName = editName,
                startContent = editStart,
                locale = if (editType == LayoutType.MAIN) currentSubtype.locale else null,
                isNameValid = if (LayoutUtilsCustom.isCustomLayout(editName)) null else { { it !in typeCustomLayouts } },
                onEdited = { newName ->
                    setCurrentSubtype(currentSubtype.withLayout(editType, newName))
                },
            )
        }
        if (showSecondaryLocaleDialog)
            MultiListPickerDialog(
                onDismissRequest = { showSecondaryLocaleDialog = false },
                onConfirmed = { locales ->
                    val newValue = locales.joinToString(Separators.KV) { it.toLanguageTag() }
                    setCurrentSubtype(
                        if (newValue.isEmpty()) currentSubtype.without(ExtraValue.SECONDARY_LOCALES)
                        else currentSubtype.with(ExtraValue.SECONDARY_LOCALES, newValue)
                    )
                },
                title = { Text(stringResource(R.string.locales_with_dict)) },
                items = availableLocalesForScript,
                initialSelection = currentSubtype.getExtraValueOf(ExtraValue.SECONDARY_LOCALES)
                    ?.split(Separators.KV)?.map { it.constructLocale() }.orEmpty(),
                getItemName = { it.localizedDisplayName(ctx.resources) }
            )
        if (showKeyOrderDialog) {
            val setting = currentSubtype.getExtraValueOf(ExtraValue.POPUP_ORDER)
            PopupOrderDialog(
                onDismissRequest = { showKeyOrderDialog = false },
                initialValue = setting ?: prefs.getString(
                    Settings.PREF_POPUP_KEYS_ORDER,
                    Defaults.PREF_POPUP_KEYS_ORDER
                )!!,
                title = stringResource(R.string.popup_order),
                showDefault = setting != null,
                onConfirmed = {
                    setCurrentSubtype(
                        if (it == null) currentSubtype.without(ExtraValue.POPUP_ORDER)
                        else currentSubtype.with(ExtraValue.POPUP_ORDER, it)
                    )
                }
            )
        }
        if (showHintOrderDialog) {
            val setting = currentSubtype.getExtraValueOf(ExtraValue.HINT_ORDER)
            PopupOrderDialog(
                onDismissRequest = { showHintOrderDialog = false },
                initialValue = setting ?: prefs.getString(
                    Settings.PREF_POPUP_KEYS_HINT_ORDER,
                    Defaults.PREF_POPUP_KEYS_HINT_ORDER
                )!!,
                title = stringResource(R.string.hint_source),
                showDefault = setting != null,
                onConfirmed = {
                    setCurrentSubtype(
                        if (it == null) currentSubtype.without(ExtraValue.HINT_ORDER)
                        else currentSubtype.with(ExtraValue.HINT_ORDER, it)
                    )
                }
            )
        }
        if (showMorePopupsDialog) {
            val items = listOf(POPUP_KEYS_NORMAL, POPUP_KEYS_MAIN, POPUP_KEYS_MORE, POPUP_KEYS_ALL)
            val explicitValue = currentSubtype.getExtraValueOf(ExtraValue.MORE_POPUPS)
            val value = explicitValue ?: prefs.getString(Settings.PREF_MORE_POPUP_KEYS, Defaults.PREF_MORE_POPUP_KEYS)
            ListPickerDialog(
                onDismissRequest = { showMorePopupsDialog = false },
                items = items,
                getItemName = { stringResource(morePopupKeysResId(it)) },
                selectedItem = value,
                onItemSelected = { setCurrentSubtype(currentSubtype.with(ExtraValue.MORE_POPUPS, it)) }
            )
        }
    }
}


// from ReorderSwitchPreference
@Composable
private fun PopupOrderDialog(
    onDismissRequest: () -> Unit,
    initialValue: String,
    onConfirmed: (String?) -> Unit,
    title: String,
    showDefault: Boolean
) {
    class KeyAndState(var name: String, var state: Boolean)
    val items = initialValue.split(Separators.ENTRY).map {
        KeyAndState(it.substringBefore(Separators.KV), it.substringAfter(Separators.KV).toBoolean())
    }
    val ctx = LocalContext.current
    ReorderDialog(
        onConfirmed = { reorderedItems ->
            val value = reorderedItems.joinToString(Separators.ENTRY) { it.name + Separators.KV + it.state }
            onConfirmed(value)
        },
        onDismissRequest = onDismissRequest,
        onNeutral = { onDismissRequest(); onConfirmed(null) },
        neutralButtonText = if (showDefault) stringResource(R.string.button_default) else null,
        items = items,
        title = { Text(title) },
        displayItem = { item ->
            var checked by rememberSaveable { mutableStateOf(item.state) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyboardIconsSet.instance.GetIconOrEmpty(item.name)
                val text = item.name.lowercase().getStringResourceOrName("popup_keys_", ctx)
                Text(text, Modifier.weight(1f))
                SettingsSwitch(
                    checked = checked,
                    onCheckedChange = { item.state = it; checked = it }
                )
            }
        },
        getKey = { it.name }
    )
}

@Composable
private fun MainLayoutRow(
    currentSubtype: SettingsSubtype,
    customLayouts: List<String>,
    setCurrentSubtype: (SettingsSubtype) -> Unit,
) {
    val ctx = LocalContext.current
    WithSmallTitle(stringResource(R.string.keyboard_layout_set)) {
        val appLayouts = LayoutUtils.getAvailableLayouts(LayoutType.MAIN, ctx, currentSubtype.locale)
        var showAddLayoutDialog by remember { mutableStateOf(false) }
        var showLayoutEditDialog: Triple<LayoutType, String, String?>? by remember { mutableStateOf(null) }
        var pendingDeleteMainLayout by remember { mutableStateOf<String?>(null) }
        val layoutPicker = layoutFilePicker { content, name ->
            showLayoutEditDialog = Triple(LayoutType.MAIN, name ?: "new layout", content)
        }
        DropDownField(
            items = appLayouts + customLayouts,
            selectedItem = currentSubtype.mainLayoutName() ?: SubtypeLocaleUtils.QWERTY,
            onSelected = { layout ->
                // if the locale defaults to qwerty, use it as implicit default to avoid creating unnecessary additional subtypes
                if (layout == SubtypeLocaleUtils.QWERTY
                    && SubtypeSettings.getResourceSubtypesForLocale(currentSubtype.locale).any { it.mainLayoutName() == null })
                    setCurrentSubtype(currentSubtype.withoutLayout(LayoutType.MAIN))
                else setCurrentSubtype(currentSubtype.withMainLayoutAndLocaleDefaults(layout))
            },
            extraButton = {
                IconButton({ showAddLayoutDialog = true })
                { Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.button_title_add_custom_layout)) }
            },
            selectedItemContent = { selected ->
                Text(SubtypeLocaleUtils.getLayoutDisplayNameInSystemLocale(selected, currentSubtype.locale))
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.widthIn(min = 200.dp).fillMaxWidth()
            ) {
                Text(SubtypeLocaleUtils.getLayoutDisplayNameInSystemLocale(it, currentSubtype.locale))
                if (it in customLayouts) {
                    IconButton({ pendingDeleteMainLayout = it }) {
                        Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.delete))
                    }
                }
            }
        }
        if (pendingDeleteMainLayout != null) {
            val layoutToDelete = pendingDeleteMainLayout!!
            val others = SubtypeSettings.getAdditionalSubtypes().filter { st -> st.mainLayoutName() == layoutToDelete }
                .any { st -> st.toSettingsSubtype() != currentSubtype }
            ConfirmationDialog(
                onDismissRequest = { pendingDeleteMainLayout = null },
                confirmButtonText = stringResource(R.string.delete),
                title = { Text(stringResource(R.string.delete_layout, LayoutUtilsCustom.getDisplayName(layoutToDelete))) },
                content = { if (others) Text(stringResource(R.string.layout_in_use)) },
                onConfirmed = {
                    if (layoutToDelete == currentSubtype.mainLayoutName()) {
                        // similar to what is done in SubtypeSettings.onRenameLayout
                        val defaultLayout = SubtypeSettings.getResourceSubtypesForLocale(currentSubtype.locale).firstOrNull()?.mainLayoutName()
                        val newSubtype = if (defaultLayout == null) currentSubtype.withoutLayout(LayoutType.MAIN)
                            else currentSubtype.withLayout(LayoutType.MAIN, defaultLayout)
                        setCurrentSubtype(newSubtype)
                    }
                    LayoutUtilsCustom.deleteLayout(layoutToDelete, LayoutType.MAIN, ctx)
                    (ctx.getActivity() as? SettingsActivity)?.prefChanged()
                    KeyboardSwitcher.getInstance().setThemeNeedsReload()
                }
            )
        }
        if (showLayoutEditDialog != null) {
            val (editType, layoutName, explicitStart) = showLayoutEditDialog!!
            val startContent = explicitStart
                ?: if (editType == LayoutType.MAIN && layoutName in appLayouts) LayoutUtils.getContentWithPlus(layoutName, currentSubtype.locale, ctx)
                else null
            LayoutEditDialog(
                onDismissRequest = { showLayoutEditDialog = null },
                layoutType = editType,
                initialLayoutName = layoutName,
                startContent = startContent,
                locale = if (editType == LayoutType.MAIN) currentSubtype.locale else null,
                isNameValid = if (editType == LayoutType.MAIN) { { it !in customLayouts } } else null,
                onEdited = {
                    if (editType != LayoutType.MAIN
                        || layoutName !in customLayouts
                        || layoutName != it && layoutName == currentSubtype.mainLayoutName()
                    )
                        setCurrentSubtype(currentSubtype.withLayout(editType, it))
                }
            )
        }
        if (showAddLayoutDialog) {
            val wikiLink = stringResource(R.string.dictionary_link_text).withHtmlLink(Links.LAYOUT_WIKI_URL)
            val layoutText = stringResource(R.string.message_add_custom_layout, wikiLink).htmlToAnnotated()
            val discussionLink = stringResource(R.string.discussion_section_link).withHtmlLink(Links.CUSTOM_LAYOUTS)
            val discussionSectionText = stringResource(R.string.get_layouts_message, discussionLink).htmlToAnnotated()
            val annotated = layoutText + AnnotatedString("\n") + discussionSectionText

            ConfirmationDialog(
                onDismissRequest = { showAddLayoutDialog = false },
                title = { Text(stringResource(R.string.button_title_add_custom_layout)) },
                content = { Text(annotated) },
                onConfirmed = { showLayoutEditDialog = Triple(LayoutType.MAIN, "new layout", "") },
                neutralButtonText = stringResource(R.string.button_load_custom),
                onNeutral = {
                    showAddLayoutDialog = false
                    layoutPicker.launch(layoutIntent)
                }
            )
        }
    }
}

private fun getAvailableSecondaryLocales(context: Context, mainLocale: Locale): List<Locale> =
    getDictionaryLocales(context).filter { it != mainLocale && it.script() == mainLocale.script() }

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            SubtypeScreen(SettingsSubtype(Locale.ENGLISH, "")) { }
        }
    }
}
