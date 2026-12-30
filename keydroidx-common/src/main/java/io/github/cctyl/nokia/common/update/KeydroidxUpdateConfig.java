package io.github.cctyl.nokia.common.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import io.github.cctyl.nokia.common.log.KeydroidxLog;

/**
 * 检查更新的配置对象（平台版本下发，链式装配）。
 *
 * <p>版本码与变量由自建服务端 {@code GET <baseUrl>/config?app=<appName>} 下发：
 * 以整数 Version Code（{@code version_code}）判断是否需要更新，不再解析版本名字符串。
 * 与反馈/安装统计共用同一份服务根地址与网关动态 Token 密钥。</p>
 *
 * <p>可选变量约定：{@code update_url} 作为更新链接（网盘链接或文件下载直链均可），
 * {@code changelog} / {@code release_notes} / {@code update_log} 作为更新说明。</p>
 */
public final class KeydroidxUpdateConfig {

    private static final String TAG = "KeydroidxUpdateConfig";

    /**
     * 默认备用下载地址（蓝奏云）。平台检查失败时引导用户前往。
     */
    public static final String DEFAULT_FALLBACK_URL =
            "https://wwbbn.lanzouw.com/b01d7bpefi";

    /**
     * 默认备用下载地址的网盘名称（弹窗文案用）。
     */
    public static final String DEFAULT_FALLBACK_LABEL = "蓝奏云";

    /**
     * 默认备用下载地址的提取码；为空表示该网盘无需密码。
     * 蓝奏云分享链接带密码，跳转浏览器前必须先提示用户。
     */
    public static final String DEFAULT_FALLBACK_PASSWORD = "6666";

    /** 服务根地址（可带网关前缀，不含 /config） */
    private final String baseUrl;
    /** 应用标识（与反馈/安装统计一致） */
    private final String appName;
    /** 网关动态 Token 密钥 */
    private final String tokenSecret;
    /** 检查失败时的备用下载地址（默认 {@link #DEFAULT_FALLBACK_URL}） */
    private String fallbackUrl = DEFAULT_FALLBACK_URL;
    /** 备用下载地址的提取码（默认 {@link #DEFAULT_FALLBACK_PASSWORD}，空串表示无需密码） */
    private String fallbackPassword = DEFAULT_FALLBACK_PASSWORD;
    /** 显式指定的当前 Version Code；为 null 时自动从宿主 PackageInfo 读取 */
    private Long currentVersionCode;
    /** 连接/读取超时毫秒数 */
    private int timeoutMs = 10_000;

    /**
     * @param baseUrl     服务根地址（可带网关前缀，不含 /config）
     * @param appName     应用标识（与反馈/安装统计一致）
     * @param tokenSecret 网关动态 Token 密钥
     */
    public KeydroidxUpdateConfig(String baseUrl, String appName, String tokenSecret) {
        this.baseUrl = baseUrl;
        this.appName = appName;
        this.tokenSecret = tokenSecret;
    }

    /** 配置是否可执行检查（服务地址、应用标识、网关密钥三项均非空） */
    public boolean isValid() {
        return isNotBlank(baseUrl) && isNotBlank(appName) && isNotBlank(tokenSecret);
    }

    private static boolean isNotBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getAppName() {
        return appName;
    }

    public String getTokenSecret() {
        return tokenSecret;
    }

    /**
     * 解析实际用于比较的宿主 Version Code：显式配置优先，否则从 PackageInfo 读取。
     */
    public long resolveCurrentVersionCode(Context context) {
        if (currentVersionCode != null) {
            return currentVersionCode;
        }
        return readCurrentVersionCode(context);
    }

    /**
     * 读取宿主 APK 的 Version Code（API 28+ 使用 longVersionCode，低版本回退 versionCode）。
     * 读取失败返回 0。
     */
    public static long readCurrentVersionCode(Context context) {
        if (context == null) {
            return 0;
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(context.getPackageName(), 0);
            if (pi != null) {
                if (Build.VERSION.SDK_INT >= 28) {
                    return pi.getLongVersionCode();
                }
                return pi.versionCode;
            }
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "resolve current version code failed, fallback to 0: " + t.getMessage());
        }
        return 0;
    }

    // ───────────────────────── 链式配置 ─────────────────────────

    public KeydroidxUpdateConfig setFallbackUrl(String fallbackUrl) {
        String url = fallbackUrl == null ? "" : fallbackUrl.trim();
        // 换成自定义网盘时清掉默认提取码，避免把蓝奏云的 6666 误提示给别的网盘；
        // 需要密码时再链式调用 setFallbackPassword(...)
        if (!url.isEmpty() && !DEFAULT_FALLBACK_URL.equals(url)
                && DEFAULT_FALLBACK_PASSWORD.equals(fallbackPassword)) {
            fallbackPassword = "";
        }
        this.fallbackUrl = fallbackUrl;
        return this;
    }

    /**
     * 设置备用网盘提取码；传空串表示该网盘无需密码（弹窗不再提示提取码）。
     */
    public KeydroidxUpdateConfig setFallbackPassword(String fallbackPassword) {
        this.fallbackPassword = fallbackPassword;
        return this;
    }

    /** 显式覆盖当前 Version Code（默认自动读取宿主 PackageInfo.versionCode）。 */
    public KeydroidxUpdateConfig setCurrentVersionCode(long currentVersionCode) {
        this.currentVersionCode = currentVersionCode;
        return this;
    }

    public KeydroidxUpdateConfig setTimeoutMs(int timeoutMs) {
        this.timeoutMs = timeoutMs;
        return this;
    }

    public String getFallbackUrl() {
        return (fallbackUrl == null || fallbackUrl.trim().isEmpty())
                ? DEFAULT_FALLBACK_URL : fallbackUrl;
    }

    /** 备用网盘提取码；未配置时为 {@link #DEFAULT_FALLBACK_PASSWORD}（可能为空串） */
    public String getFallbackPassword() {
        return fallbackPassword == null ? "" : fallbackPassword.trim();
    }

    public int getTimeoutMs() {
        return timeoutMs > 0 ? timeoutMs : 10_000;
    }
}
