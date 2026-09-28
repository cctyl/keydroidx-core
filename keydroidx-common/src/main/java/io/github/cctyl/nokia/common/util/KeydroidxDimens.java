package io.github.cctyl.nokia.common.util;

import android.content.res.Resources;

/**
 * 诺基亚复古像素尺寸与单位换算工具。
 */
public final class KeydroidxDimens {

    /**
     * 全局用户字体缩放倍率。
     * @deprecated 请使用 {@link io.github.cctyl.nokia.common.ui.KeydroidxFontManager#getFontScale()} 与
     * {@link io.github.cctyl.nokia.common.ui.KeydroidxFontManager#setFontScale(float)}。
     * 生态文字缩放统一由 KeydroidxFontManager 单一源管理。
     */
    @Deprecated
    public static volatile float sUserFontScale = 1.0f;

    private KeydroidxDimens() {
        // utility class
    }

    /**
     * 将 dp 值转换为像素整数值（截断），保持像素网格对齐。
     */
    public static int dp(Resources res, int dpValue) {
        if (res == null) return dpValue;
        return (int) (dpValue * res.getDisplayMetrics().density);
    }

    /**
     * 将 float dp 值转换为像素整数值（截断）。
     */
    public static int dp(Resources res, float dpValue) {
        if (res == null) return (int) dpValue;
        return (int) (dpValue * res.getDisplayMetrics().density);
    }

    /**
     * 将 dp 值转换为像素浮点值。
     */
    public static float dpF(Resources res, float dpValue) {
        if (res == null) return dpValue;
        return dpValue * res.getDisplayMetrics().density;
    }

}
