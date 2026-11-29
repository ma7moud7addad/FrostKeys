/*
 * Copyright (C) 2014 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.macboard.keyboard.keyboard.internal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import com.macboard.keyboard.keyboard.Key;
import com.macboard.keyboard.keyboard.KeyboardTheme;
import com.macboard.keyboard.keyboard.KeyboardTypeface;
import com.macboard.keyboard.latin.R;
import com.macboard.keyboard.latin.common.StringUtilsKt;
import com.macboard.keyboard.latin.settings.Settings;

import java.util.HashSet;

/** The pop up key preview view. */
// Android Studio complains about TextView, but we're not using tint or auto-size that should be the relevant differences
public class KeyPreviewView extends TextView {
    public static final int POSITION_MIDDLE = 0;
    public static final int POSITION_LEFT = 1;
    public static final int POSITION_RIGHT = 2;
    private static final float CIRCULAR_PREVIEW_ELEVATION_DP = 3.0f;
    private static final float CIRCULAR_PREVIEW_TRANSLATION_Z_DP = 0.0f;
    private static final int CIRCULAR_PREVIEW_AMBIENT_SHADOW_COLOR = 0x14000000;
    private static final int CIRCULAR_PREVIEW_SPOT_SHADOW_COLOR = 0x1F000000;
    private static final int CIRCULAR_PREVIEW_DARK_TEXT_COLOR = 0xFF000000;
    private static final int CIRCULAR_PREVIEW_LIGHT_TEXT_COLOR = 0xFFFFFFFF;
    private static final android.view.ViewOutlineProvider CIRCULAR_OUTLINE_PROVIDER =
            new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(final android.view.View view,
                        final android.graphics.Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            };

    private final Rect mBackgroundPadding = new Rect();
    private final RectF mCircularShadowRect = new RectF();
    private final Paint mCircularShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final HashSet<String> sNoScaleXTextSet = new HashSet<>();
    private int mBackgroundResourceId;
    private boolean mNeedsCircularTextCentering;
    private boolean mDrawCircularShadow;
    private int mCircularPreviewDiameter = -1;
    private int mCircularPreviewTextColor = Color.BLACK;
    private boolean mHasCustomPreviewBackground;

    public KeyPreviewView(final Context context, final AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public KeyPreviewView(final Context context, final AttributeSet attrs, final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setGravity(Gravity.CENTER);
    }

    public void setPreviewVisual(final Key key, final KeyboardIconsSet iconsSet, final KeyDrawParams drawParams) {
        // What we show as preview should match what we show on a key top in onDraw().
        if (key.getIconName() != null) {
            mNeedsCircularTextCentering = false;
            setIncludeFontPadding(true);
            updateCircularPreviewPadding();
            setCompoundDrawables(key.getPreviewIcon(iconsSet), null, null, null);
            setText(null);
            return;
        }

        final String previewLabel = key.getPreviewLabel();
        mNeedsCircularTextCentering = isCircularPreviewStyle() && !StringUtilsKt.isEmoji(previewLabel);
        setIncludeFontPadding(!mNeedsCircularTextCentering);
        updateCircularPreviewPadding();
        setCompoundDrawables(null, null, null, null);
        setTextColor(drawParams.mPreviewTextColor);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, key.selectPreviewTextSize(drawParams)
                * Settings.getValues().mFontSizeMultiplier);
        KeyboardTypeface.applyToTextView(this, previewLabel, key.selectPreviewTypeface(drawParams));
        // TODO Should take care of temporaryShiftLabel here.
        setTextAndScaleX(previewLabel);
    }

    public void setPreviewBackgroundResource(final int backgroundResourceId) {
        final boolean hadCustomPreviewBackground = mHasCustomPreviewBackground;
        mHasCustomPreviewBackground = false;
        final android.graphics.Bitmap customBackground = BitmapFactory.decodeFile(
                Settings.getCustomKeyBackgroundFile(getContext(), "_popup_preview")
                        .getAbsolutePath());
        if (customBackground != null) {
            setBackground(new BitmapDrawable(getResources(), customBackground));
            mHasCustomPreviewBackground = true;
        } else if (hadCustomPreviewBackground || mBackgroundResourceId != backgroundResourceId) {
            setBackgroundResource(backgroundResourceId);
        }
        mBackgroundResourceId = backgroundResourceId;
    }

    public boolean hasCustomPreviewBackground() {
        return mHasCustomPreviewBackground;
    }

