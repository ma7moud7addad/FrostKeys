// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macboard.keyboard.keyboard.KeyboardTheme
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.ResourceUtils
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.SettingsActivity
import java.io.File
import java.util.Locale

/**
 * Snapshot of the user's real live MacBoard theme & appearance settings for rendering a
 * true 1:1 themed keyboard preview inside the Visual Layout Studio.
 */
data class StudioKeyboardTheme(
    val mainBackground: Color,
    val backgroundImage: ImageBitmap?,
    val keyboardCornerRadius: Dp,
    val hasKeyBorders: Boolean,
    val isRoundedStyle: Boolean,
    val keyBackground: Color,
    val keyText: Color,
    val keyHintText: Color,
    val keyIcon: Color,
    val functionalKeyBackground: Color,
    val functionalKeyText: Color,
    val spaceBarBackground: Color,
    val spaceBarText: Color,
    val actionKeyBackground: Color,
    val actionKeyIcon: Color,
    val spaceBarLabel: String,
    val keyGapHorizontal: Dp,
    val keyGapVertical: Dp,
    val sidePadding: Dp,
    val fontScale: Float,
    val rowHeight: Dp,
    val bottomRowHeight: Dp,
    val customFontFamily: FontFamily?,
) {
    companion object {
        fun resolve(
            context: Context,
            locale: Locale,
            fallbackSurface: Color,
            fallbackKeyBg: Color,
            fallbackFuncBg: Color,
            fallbackActionBg: Color,
            fallbackText: Color,
            fallbackHint: Color,
            fallbackActionIcon: Color,
        ): StudioKeyboardTheme {
            val prefs = context.prefs()
            val colors = runCatching { KeyboardTheme.getColorsForCurrentTheme(context) }.getOrNull()
            val hasBorders = colors?.hasKeyBorders
                ?: prefs.getBoolean(Settings.PREF_THEME_KEY_BORDERS, Defaults.PREF_THEME_KEY_BORDERS)
            val isRounded = (colors?.themeStyle ?: KeyboardTheme.STYLE_ROUNDED) == KeyboardTheme.STYLE_ROUNDED

            val isNight = SettingsActivity.forceNight ?: ResourceUtils.isNight(context.resources)
            val bgImage = runCatching {
                val file = Settings.getCustomBackgroundFile(context, isNight, false)
                if (file.exists() && file.length() > 0L) decodeSampledBitmap(file, 1080) else null
            }.getOrNull()

            val customFont = runCatching {
                val fontFile = Settings.getCustomFontFile(context)
                if (fontFile.exists() && fontFile.length() > 0L) {
                    FontFamily(Typeface.createFromFile(fontFile))
                } else null
            }.getOrNull()

            val cornerRadiusDp = runCatching {
                Settings.readKeyboardCornerRadius(prefs).coerceIn(0, 32).dp
            }.getOrDefault(0.dp)

            val keyGapScale = runCatching {
                Settings.readKeyGapScale(prefs, false, false).coerceIn(0.4f, 1.8f)
            }.getOrDefault(1.0f)

            val sidePaddingScale = runCatching {
                Settings.readSidePaddingScale(prefs, false, false, false).coerceIn(0f, 1.5f)
            }.getOrDefault(0f)

            val heightScale = runCatching {
                Settings.readHeightScale(prefs, false, false).coerceIn(0.8f, 1.35f)
            }.getOrDefault(1.0f)

            val fontScale = runCatching {
                prefs.getFloat(Settings.PREF_FONT_SCALE, Defaults.PREF_FONT_SCALE).coerceIn(0.75f, 1.4f)
            }.getOrDefault(1.0f)

            val spaceLabel = resolveSpaceBarLabel(prefs, locale)

            val mainBg = colors?.let { Color(it.get(ColorType.MAIN_BACKGROUND)) } ?: fallbackSurface
            val keyBg = colors?.let { Color(it.get(ColorType.KEY_BACKGROUND)) } ?: fallbackKeyBg
            val keyTxt = colors?.let { Color(it.get(ColorType.KEY_TEXT)) } ?: fallbackText
            val keyHint = colors?.let { Color(it.get(ColorType.KEY_HINT_TEXT)) } ?: fallbackHint
            val keyIco = colors?.let { Color(it.get(ColorType.KEY_ICON)) } ?: keyTxt
            val funcBg = colors?.let { Color(it.get(ColorType.FUNCTIONAL_KEY_BACKGROUND)) } ?: fallbackFuncBg
            val funcTxt = colors?.let { Color(it.get(ColorType.FUNCTIONAL_KEY_TEXT)) } ?: keyTxt
            val spaceBg = colors?.let { Color(it.get(ColorType.SPACE_BAR_BACKGROUND)) } ?: keyBg
            val spaceTxt = colors?.let { Color(it.get(ColorType.SPACE_BAR_TEXT)) } ?: keyHint
            val actionBg = colors?.let {
                val enter = it.get(ColorType.ENTER_KEY_BACKGROUND)
                val action = it.get(ColorType.ACTION_KEY_BACKGROUND)
                Color(if (enter != 0) enter else action)
            } ?: fallbackActionBg
            val actionIco = colors?.let { Color(it.get(ColorType.ACTION_KEY_ICON)) } ?: fallbackActionIcon

            return StudioKeyboardTheme(
                mainBackground = mainBg,
                backgroundImage = bgImage,
                keyboardCornerRadius = cornerRadiusDp,
                hasKeyBorders = hasBorders,
                isRoundedStyle = isRounded,
                keyBackground = if (hasBorders) keyBg else Color.Transparent,
                keyText = keyTxt,
                keyHintText = keyHint,
                keyIcon = keyIco,
                functionalKeyBackground = if (hasBorders) funcBg else Color.Transparent,
                functionalKeyText = funcTxt,
                spaceBarBackground = spaceBg,
                spaceBarText = spaceTxt,
                actionKeyBackground = actionBg,
                actionKeyIcon = actionIco,
                spaceBarLabel = spaceLabel,
                keyGapHorizontal = (if (hasBorders) 3.5f * keyGapScale else 1.5f).dp,
                keyGapVertical = (if (hasBorders) 6.5f * keyGapScale else 4.0f).dp,
                sidePadding = (4f + sidePaddingScale * 24f).dp,
                fontScale = fontScale,
                rowHeight = (58f * heightScale).coerceIn(48f, 76f).dp,
                bottomRowHeight = (52f * heightScale).coerceIn(44f, 68f).dp,
                customFontFamily = customFont,
            )
        }

        private fun resolveSpaceBarLabel(prefs: android.content.SharedPreferences, locale: Locale): String {
            val legacy = if (prefs.contains(Settings.PREF_SPACE_BAR_TEXT)) {
                prefs.getString(Settings.PREF_SPACE_BAR_TEXT, Defaults.PREF_SPACE_BAR_TEXT)
            } else null
            val fallback = legacy ?: Defaults.PREF_SPACE_BAR_TEXT
            val lang = locale.language.lowercase(Locale.US)
            return when (lang) {
                "ar" -> prefs.getString(Settings.PREF_SPACE_BAR_TEXT_ARABIC, fallback) ?: fallback
                "en" -> prefs.getString(Settings.PREF_SPACE_BAR_TEXT_ENGLISH, fallback) ?: fallback
                else -> fallback
            }
        }

        private fun decodeSampledBitmap(file: File, maxDim: Int): ImageBitmap? {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
        }
    }
}
