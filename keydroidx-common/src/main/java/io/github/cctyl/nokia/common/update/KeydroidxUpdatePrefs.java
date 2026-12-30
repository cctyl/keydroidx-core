package io.github.cctyl.nokia.common.update;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 自动检查更新的持久化配置（SharedPreferences 封装，风格对齐 core 其它 {@code nokia_*} prefs）。
 *
 * <p>存储项：</p>
 * <ul>
 *   <li>{@code auto_check_enabled}：自动检查开关，默认开启；</li>
 *   <li>{@code ignored_version_code}：用户选择忽略的 Version Code，此后只有更大的 Version Code 才会再提醒；</li>
 *   <li>{@code last_check_time}：上次检查时间（毫秒时间戳），实现「5 天最多检查一次」；</li>
 *   <li>{@code pending_update}：检查发现、等待进入应用后弹窗提醒的新版本信息（JSON）。</li>
 * </ul>
 */
public final class KeydroidxUpdatePrefs {

    private static final String PREFS_NAME = "nokia_update_prefs";
    private static final String KEY_AUTO_CHECK_ENABLED = "auto_check_enabled";
    private static final String KEY_IGNORED_VERSION_CODE = "ignored_version_code";
    private static final String KEY_LAST_CHECK_TIME = "last_check_time";
    private static final String KEY_LAST_REMIND_DAY = "last_remind_day";
    private static final String KEY_PENDING_UPDATE = "pending_update";

    /** 自动检查更新的最小间隔：5 天。 */
    static final long CHECK_INTERVAL_MS = 5L * 24L * 60L * 60L * 1000L;

    /** 更新说明落盘前的最大长度（弹窗展示时会再截断，这里防止 SP 无限膨胀） */
    private static final int MAX_STORED_CHANGELOG = 400;

    private static final SimpleDateFormat DAY_FORMAT =
            new SimpleDateFormat("yyyyMMdd", Locale.US);

    private KeydroidxUpdatePrefs() {
    }

    static SharedPreferences prefs(Context context) {
        // attachBaseContext 阶段 Application.getApplicationContext() 会返回 null，
        // 此时直接用传入 context（其 mBase 已就绪）；其余阶段照常用 applicationContext
        Context c = context.getApplicationContext();
        if (c == null) {
            c = context;
        }
        return c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // ───────────────────────── 自动检查开关 ─────────────────────────

    /** 自动检查更新是否开启（默认 true：未设置过时视为开启）。 */
    public static boolean isAutoCheckEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_CHECK_ENABLED, true);
    }

    public static void setAutoCheckEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AUTO_CHECK_ENABLED, enabled).apply();
    }

    // ───────────────────────── 忽略本版本 ─────────────────────────

    /** 用户忽略的 Version Code；从未忽略返回 0。 */
    public static long getIgnoredVersionCode(Context context) {
        return prefs(context).getLong(KEY_IGNORED_VERSION_CODE, 0L);
    }

    /**
     * 忽略指定 Version Code：直到远端出现更大的 Version Code，才恢复更新通知。
     */
    public static void setIgnoredVersionCode(Context context, long versionCode) {
        prefs(context).edit().putLong(KEY_IGNORED_VERSION_CODE, versionCode).apply();
    }

    public static void clearIgnoredVersionCode(Context context) {
        prefs(context).edit().remove(KEY_IGNORED_VERSION_CODE).apply();
    }

    // ───────────────────────── 5 天节流 ─────────────────────────

    /** 距上次检查已满 5 天（或从未检查过）时返回 true。 */
    public static boolean isCheckDue(Context context) {
        long last = prefs(context).getLong(KEY_LAST_CHECK_TIME, 0L);
        return isCheckDue(last, System.currentTimeMillis());
    }

    static boolean isCheckDue(long lastCheckMs, long nowMs) {
        if (lastCheckMs <= 0L) {
            return true;
        }
        if (nowMs < lastCheckMs) {
            return true;
        }
        return nowMs - lastCheckMs >= CHECK_INTERVAL_MS;
    }

    /** 记录本次检查时间，5 天内不再自动发起检查。 */
    public static void markChecked(Context context) {
        prefs(context).edit()
                .putLong(KEY_LAST_CHECK_TIME, System.currentTimeMillis())
                .apply();
    }

    /** @deprecated 已改为 5 天节流，请使用 {@link #isCheckDue(Context)}。 */
    @Deprecated
    public static boolean isCheckedToday(Context context) {
        return !isCheckDue(context);
    }

    /** @deprecated 已改为 5 天节流，请使用 {@link #markChecked(Context)}。 */
    @Deprecated
    public static void markCheckedToday(Context context) {
        markChecked(context);
    }

    // ───────────────────────── 弹窗按天提醒 ─────────────────────────

    /** 今天是否已经弹过更新提醒（无论用户当时选了更新/忽略还是直接关闭）。 */
    public static boolean wasRemindedToday(Context context) {
        String today = DAY_FORMAT.format(new Date());
        return today.equals(prefs(context).getString(KEY_LAST_REMIND_DAY, ""));
    }

    /** 记录「今天已弹过提醒」，次日自动失效。 */
    public static void markRemindedToday(Context context) {
        prefs(context).edit()
                .putString(KEY_LAST_REMIND_DAY, DAY_FORMAT.format(new Date()))
                .apply();
    }

    // ───────────────────────── 待提醒的新版本（弹窗用） ─────────────────────────

    /** 读取待提醒的新版本信息；无记录或解析失败返回 null。 */
    public static KeydroidxUpdateInfo getPendingUpdate(Context context) {
        String json = prefs(context).getString(KEY_PENDING_UPDATE, null);
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(json);
            long versionCode = o.optLong("version_code", 0L);
            if (versionCode <= 0) {
                return null;
            }
            return new KeydroidxUpdateInfo(
                    versionCode,
                    o.isNull("download_url") ? null : o.optString("download_url", null),
                    o.isNull("html_url") ? null : o.optString("html_url", null),
                    o.isNull("changelog") ? null : o.optString("changelog", null));
        } catch (Throwable t) {
            return null;
        }
    }

    /** 记录待提醒的新版本（弹窗展示用；更新说明截断到 400 字符）。 */
    public static void setPendingUpdate(Context context, KeydroidxUpdateInfo info) {
        if (info == null || info.versionCode <= 0) {
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("version_code", info.versionCode);
            if (info.htmlUrl != null) {
                o.put("html_url", info.htmlUrl);
            }
            if (info.downloadUrl != null) {
                o.put("download_url", info.downloadUrl);
            }
            if (info.changelog != null) {
                String cl = info.changelog.length() > MAX_STORED_CHANGELOG
                        ? info.changelog.substring(0, MAX_STORED_CHANGELOG) : info.changelog;
                o.put("changelog", cl);
            }
            prefs(context).edit().putString(KEY_PENDING_UPDATE, o.toString()).apply();
        } catch (Throwable ignored) {
            // JSON 组装失败时放弃缓存，下次周期检查会重新写入
        }
    }

    public static void clearPendingUpdate(Context context) {
        prefs(context).edit().remove(KEY_PENDING_UPDATE).apply();
    }
}