    public void setCircularPreviewDiameter(final int diameter) {
        mCircularPreviewDiameter = diameter;
    }

    private void setTextAndScaleX(final String text) {
        setTextScaleX(1.0f);
        setText(text);
        if (sNoScaleXTextSet.contains(text)) {
            return;
        }
        if (StringUtilsKt.isEmoji(text)) {
            sNoScaleXTextSet.add(text);
            return;
        }
        // TODO: Override {@link #setBackground(Drawable)} that is supported from API 16 and
        // calculate maximum text width.
        final Drawable background = getBackground();
        if (background == null) {
            return;
        }
        background.getPadding(mBackgroundPadding);
        final int maxWidth = background.getIntrinsicWidth() - mBackgroundPadding.left
                - mBackgroundPadding.right;
        final float width = getTextWidth(text, getPaint());
        if (width <= maxWidth) {
            sNoScaleXTextSet.add(text);
            return;
        }
        setTextScaleX(maxWidth / width);
    }

    public static void clearTextCache() {
        sNoScaleXTextSet.clear();
    }

    private static float getTextWidth(final String text, final TextPaint paint) {
        if (TextUtils.isEmpty(text)) {
            return 0.0f;
        }
        final int len = text.length();
        final float[] widths = new float[len];
        final int count = paint.getTextWidths(text, 0, len, widths);
        float width = 0;
        for (int i = 0; i < count; i++) {
            width += widths[i];
        }
        return width;
    }

    // Background state set
    private static final int[][][] KEY_PREVIEW_BACKGROUND_STATE_TABLE = {
        { // POSITION_MIDDLE
            {},
            { R.attr.state_has_popup_keys}
        },
        { // POSITION_LEFT
            { R.attr.state_left_edge },
            { R.attr.state_left_edge, R.attr.state_has_popup_keys}
        },
        { // POSITION_RIGHT
            { R.attr.state_right_edge },
            { R.attr.state_right_edge, R.attr.state_has_popup_keys}
        }
    };
    private static final int STATE_NORMAL = 0;
    private static final int STATE_HAS_POPUPKEYS = 1;

    public void setPreviewBackground(final boolean hasPopupKeys, final int position) {
        final Drawable background = getBackground();
        if (background == null) {
            return;
        }
        final int hasPopupKeysState = hasPopupKeys ? STATE_HAS_POPUPKEYS : STATE_NORMAL;
        background.setState(KEY_PREVIEW_BACKGROUND_STATE_TABLE[position][hasPopupKeysState]);

        if (isCircularPreviewStyle()) {
            updateCircularPreviewPadding();
        }
    }

    public void setCircularPreviewBackgroundColor(final int backgroundColor,
            final int previewTextColor, final boolean adjustTextColor) {
        final Drawable background = getBackground();
        if (background != null) {
            background.setColorFilter(new PorterDuffColorFilter(backgroundColor, PorterDuff.Mode.SRC_IN));
        }
        if (adjustTextColor) {
            mCircularPreviewTextColor = isLightColor(backgroundColor)
                    ? CIRCULAR_PREVIEW_DARK_TEXT_COLOR
                    : CIRCULAR_PREVIEW_LIGHT_TEXT_COLOR;
        } else {
            mCircularPreviewTextColor = previewTextColor;
        }
        setTextColor(mCircularPreviewTextColor);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (isCircularPreviewStyle()) {
            final int width = getMeasuredWidth();
            final int height = getMeasuredHeight();
            final int minDiameter = (int) (56 * getResources().getDisplayMetrics().density);
            int diameter = mCircularPreviewDiameter > 0
                    ? mCircularPreviewDiameter
                    : Math.max(Math.max(width, height), minDiameter);
            setMeasuredDimension(diameter, diameter);

            setOutlineProvider(CIRCULAR_OUTLINE_PROVIDER);
            setClipToOutline(false);
            updateCircularPreviewShadow(true);
        } else {
            setOutlineProvider(null);
            setClipToOutline(false);
            updateCircularPreviewShadow(false);
        }
    }

