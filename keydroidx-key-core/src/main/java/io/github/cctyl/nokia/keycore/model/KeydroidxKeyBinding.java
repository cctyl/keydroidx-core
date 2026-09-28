package io.github.cctyl.nokia.keycore.model;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.SparseIntArray;
import android.view.KeyEvent;

import androidx.annotation.NonNull;

import io.github.cctyl.nokia.common.model.KeydroidxKeyAction;

/**
 * 诺基亚物理按键映射模型与持久化管理
 */
public class KeydroidxKeyBinding {

    private static final String PREF_NAME = "nokia_key_bindings";

    public static final int ACTION_COUNT = 9;

    public static final String[] ACTION_PROMPTS = {
            "上",
            "下",
            "左",
            "右",
            "确定",
            "左软键",
            "右软键",
            "锁屏",
            "拨号"
    };

    private final SparseIntArray actionToKeyCode = new SparseIntArray();
    private final SparseIntArray keyCodeToAction = new SparseIntArray();

    public KeydroidxKeyBinding() {
        initDefaults();
    }

    public KeydroidxKeyBinding(@NonNull Context context) {
        initDefaults();
        loadLocal(context);
    }

    public synchronized void clear() {
        actionToKeyCode.clear();
        keyCodeToAction.clear();
    }

    public void initDefaults() {
        actionToKeyCode.clear();
        keyCodeToAction.clear();
        bind(KeydroidxKeyAction.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP);
        bind(KeydroidxKeyAction.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN);
        bind(KeydroidxKeyAction.ACTION_LEFT, KeyEvent.KEYCODE_DPAD_LEFT);
        bind(KeydroidxKeyAction.ACTION_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
        bind(KeydroidxKeyAction.ACTION_SELECT, KeyEvent.KEYCODE_DPAD_CENTER);
        bind(KeydroidxKeyAction.ACTION_SOFT_LEFT, KeyEvent.KEYCODE_MENU);
        bind(KeydroidxKeyAction.ACTION_SOFT_RIGHT, KeyEvent.KEYCODE_BACK);
        bind(KeydroidxKeyAction.ACTION_LOCK_SCREEN, KeyEvent.KEYCODE_ENDCALL);
        bind(KeydroidxKeyAction.ACTION_CALL, KeyEvent.KEYCODE_CALL);
    }

    public synchronized void bind(int action, int keyCode) {
        if (keyCode <= 0) return;
        // 双向表必须同步清理，否则改绑后会残留陈旧映射：
        // ① 本 action 原先绑定的 keyCode 仍指向本 action（resolveAction 命中旧键）；
        // ② 本 keyCode 原先指向的 action 仍持有本 keyCode（getKeyCode 与 resolveAction 不一致，
        //    会被 save() 写回本地配置后放大为两条 action 同键）。
        int oldKeyCode = actionToKeyCode.get(action, -1);
        if (oldKeyCode > 0 && oldKeyCode != keyCode) {
            keyCodeToAction.delete(oldKeyCode);
        }
        int oldAction = keyCodeToAction.get(keyCode, -1);
        if (oldAction >= 0 && oldAction != action) {
            actionToKeyCode.delete(oldAction);
        }
        actionToKeyCode.put(action, keyCode);
        keyCodeToAction.put(keyCode, action);
    }

    public synchronized void setKeyCode(int action, int keyCode) {
        bind(action, keyCode);
    }

    public synchronized int getKeyCode(int action) {
        return actionToKeyCode.get(action, -1);
    }

    public synchronized int resolveAction(int keyCode) {
        int action = keyCodeToAction.get(keyCode, -1);
        if (action >= 0) return action;

        // 标准/常用实体按键别名兜底
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
            return KeydroidxKeyAction.ACTION_SELECT;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_F1 || keyCode == KeyEvent.KEYCODE_SOFT_LEFT) {
            return KeydroidxKeyAction.ACTION_SOFT_LEFT;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) {
            return KeydroidxKeyAction.ACTION_SOFT_RIGHT;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return KeydroidxKeyAction.ACTION_UP;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return KeydroidxKeyAction.ACTION_DOWN;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return KeydroidxKeyAction.ACTION_LEFT;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return KeydroidxKeyAction.ACTION_RIGHT;
        }
        if (keyCode == KeyEvent.KEYCODE_ENDCALL) {
            return KeydroidxKeyAction.ACTION_LOCK_SCREEN;
        }
        if (keyCode == KeyEvent.KEYCODE_CALL) {
            return KeydroidxKeyAction.ACTION_CALL;
        }
        return -1;
    }

    public synchronized int resolveAction(KeyEvent event) {
        if (event == null) return -1;
        return resolveAction(event.getKeyCode());
    }

    public static String getWizardPromptName(int step) {
        if (step >= 0 && step < ACTION_PROMPTS.length) {
            return ACTION_PROMPTS[step];
        }
        return "未知";
    }

    public static boolean hasConfiguredLocally(@NonNull Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.contains(KeydroidxKeyAction.ACTION_KEYS[0]);
    }

    public synchronized void save(@NonNull Context context) {
        SharedPreferences.Editor editor = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit();
        for (int i = 0; i < KeydroidxKeyAction.ACTION_KEYS.length; i++) {
            editor.putInt(KeydroidxKeyAction.ACTION_KEYS[i], getKeyCode(i));
        }
        editor.apply();
    }

    public synchronized void loadLocal(@NonNull Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        for (int i = 0; i < KeydroidxKeyAction.ACTION_KEYS.length; i++) {
            int kc = sp.getInt(KeydroidxKeyAction.ACTION_KEYS[i], -1);
            if (kc > 0) {
                bind(i, kc);
            }
        }
    }

    public synchronized boolean loadFromLocal(@NonNull Context context) {
        if (!hasConfiguredLocally(context)) {
            return false;
        }
        loadLocal(context);
        return true;
    }

    public synchronized KeydroidxKeyBinding clone() {
        KeydroidxKeyBinding copy = new KeydroidxKeyBinding();
        // 构造器已灌入默认绑定，必须先清空：否则源对象中被解绑（keyCode = -1）的动作
        // 会因 bind() 的 keyCode > 0 守卫而被跳过，副本里仍保留默认键，
        // 使 clone 变成"默认值 + 原值"的合并结果，而非忠实副本。
        copy.clear();
        for (int i = 0; i < KeydroidxKeyAction.ACTION_KEYS.length; i++) {
            int kc = this.getKeyCode(i);
            if (kc > 0) {
                copy.bind(i, kc);
            }
        }
        return copy;
    }
}
