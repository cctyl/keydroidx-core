package io.github.cctyl.nokia.common.update;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.Map;

import io.github.cctyl.nokia.common.config.KeydroidxAppConfigClient;
import io.github.cctyl.nokia.common.log.KeydroidxLog;

/**
 * 检查更新门面（纯逻辑、无 UI，风格对齐 {@code KeydroidxFeedback}）。
 *
 * <p>从自建平台 {@code GET <baseUrl>/config?app=<appName>} 读取下发的整数 Version Code
 * （{@code version_code}），与宿主自身的 {@code PackageInfo.versionCode} 对比；
 * 检查失败时，宿主可用 {@link KeydroidxUpdateConfig#getFallbackUrl()} 引导用户手动下载。</p>
 *
 * <h3>接入示例（无 UI）</h3>
 * <pre>{@code
 * KeydroidxUpdateChecker.check(this,
 *         new KeydroidxUpdateConfig(baseUrl, "myapp", tokenSecret),
 *         result -> {
 *             if (result.status == KeydroidxUpdateResult.Status.UPDATE_AVAILABLE) {
 *                 // result.info.versionCode / resolveDownloadUrl() / changelog ...
 *             }
 *         });
 * }</pre>
 *
 * <p>想要内置复古弹窗交互，直接用 {@link KeydroidxUpdateDialog#checkAndShow(Context, KeydroidxUpdateConfig)}。</p>
 *
 * <p>宿主需声明 {@code android.permission.INTERNET}。</p>
 */
public final class KeydroidxUpdateChecker {

    private static final String TAG = "KeydroidxUpdateChecker";

    private static final java.util.concurrent.ExecutorService sExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    // 懒加载：避免 JVM 单元测试环境（无 Android Looper）类初始化失败
    private static volatile Handler sMainHandler;

    private static Handler mainHandler() {
        if (sMainHandler == null) {
            synchronized (KeydroidxUpdateChecker.class) {
                if (sMainHandler == null) {
                    sMainHandler = new Handler(Looper.getMainLooper());
                }
            }
        }
        return sMainHandler;
    }

    private KeydroidxUpdateChecker() {
    }

    /** 异步检查结果回调（保证在主线程派发） */
    public interface Callback {
        void onResult(KeydroidxUpdateResult result);
    }

    /**
     * 异步检查更新。
     *
     * <p>内部在独立单线程池执行 HTTP 请求，结果回调切回主线程；
     * 任何异常（无网、超时、解析失败）都会归一为
     * {@link KeydroidxUpdateResult.Status#FAILED}，绝不抛出。</p>
     *
     * @param context  任意 Context（用于读取宿主 versionCode），可为 null
     *                 （此时当前 Version Code 取配置覆盖值或 0）
     * @param config   检查配置（服务地址、应用标识、网关密钥缺一不可）
     * @param callback 主线程结果回调，可为 null
     */
    public static void check(Context context, KeydroidxUpdateConfig config, Callback callback) {
        final long currentVersionCode = config != null
                ? config.resolveCurrentVersionCode(context)
                : KeydroidxUpdateConfig.readCurrentVersionCode(context);
        if (config == null || !config.isValid()) {
            KeydroidxLog.w(TAG, "check aborted: invalid config (baseUrl/appName/tokenSecret missing)");
            if (callback != null) {
                callback.onResult(KeydroidxUpdateResult.failed(
                        "配置无效：缺少服务地址、应用标识或网关密钥", currentVersionCode));
            }
            return;
        }
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final KeydroidxUpdateResult result = doCheck(config, currentVersionCode);
                if (callback != null) {
                    mainHandler().post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(result);
                        }
                    });
                }
            }
        });
    }

    /** 后台线程执行的真实检查逻辑 */
    private static KeydroidxUpdateResult doCheck(KeydroidxUpdateConfig config, long currentVersionCode) {
        try {
            KeydroidxAppConfigClient.AppConfig cfg = KeydroidxAppConfigClient.fetchSync(
                    config.getBaseUrl(), config.getAppName(),
                    config.getTokenSecret(), config.getTimeoutMs());
            KeydroidxLog.i(TAG, "platform config fetched: app=" + cfg.app
                    + " version_code=" + cfg.versionCode + " variables=" + cfg.variables.keySet());
            return buildPlatformResult(cfg, currentVersionCode);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "platform config fetch failed: " + t.getClass().getSimpleName()
                    + ": " + t.getMessage(), t);
            return KeydroidxUpdateResult.failed("平台配置获取失败：" + briefReason(t), currentVersionCode);
        }
    }

    /**
     * 把平台下发的 {@code /config} 结果转换为更新检查结果（按 Version Code 比较）。
     *
     * <p>变量约定（均为可选）：{@code update_url} 作为更新链接（可能是网盘链接或文件下载直链），
     * {@code changelog} / {@code release_notes} / {@code update_log} 作为更新说明。</p>
     */
    static KeydroidxUpdateResult buildPlatformResult(KeydroidxAppConfigClient.AppConfig cfg,
                                                     long currentVersionCode) {
        if (cfg == null || cfg.versionCode == null || cfg.versionCode <= 0) {
            return KeydroidxUpdateResult.failed("服务端未配置 Version Code", currentVersionCode);
        }
        Map<String, String> vars = cfg.variables;
        String downloadUrl = firstNonEmpty(vars, "update_url");
        String changelog = firstNonEmpty(vars, "changelog", "release_notes", "update_log");
        KeydroidxUpdateInfo info = new KeydroidxUpdateInfo(
                cfg.versionCode, downloadUrl, null, changelog);
        if (info.isNewerThan(currentVersionCode)) {
            return KeydroidxUpdateResult.available(info, currentVersionCode);
        }
        return KeydroidxUpdateResult.upToDate(info, currentVersionCode);
    }

    private static String firstNonEmpty(Map<String, String> vars, String... keys) {
        if (vars == null) {
            return null;
        }
        for (String key : keys) {
            String v = vars.get(key);
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    private static String briefReason(Throwable t) {
        String msg = t.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return t.getClass().getSimpleName();
        }
        return msg.length() > 120 ? msg.substring(0, 120) : msg;
    }
}