    @Override
    public void draw(final Canvas canvas) {
        if (mDrawCircularShadow) {
            drawCircularPreviewShadow(canvas);
        }
        super.draw(canvas);
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        final CharSequence previewText = getText();
        final Drawable[] compoundDrawables = getCompoundDrawables();
        if (isCircularPreviewStyle() && TextUtils.isEmpty(previewText)) {
            for (final Drawable drawable : compoundDrawables) {
                if (drawable == null) {
                    continue;
                }
                final int drawableWidth = drawable.getIntrinsicWidth() > 0
                        ? drawable.getIntrinsicWidth() : drawable.getBounds().width();
                final int drawableHeight = drawable.getIntrinsicHeight() > 0
                        ? drawable.getIntrinsicHeight() : drawable.getBounds().height();
                final int left = (getWidth() - drawableWidth) / 2;
                final int top = (getHeight() - drawableHeight) / 2;
                drawable.setBounds(left, top, left + drawableWidth, top + drawableHeight);
                drawable.draw(canvas);
                return;
            }
        }
        if (isCircularPreviewStyle() && !TextUtils.isEmpty(previewText)
                && compoundDrawables[0] == null && compoundDrawables[1] == null
                && compoundDrawables[2] == null && compoundDrawables[3] == null) {
            // TextView centers the font's line box. Arabic glyphs have different
            // ink bounds, so center the actual painted bounds of this character.
            final String text = previewText.toString();
            final Paint paint = getPaint();
            final Paint.Align oldAlign = paint.getTextAlign();
            final Rect glyphBounds = new Rect();
            paint.getTextBounds(text, 0, text.length(), glyphBounds);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(mCircularPreviewTextColor);
            final float baseline = getHeight() * 0.5f
                    - (glyphBounds.top + glyphBounds.bottom) * 0.5f;
            canvas.drawText(text, getWidth() * 0.5f, baseline, paint);
            paint.setTextAlign(oldAlign);
            return;
        }
        super.onDraw(canvas);
    }

    private void drawCircularPreviewShadow(final Canvas canvas) {
        final float density = getResources().getDisplayMetrics().density;
        drawCircularPreviewShadowLayer(canvas, -4.0f * density, -2.0f * density,
                4.0f * density, 5.0f * density, 0x07000000);
        drawCircularPreviewShadowLayer(canvas, -2.5f * density, 1.0f * density,
                2.5f * density, 6.0f * density, 0x0D000000);
        drawCircularPreviewShadowLayer(canvas, -1.0f * density, 2.0f * density,
                1.0f * density, 4.0f * density, 0x12000000);
    }

    private void drawCircularPreviewShadowLayer(final Canvas canvas, final float leftOutset,
            final float topOutset, final float rightOutset, final float bottomOutset,
            final int color) {
        mCircularShadowRect.set(leftOutset, topOutset, getWidth() + rightOutset,
                getHeight() + bottomOutset);
        mCircularShadowPaint.setColor(color);
        canvas.drawOval(mCircularShadowRect, mCircularShadowPaint);
    }

    private void updateCircularPreviewShadow(final boolean enabled) {
        mDrawCircularShadow = enabled;
        if (!enabled) {
            setElevation(0.0f);
            setTranslationZ(0.0f);
            return;
        }
        final float density = getResources().getDisplayMetrics().density;
        setElevation(CIRCULAR_PREVIEW_ELEVATION_DP * density);
        setTranslationZ(CIRCULAR_PREVIEW_TRANSLATION_Z_DP * density);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setOutlineAmbientShadowColor(CIRCULAR_PREVIEW_AMBIENT_SHADOW_COLOR);
            setOutlineSpotShadowColor(CIRCULAR_PREVIEW_SPOT_SHADOW_COLOR);
        }
    }

    private boolean isCircularPreviewStyle() {
        // FrostKeys has one keyboard appearance: Heliboard's Round design.
        // Older installs may still contain a legacy style value, so never fall
        // back to the old rectangular character-preview drawable.
        return !mHasCustomPreviewBackground;
    }

    private static boolean isLightColor(final int color) {
        final int red = android.graphics.Color.red(color);
        final int green = android.graphics.Color.green(color);
        final int blue = android.graphics.Color.blue(color);
        final double brightness = red * red * 0.241 + green * green * 0.691 + blue * blue * 0.068;
        return brightness >= 180.0 * 180.0;
    }

    private void updateCircularPreviewPadding() {
        if (!isCircularPreviewStyle()) {
            return;
        }
        // The circular background already fills the complete preview view.
        // Keeping view padding here would be subtracted from the geometry
        // inherited by a single-key popup, making that popup tiny.
        setPadding(0, 0, 0, 0);
    }
}
