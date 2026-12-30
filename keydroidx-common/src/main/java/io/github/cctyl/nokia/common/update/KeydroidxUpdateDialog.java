package io.github.cctyl.nokia.common.update;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.cctyl.nokia.common.log.KeydroidxLog;
import io.github.cctyl.nokia.common.ui.dialog.KeydroidxConfirmDialog;

/**
 * 检查更新的可选 UI 层（复古诺基亚风格弹窗）。
 *
 * <p>纯逻辑检查请直接用 {@link KeydroidxUpdateChecker#check}；宿主不想自建界面时，
 * 一行调用即可完成「检查 → 弹窗 → 跳转」全流程：</p>
 *
 * <pre>{@code
 * KeydroidxUpdateDialog.checkAndShow(this,
 *         new KeydroidxUpdateConfig(baseUrl, "myapp", tokenSecret));
 * }</pre>
 *
 * <p>弹窗行为：</p>
 * <ul>
 *   <li>发现新版本：展示当前/最新 Version Code 与更新说明，左软键「更新」用系统浏览器打开
 *       {@code update_url}（缺省回退备用网盘）；</li>
 *   <li>已是最新：简单提示；</li>
 *   <li>检查失败（网络异常/服务端未配置 Version Code）：提示用户，左软键「网盘下载」先弹出提取码提示，
 *       用户确认后再跳转 {@link KeydroidxUpdateConfig#getFallbackUrl()}
 *       （默认蓝奏云，提取码见 {@link KeydroidxUpdateConfig#getFallbackPassword()}）。</li>
 * </ul>
 *
 * <p>注意：context 必须是 Activity（弹窗需要窗口 token）。</p>
 */
public final class KeydroidxUpdateDialog {

    private static final String TAG = "KeydroidxUpdateDialog";
    /** 更新说明在弹窗里的最大展示长度（超出截断加省略号） */
    private static final int MAX_CHANGELOG = 160;

    private KeydroidxUpdateDialog() {
    }

    /**
     * 一站式入口：异步检查，结束后按结果弹对应弹窗。
     *
     * @param context Activity 上下文（弹窗需要）
     * @param config  检查配置
     */
    public static void checkAndShow(@NonNull final Context context,
                                    @NonNull final KeydroidxUpdateConfig config) {
        KeydroidxUpdateChecker.check(context, config, new KeydroidxUpdateChecker.Callback() {
            @Override
            public void onResult(KeydroidxUpdateResult result) {
                showResult(context, result, config);
            }
        });
    }

    /**
     * 按检查结果弹窗（宿主自检后也可直接调用）。
     *
     * @param context Activity 上下文
     * @param result  检查结果
     * @param config  检查配置（提供备用网盘地址与提取码）；传 null 用默认蓝奏云 + 默认提取码
     */
    public static void showResult(@NonNull Context context,
                                  @Nullable KeydroidxUpdateResult result,
                                  @Nullable KeydroidxUpdateConfig config) {
        if (result == null) {
            return;
        }
        String fallback = config != null
                ? config.getFallbackUrl() : KeydroidxUpdateConfig.DEFAULT_FALLBACK_URL;
        String password = config != null
                ? config.getFallbackPassword() : KeydroidxUpdateConfig.DEFAULT_FALLBACK_PASSWORD;
        showResult(context, result, fallback, password);
    }

    /**
     * 兼容旧签名：只能指定备用地址。地址为默认蓝奏云时自动补默认提取码，
     * 自定义地址视为无需密码（如需密码请改用带 {@link KeydroidxUpdateConfig} 的重载）。
     */
    public static void showResult(@NonNull Context context,
                                  @Nullable KeydroidxUpdateResult result,
                                  @Nullable String fallbackUrl) {
        if (result == null) {
            return;
        }
        String fallback = (fallbackUrl == null || fallbackUrl.trim().isEmpty())
                ? KeydroidxUpdateConfig.DEFAULT_FALLBACK_URL : fallbackUrl.trim();
        String password = KeydroidxUpdateConfig.DEFAULT_FALLBACK_URL.equals(fallback)
                ? KeydroidxUpdateConfig.DEFAULT_FALLBACK_PASSWORD : "";
        showResult(context, result, fallback, password);
    }

