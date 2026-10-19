package io.github.cctyl.nokia.common.ui.focus;

import android.app.Activity;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Activity 级焦点锚定工具：保证窗口内永远有 View 持有焦点。
 * <p>
 * 若不持焦（{@code findFocus() == null}），Android 在 Touch Mode 下会把首个方向键 / 确认键
 * 用于「退出触摸模式 + 寻找焦点目标」而直接消耗，表现为「第一次按键没反应，第二次才生效」。
 * 规范见 keydroidx-core/docs/NOKIA_DEVELOPMENT_RULES「进入界面后首个方向键被吞规范」。
 * <p>
 * Dialog 版见 {@link KeydroidxDialogFocus#forceNonTouchMode(android.app.Dialog)}。
 */
public final class KeydroidxWindowFocus {

    private KeydroidxWindowFocus() {
    }

    /**
     * 在窗口焦点就绪时调用，确保窗口内有 View 持焦。
     *
     * @param activity 目标 Activity
     * @param fallback 当前无焦点时的兜底锚点（通常是内容容器，如 midPanel）；
     *                 传 null 时退回 DecorView
     */
    public static void ensureActiveFocus(@NonNull Activity activity, @Nullable View fallback) {
        View target = activity.getCurrentFocus();
        if (target == null) {
            target = fallback;
        }
        if (target == null) {
            if (activity.getWindow() == null) {
                return;
            }
            target = activity.getWindow().getDecorView();
        }
        target.setFocusable(true);
        target.setFocusableInTouchMode(true);
        target.requestFocus();
        final View focusTarget = target;
        // post 兜底：首次 requestFocus 可能发生在窗口尚未建立焦点之前
        target.post(() -> {
            if (activity.getCurrentFocus() == null) {
                focusTarget.setFocusable(true);
                focusTarget.setFocusableInTouchMode(true);
                focusTarget.requestFocus();
            }
        });
    }
}
