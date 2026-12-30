package io.github.cctyl.nokia.common.feedback;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.cctyl.nokia.common.log.KeydroidxLog;

/**
 * 反馈上报门面（单例/静态方法）。
 *
 * <p>宿主接入示例：</p>
 * <pre>
 *   KeydroidxFeedback.init(new KeydroidxFeedbackConfig(
 *       BuildConfig.FEEDBACK_URL,
 *       BuildConfig.FEEDBACK_TOKEN_SECRET,
 *       "myapp",
 *       BuildConfig.VERSION_NAME,
 *       null)); // null = 使用默认日志目录 Android/data/&lt;包名&gt;/files/log
 * </pre>
 */
public class KeydroidxFeedback {

    private static final String TAG = "KeydroidxFeedback";
    private static volatile KeydroidxFeedbackConfig sCachedConfig;
    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor();
    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());

    protected KeydroidxFeedback() {
    }

    /**
     * 注册全局配置（APP 启动时调用一次）。
     */
    public static void init(KeydroidxFeedbackConfig config) {
        sCachedConfig = config;
    }

    /**
     * 获取已注册的配置，未注册返回 null。
     */
    public static KeydroidxFeedbackConfig getConfig() {
        return sCachedConfig;
    }

    /**
     * 检查当前是否已完成有效配置。
     */
    public static boolean isConfigured() {
        KeydroidxFeedbackConfig cfg = sCachedConfig;
        return cfg != null && cfg.isValid();
    }

    /**
     * 解析实际使用的日志目录。
     * 如果配置中指定了 logDir 则优先使用；否则使用默认目录 Android/data/<包名>/files/log
     */
    public static File resolveLogDir(Context context) {
        KeydroidxFeedbackConfig cfg = sCachedConfig;
        if (cfg != null && cfg.logDir != null) {
            return cfg.logDir;
        }
        return context != null ? KeydroidxLog.getDefaultLogDir(context) : null;
    }

    /**
     * 异步提交反馈。
     *
     * <p>任何失败（未配置、缺必填字段、无网络、超时、服务端异常）都只会通过回调返回
     * {@code false} 并写日志，绝不抛出异常影响宿主。</p>
     *
     * @param context   上下文，用于兜底解析默认日志目录及设备信息 extras
     * @param contact   联系方式（QQ / 微信 / 邮箱等，必填）
     * @param comment   问题描述（可选）
     * @param extraInfo 自定义额外信息（将与系统设备信息合并）
     * @param attachLog 是否附带运行日志
     * @param callback  主线程结果回调
     */
    public static void submit(Context context,
                              String contact,
                              String comment,
                              Map<String, Object> extraInfo,
                              boolean attachLog,
                              Callback callback) {
        try {
            submitInternal(context, contact, comment, extraInfo, attachLog, callback);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "submit aborted by unexpected error: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage(), t);
            if (callback != null) {
                callback.onResult(false);
            }
        }
    }

    private static void submitInternal(Context context,
                                       String contact,
                                       String comment,
                                       Map<String, Object> extraInfo,
                                       boolean attachLog,
                                       Callback callback) {
        KeydroidxFeedbackConfig cfg = sCachedConfig;
        if (cfg == null || !cfg.isValid()) {
            KeydroidxLog.w(TAG, "submit aborted: KeydroidxFeedbackConfig not initialized or invalid");
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }
        // contact 是协议必填项（服务端要求 1~100 字符），空值会变成一条无效反馈，提前拦截。
        if (contact == null || contact.trim().isEmpty()) {
            KeydroidxLog.w(TAG, "submit aborted: contact is required but was null/empty");
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }

        // 服务端要求 device_id 必填（ANDROID_ID），取不到时直接失败而不是发一条无效反馈。
        String deviceId = DeviceInfoCollector.readDeviceId(context);
        if (deviceId == null) {
            KeydroidxLog.w(TAG, "submit aborted: device_id unavailable");
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }

        File logDir = resolveLogDir(context);

        Map<String, Object> extras = DeviceInfoCollector.collect(context);
        if (extraInfo != null) {
            extras.putAll(extraInfo);
        }

        FeedbackRequest req = new FeedbackRequest(
                cfg.resolveUploadUrl(),
                cfg.tokenSecret,
                cfg.appName,
                cfg.appVersion,
                deviceId,
                contact,
                comment,
                logDir,
                attachLog,
                extras);

        doSubmit(req, callback);
    }

    /**
     * 底层提交方法，在独立单线程池中执行并在主线程回调。
     */
    public static void doSubmit(final FeedbackRequest req, final Callback callback) {
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                boolean success = false;
                try {
                    success = FeedbackUploader.submit(
                            req.uploadUrl,
                            req.tokenSecret,
                            req.appName,
                            req.appVersion,
                            req.deviceId,
                            req.contact,
                            req.comment,
                            req.attachLog ? req.logDir : null,
                            req.extras);
                } catch (Throwable t) {
                    KeydroidxLog.w(TAG, "doSubmit unexpected error: "
                            + t.getClass().getSimpleName() + ": " + t.getMessage(), t);
                }

                final boolean ok = success;
                if (callback != null) {
                    sMainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(ok);
                        }
                    });
                }
            }
        });
    }

    /**
     * 结果回调接口（保证在 Android 主线程派发）。
     */
    public interface Callback {
        void onResult(boolean success);
    }
}
