package io.github.cctyl.nokia.common.model;

import android.view.KeyEvent;

import androidx.annotation.NonNull;

/**
 * 标准按键解析器。
 */
public final class DefaultKeyResolver implements KeyResolver {

    public static final DefaultKeyResolver INSTANCE = new DefaultKeyResolver();

    private DefaultKeyResolver() {}

    @Override
    public int resolveAction(@NonNull KeyEvent event) {
        if (event == null) return KeydroidxKeyAction.UNKNOWN;
        int kc = event.getKeyCode();
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return KeydroidxKeyAction.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return KeydroidxKeyAction.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return KeydroidxKeyAction.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return KeydroidxKeyAction.RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return KeydroidxKeyAction.SELECT;
            case KeyEvent.KEYCODE_SOFT_LEFT:
            case KeyEvent.KEYCODE_MENU:
                return KeydroidxKeyAction.SOFT_LEFT;
            case KeyEvent.KEYCODE_SOFT_RIGHT:
            case KeyEvent.KEYCODE_BACK:
                return KeydroidxKeyAction.SOFT_RIGHT;
            case KeyEvent.KEYCODE_ENDCALL:
                return KeydroidxKeyAction.LOCK_SCREEN;
            case KeyEvent.KEYCODE_CALL:
                return KeydroidxKeyAction.CALL;
            default:
                return KeydroidxKeyAction.UNKNOWN;
        }
    }
}
