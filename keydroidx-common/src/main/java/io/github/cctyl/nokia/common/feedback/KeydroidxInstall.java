package io.github.cctyl.nokia.common.feedback;

import android.content.Context;
import android.os.Build;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.cctyl.nokia.common.log.KeydroidxLog;

/**
 * 安装统计上报门面（单例/静态方法）。
 *
 * <p>与 {@link KeydroidxFeedback} 共享 {@link KeydroidxFeedbackConfig}（同一台服务器、同一套
 * 网关动态 Token 鉴权、同一个应用标识与版本）。SDK 内部从配置中的 {@code baseUrl} 自动拼接
 * {@code /install} 路径，无需接入方单独配置。</p>
 *
 * <h3>上报时机（自动幂等）</h3>
 * <ul>
 *   <li>首次安装启动时上报一次；</li>
 *   <li>APP 版本升级后（versionName 变化）再上报一次；</li>
 *   <li>其余情况（同一 device_id + 同一版本）直接跳过，不重复上报。</li>
 * </ul>
 *
 * <p>服务端按 {@code (app, device_id)} 去重：首次计为一次安装；同一设备再次上报
 * （例如升级）不重复计安装数，但会把该设备的版本等字段更新为最新。</p>
 *
 * <h3>接入示例</h3>
 * <pre>{@code
 * // Application.onCreate 中，紧跟 KeydroidxFeedback.init(...) 之后调用
 * KeydroidxInstall.reportOnce(this);
 * }</pre>
 * 失败静默返回，绝不影响 APP 正常使用；失败时不记录「已上报」，下次启动还会再试。
 *
 * <p>协议规范见 log_upload/docs/CLIENT_API.md 第 3 节。</p>
 */
public final class KeydroidxInstall {

    private static final String TAG = "KeydroidxInstall";
    private static final String PREFS = "nokia_install_report";
    private static final String KEY_LAST_ANDROID_ID = "last_android_id";
    private static final String KEY_LAST_VERSION = "last_version";

    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor();

    private KeydroidxInstall() {
    }

    /**
     * 需要时才上报：已记录过相同 (android_id, 版本) 就直接返回。
     *
     * <p>调用时机：建议在 {@code Application.onCreate} 里调用，内部在后台单线程池执行，
     * 不阻塞主线程、不抛异常、不等结果。</p>
     *
     * <p>未调用 {@link KeydroidxFeedback#init(KeydroidxFeedbackConfig)} 或配置无效时静默跳过，
     * 不会影响反馈上报能力。</p>
     *
     * @param context 任意 Context，内部取 ApplicationContext
     */
    public static void reportOnce(Context context) {
        if (context == null) {
            return;
        }
        final KeydroidxFeedbackConfig cfg = KeydroidxFeedback.getConfig();
        if (cfg == null || !cfg.isValid()) {
            KeydroidxLog.w(TAG, "reportOnce aborted: KeydroidxFeedbackConfig not initialized or invalid");
            return;
        }
        final String installUrl = cfg.resolveInstallUrl();
        if (installUrl == null || installUrl.isEmpty()) {
            KeydroidxLog.w(TAG, "reportOnce aborted: install url not resolved");
            return;
        }
        // 注意：不在主线程同步取 applicationContext —— 调用方可能在 Application.attachBaseContext
        // 阶段就调用本方法，此时 Application 尚在 attach 过程，getApplicationContext() 会返回 null。
        // 把原 context 传进后台线程，执行时 attachBaseContext 已返回，再取 applicationContext 才安全。
        final Context callerContext = context;
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Context app = callerContext.getApplicationContext();
                    if (app == null) {
                        app = callerContext;
                    }
                    doReportOnce(app, cfg, installUrl);
                } catch (Throwable t) {
                    // 兜底：连线程入口的意外异常也不能影响宿主
                    KeydroidxLog.w(TAG, "reportOnce runnable error: "
                            + t.getClass().getSimpleName() + ": " + t.getMessage(), t);
                }
            }
        });
    }

    private static void doReportOnce(Context context, KeydroidxFeedbackConfig cfg, String installUrl) {
        try {
            String deviceId = DeviceInfoCollector.readDeviceId(context);
            if (deviceId == null) {
                // 取不到 / 全零 → 放弃本次上报，避免产生脏数据被服务端拒
                KeydroidxLog.w(TAG, "reportOnce aborted: device_id unavailable");
                return;
            }

            // app_version 缺失时：去重判断必然失效，且上报成功后 putString(KEY_LAST_VERSION, null)
            // 等价于移除该键，会导致每次启动都重复上报。与 deviceId == null 同样处理：放弃本次上报。
            if (cfg.appVersion == null || cfg.appVersion.trim().isEmpty()) {
                KeydroidxLog.w(TAG, "reportOnce aborted: app_version unavailable");
                return;
            }

            android.content.SharedPreferences sp = prefs(context);
            String lastId = sp.getString(KEY_LAST_ANDROID_ID, null);
            String lastVer = sp.getString(KEY_LAST_VERSION, null);
            // 同一台设备、同一版本已上报过 → 跳过
            if (deviceId.equals(lastId) && cfg.appVersion.equals(lastVer)) {
                return;
            }

            // 复用设备信息采集器（仅公开 API，不含隐私敏感数据）
            Map<String, Object> extras = DeviceInfoCollector.collect(context);

            String systemVersion = Build.VERSION.RELEASE;
            if (systemVersion == null || systemVersion.trim().isEmpty()) {
                systemVersion = "unknown";
            }
            String json = InstallUploader.buildInstallJson(
                    cfg.appName, cfg.appVersion, deviceId,
                    "android", systemVersion.trim(), extras);
            boolean ok = InstallUploader.send(installUrl, cfg.tokenSecret, json);
            if (ok) {
                // 只有上报成功才记录；失败的下次启动还会再试
                prefs(context).edit()
                        .putString(KEY_LAST_ANDROID_ID, deviceId)
                        .putString(KEY_LAST_VERSION, cfg.appVersion)
                        .apply();
                KeydroidxLog.d(TAG, "install report sent: " + cfg.appName + " v" + cfg.appVersion);
            } else {
                KeydroidxLog.w(TAG, "install report failed, will retry next launch");
            }
        } catch (Throwable t) {
            // 全程兜底：统计失败绝不能影响 APP 正常使用
            KeydroidxLog.w(TAG, "reportOnce error: " + t.getClass().getSimpleName()
                    + ": " + t.getMessage(), t);
        }
    }

    private static android.content.SharedPreferences prefs(Context context) {
        // 部分 4.4 ROM 上 getApplicationContext() 可能返回 null（Application 未 attach 完成或 ROM 缺陷），
        // 直接链式调用会抛 NPE，这里为 null 时回退到调用方传入的 context
        Context c = context.getApplicationContext();
        if (c == null) {
            c = context;
        }
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