    private static void showResult(Context context, KeydroidxUpdateResult result,
                                   String fallbackUrl, String fallbackPassword) {
        switch (result.status) {
            case UPDATE_AVAILABLE:
                showUpdateAvailable(context, result, fallbackUrl);
                break;
            case UP_TO_DATE:
                showUpToDate(context, result);
                break;
            case FAILED:
            default:
                showFailed(context, fallbackUrl, fallbackPassword);
                break;
        }
    }

    private static void showUpdateAvailable(Context context, KeydroidxUpdateResult result,
                                            String fallbackUrl) {
        KeydroidxUpdateInfo info = result.info;
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本号：").append(result.currentVersionCode)
                .append("\n最新版本号：").append(info.versionCode);
        if (info.changelog != null) {
            msg.append("\n\n更新内容：\n").append(truncate(info.changelog, MAX_CHANGELOG));
        }
        final String downloadUrl = info.resolveDownloadUrl() != null
                ? info.resolveDownloadUrl() : fallbackUrl;

        // 紧凑版提醒弹窗（内容区可滚动），与自动检查的提醒保持一致的视觉与按键语义
        new KeydroidxUpdateReminderDialog(context, "发现新版本", msg.toString())
                .setPositiveButton("更新", () -> openUrl(context, downloadUrl))
                .setNegativeButton("取消", null)
                .show();
    }

    private static void showUpToDate(Context context, KeydroidxUpdateResult result) {
        new KeydroidxConfirmDialog(context, "已是最新版本",
                "当前已是最新版本（版本号 " + result.currentVersionCode + "）")
                .setPositiveButton("确认", null)
                .setNegativeButton("关闭", null)
                .show();
    }

    private static void showFailed(Context context, String fallbackUrl, String fallbackPassword) {
        final String password = fallbackPassword == null ? "" : fallbackPassword.trim();
        // 备用地址是默认蓝奏云时用「蓝奏云」称呼，自定义地址用泛称「网盘」
        String label = KeydroidxUpdateConfig.DEFAULT_FALLBACK_URL.equals(fallbackUrl)
                ? KeydroidxUpdateConfig.DEFAULT_FALLBACK_LABEL : "网盘";
        new KeydroidxConfirmDialog(context, "检查更新失败",
                "无法连接更新服务获取版本信息。\n可前往" + label + "手动下载最新版本。")
                .setPositiveButton("网盘下载", () -> openFallback(context, fallbackUrl, password))
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 打开备用网盘：有提取码时先弹提示，用户确认后才跳转浏览器；
     * 无提取码（自定义网盘）直接打开。
     */
    public static void openFallback(@NonNull Context context,
                                    @Nullable String url,
                                    @Nullable String password) {
        String pwd = password == null ? "" : password.trim();
        if (pwd.isEmpty()) {
            openUrl(context, url);
            return;
        }
        new KeydroidxConfirmDialog(context, "网盘提取码",
                "即将用浏览器打开网盘下载最新版本。\n\n提取码：" + pwd
                        + "\n\n请先记下提取码，再在网盘页面输入。")
                .setPositiveButton("去网盘", () -> openUrl(context, url))
                .setNegativeButton("取消", null)
                .show();
    }

    /** 用系统浏览器打开链接（带兜底日志，不抛异常） */
    private static void openUrl(Context context, String url) {
        if (url == null || url.trim().isEmpty()) {
            KeydroidxLog.w(TAG, "openUrl aborted: empty url");
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            KeydroidxLog.w(TAG, "no browser to open: " + url, e);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "openUrl failed: " + url, t);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max) + "…";
    }
}
