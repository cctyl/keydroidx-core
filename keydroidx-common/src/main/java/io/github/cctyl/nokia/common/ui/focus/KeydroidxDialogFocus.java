package io.github.cctyl.nokia.common.ui.focus;

import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 弹窗焦点与窗口规范管理工具。
 */
public class KeydroidxDialogFocus {

    public interface DialogWindowAdjuster {
        void adjustDialogWindow(@NonNull Dialog dialog);
    }

    private static DialogWindowAdjuster sWindowAdjuster = null;

    public static void setDialogWindowAdjuster(@Nullable DialogWindowAdjuster adjuster) {
        sWindowAdjuster = adjuster;
    }

    protected KeydroidxDialogFocus() {}

    /**
     * 在弹窗显示后强制其窗口退出"会吞第一个导航键"的状态，并应用全局窗口适配。
     */
    public static void forceNonTouchMode(@Nullable Dialog dialog) {
        if (dialog == null) return;
        if (sWindowAdjuster != null) {
            sWindowAdjuster.adjustDialogWindow(dialog);
        }
        Window window = dialog.getWindow();
        if (window == null) return;
        View decor = window.getDecorView();
        if (decor == null) return;
        decor.setFocusable(true);
        decor.setFocusableInTouchMode(true);
        if (decor instanceof ViewGroup) {
            ((ViewGroup) decor).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        decor.post(decor::requestFocus);
    }

    public static void forceNonTouchMode(@Nullable Dialog dialog, @Nullable View targetView) {
        if (targetView == null) {
            forceNonTouchMode(dialog);
            return;
        }
        if (dialog == null) return;
        if (sWindowAdjuster != null) {
            sWindowAdjuster.adjustDialogWindow(dialog);
        }
        Window window = dialog.getWindow();
        if (window == null) return;
        View decor = window.getDecorView();
        if (decor == null) return;
        decor.post(() -> {
            targetView.setFocusable(true);
            targetView.setFocusableInTouchMode(true);
            targetView.requestFocus();
        });
    }
}
