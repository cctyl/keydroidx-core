package io.github.cctyl.nokia.common.config;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.cctyl.nokia.common.feedback.KeydroidxFeedback;
import io.github.cctyl.nokia.common.feedback.KeydroidxFeedbackConfig;
import io.github.cctyl.nokia.common.feedback.TokenProvider;
import io.github.cctyl.nokia.common.log.KeydroidxLog;

/**
 * 平台配置（版本码与变量）读取客户端。
 *
 * <p>对应后端 {@code GET <baseUrl>/config?app=<app>}，一次请求同时返回 Version Code 与全部变量：
 * {@code {"app":"...","version_code":106,"variables":{"k":"v"}}}。
 * 与反馈/安装上报共用 {@link KeydroidxFeedbackConfig} 的服务根地址与网关动态 Token 密钥。</p>
 *
 * <p>所有网络错误（无网、超时、非 200、解析失败）都被收敛为回调里的错误描述，绝不抛出异常；
 * 版本读取失败不应阻断应用启动，调用方回退为「不提示更新 / 使用默认值」即可。</p>
 *
 * <p>变量建议使用 {@link #fetchWithDefaults(Map, Callback)} 或
 * {@link AppConfig#variable(String, String)} 读取：远端缺失或断网时自动回退到本地默认值。</p>
 *
 * <p>请求频率由 SDK 统一控制：成功结果（含 version_code 与全部变量）会持久化缓存，
 * 首次安装立即请求一次，之后 5 天内所有读取（检查更新、变量读取）直接复用缓存，
 * 不再重复请求后端；请求失败同样节流 5 天。</p>
 */
public final class KeydroidxAppConfigClient {

    private static final String TAG = "KeydroidxAppConfigClient";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 10_000;
    private static final int MAX_BODY = 256 * 1024;

    private static final String CACHE_PREFS = "nokia_app_config_prefs";
    private static final String KEY_CACHE_ENTRY = "config_cache_entry";
    /** /config 下发的缓存与请求节流间隔：5 天。 */
    static final long CACHE_TTL_MS = 5L * 24L * 60L * 60L * 1000L;

    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor();
    private static volatile Handler sMainHandler;

    private KeydroidxAppConfigClient() {
    }

    /** 一次读取到的远端配置；versionCode 在服务端尚未配置时为 null，variables 永不为 null。 */
    public static final class AppConfig {
        public final String app;
        public final Long versionCode;
        public final Map<String, String> variables;

        public AppConfig(String app, Long versionCode, Map<String, String> variables) {
            this.app = app == null ? "" : app;
            this.versionCode = versionCode;
            this.variables = variables == null
                    ? Collections.<String, String>emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(variables));
        }

        /** 读取单个变量；不存在返回 null。 */
        public String variable(String name) {
            return variables.get(name);
        }

        /**
         * 读取单个变量；远端不存在或值为空串时返回 {@code defaultValue}。
         * 无网络、服务不可用或服务端未配置该变量时，调用方都能拿到本地兜底值。
         */
        public String variable(String name, String defaultValue) {
            String v = variables.get(name);
            return (v == null || v.isEmpty()) ? defaultValue : v;
        }

        /** 返回合并了本地默认值的只读变量表：远端非空值优先，缺失项使用 {@code defaults}。 */
        public Map<String, String> variablesWithDefaults(Map<String, String> defaults) {
            return mergeVariables(defaults, variables);
        }
    }

    /** 异步结果回调（主线程派发）；失败时 config 为 null、error 描述原因。 */
    public interface Callback {
        void onResult(AppConfig config, String error);
    }

    /**
     * 使用 {@link KeydroidxFeedback#getConfig()} 中的 baseUrl / appName / tokenSecret 异步读取配置。
     */
    public static void fetch(Callback callback) {
        final KeydroidxFeedbackConfig cfg = KeydroidxFeedback.getConfig();
        if (cfg == null || !cfg.isValid()) {
            if (callback != null) {
                callback.onResult(null, "反馈服务配置无效（缺少服务地址或网关密钥）");
            }
            return;
        }
        final String baseUrl = cfg.baseUrl;
        final String app = cfg.appName;
        final String tokenSecret = cfg.tokenSecret;
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                AppConfig config = null;
                String error = null;
                try {
                    config = fetchSync(baseUrl, app, tokenSecret, CONNECT_TIMEOUT_MS);
                    KeydroidxLog.i(TAG, "config fetched: app=" + config.app
                            + " version_code=" + config.versionCode
                            + " variables=" + config.variables.keySet());
                } catch (Throwable t) {
                    error = t.getClass().getSimpleName() + ": " + t.getMessage();
                    KeydroidxLog.w(TAG, "fetch config failed: " + error, t);
                }
                if (callback != null) {
                    final AppConfig finalConfig = config;
                    final String finalError = error;
                    mainHandler().post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(finalConfig, finalError);
                        }
                    });
                }
            }
        });
    }

    /**
     * 带本地默认值的异步配置读取：无论成功、断网、超时还是服务端报错，
     * 回调中的 {@code config} 永远非 null；失败时 {@code versionCode} 为 null，
     * {@code variables} 为传入的本地默认值（成功时为本地默认值 + 远端变量，远端非空值优先）。
     * {@code error} 仅在失败时非 null，用于日志或上层提示，不影响使用默认配置继续运行。
     */
    public static void fetchWithDefaults(final Map<String, String> localDefaults,
                                         Callback callback) {
        final Map<String, String> defaults = mergeVariables(localDefaults, null);
        final KeydroidxFeedbackConfig cfg = KeydroidxFeedback.getConfig();
        if (cfg == null || !cfg.isValid()) {
            if (callback != null) {
                callback.onResult(new AppConfig(cfg == null ? "" : cfg.appName, null, defaults),
                        "反馈服务配置无效（缺少服务地址或网关密钥）");
            }
            return;
        }
        final String baseUrl = cfg.baseUrl;
        final String app = cfg.appName;
        final String tokenSecret = cfg.tokenSecret;
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                AppConfig config;
                String error = null;
                try {
                    AppConfig remote = fetchSync(baseUrl, app, tokenSecret, CONNECT_TIMEOUT_MS);
                    config = new AppConfig(remote.app, remote.versionCode,
                            mergeVariables(defaults, remote.variables));
                    KeydroidxLog.i(TAG, "config fetched with defaults: app=" + config.app
                            + " version_code=" + config.versionCode
                            + " variables=" + config.variables.keySet());
                } catch (Throwable t) {
                    error = t.getClass().getSimpleName() + ": " + t.getMessage();
                    config = new AppConfig(app, null, defaults);
                    KeydroidxLog.w(TAG, "fetch config failed, using local defaults: " + error, t);
                }
                if (callback != null) {
                    final AppConfig finalConfig = config;
                    final String finalError = error;
                    mainHandler().post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(finalConfig, finalError);
                        }
                    });
                }
            }
        });
    }

    /** 合并变量表：defaults 为兜底，remote 中的非空值覆盖同名默认值。 */
    static Map<String, String> mergeVariables(Map<String, String> defaults,
                                              Map<String, String> remote) {
        Map<String, String> merged = new LinkedHashMap<>();
        if (defaults != null) {
            for (Map.Entry<String, String> e : defaults.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    merged.put(e.getKey(), e.getValue());
                }
            }
        }
        if (remote != null) {
            for (Map.Entry<String, String> e : remote.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    merged.put(e.getKey(), e.getValue());
                }
            }
        }
        return Collections.unmodifiableMap(merged);
    }

    /**
     * 同步读取配置（阻塞当前线程，禁止在主线程调用）。
     *
     * <p>带 5 天缓存与请求节流：命中缓存直接返回，不发起网络请求；
     * 未命中时请求成功后缓存，失败也记录尝试时间避免频繁重试。</p>
     */
    public static synchronized AppConfig fetchSync(String baseUrl, String app, String tokenSecret, int timeoutMs)
            throws Exception {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("baseUrl empty");
        }
        if (app == null || app.trim().isEmpty()) {
            throw new IllegalArgumentException("app empty");
        }
        if (tokenSecret == null || tokenSecret.trim().isEmpty()) {
            throw new IllegalArgumentException("token secret empty");
        }
        Context ctx = KeydroidxLog.getAppContext();
        long now = System.currentTimeMillis();
        if (ctx != null) {
            CacheEntry cached = readCache(ctx, baseUrl, app);
            if (cached != null && now >= cached.attemptMs
                    && now - cached.attemptMs < CACHE_TTL_MS) {
                if (cached.config != null) {
                    KeydroidxLog.i(TAG, "config cache hit: app=" + app
                            + " version_code=" + cached.config.versionCode
                            + " variables=" + cached.config.variables.keySet());
                    return cached.config;
                }
                throw new IllegalStateException("config request throttled: last attempt within 5 days");
            }
        }
        try {
            AppConfig config = doFetchSync(baseUrl, app, tokenSecret, timeoutMs);
            if (ctx != null) {
                writeCache(ctx, baseUrl, app, System.currentTimeMillis(), config);
            }
            return config;
        } catch (Exception e) {
            if (ctx != null) {
                writeCache(ctx, baseUrl, app, System.currentTimeMillis(), null);
            }
            throw e;
        }
    }

    private static AppConfig doFetchSync(String baseUrl, String app, String tokenSecret, int timeoutMs)
            throws Exception {
        int timeout = timeoutMs > 0 ? timeoutMs : CONNECT_TIMEOUT_MS;
        HttpURLConnection conn = null;
        try {
            URL url = new URL(resolveConfigUrl(baseUrl, app));
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(Math.max(timeout, READ_TIMEOUT_MS));
            conn.setUseCaches(false);
            conn.setRequestProperty("Connection", "close");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Token", TokenProvider.createToken(tokenSecret));
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_BODY) {
                    throw new IllegalStateException("config body too large");
                }
                bos.write(buf, 0, n);
            }
            return parse(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 持久化缓存条目：记录归属的 baseUrl/app、最近一次尝试时间与最近一次成功结果。 */
    private static final class CacheEntry {
        final long attemptMs;
        final AppConfig config;

        CacheEntry(long attemptMs, AppConfig config) {
            this.attemptMs = attemptMs;
            this.config = config;
        }
    }

    private static CacheEntry readCache(Context context, String baseUrl, String app) {
        try {
            SharedPreferences sp = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_CACHE_ENTRY, null);
            if (raw == null || raw.isEmpty()) {
                return null;
            }
            JSONObject o = new JSONObject(raw);
            if (!baseUrl.equals(o.optString("base_url", ""))
                    || !app.equals(o.optString("app", ""))) {
                return null;
            }
            long attemptMs = o.optLong("attempt_ms", 0L);
            JSONObject cfgObj = o.optJSONObject("config");
            AppConfig cfg = cfgObj == null ? null : parse(cfgObj.toString());
            return new CacheEntry(attemptMs, cfg);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "read config cache failed: " + t.getMessage(), t);
            return null;
        }
    }

    private static void writeCache(Context context, String baseUrl, String app,
                                   long attemptMs, AppConfig config) {
        try {
            JSONObject o = new JSONObject();
            o.put("base_url", baseUrl);
            o.put("app", app);
            o.put("attempt_ms", attemptMs);
            if (config != null) {
                JSONObject cfg = new JSONObject();
                cfg.put("app", config.app);
                cfg.put("version_code", config.versionCode == null ? JSONObject.NULL : config.versionCode);
                JSONObject vars = new JSONObject();
                for (Map.Entry<String, String> e : config.variables.entrySet()) {
                    vars.put(e.getKey(), e.getValue());
                }
                cfg.put("variables", vars);
                o.put("config", cfg);
            } else {
                o.put("config", JSONObject.NULL);
            }
            context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_CACHE_ENTRY, o.toString()).apply();
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "write config cache failed: " + t.getMessage(), t);
        }
    }

    /** 解析 /config 响应 JSON。 */
    public static AppConfig parse(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            String app = obj.optString("app", "");
            Long versionCode = null;
            if (!obj.isNull("version_code")) {
                Object v = obj.opt("version_code");
                if (v instanceof Number) {
                    versionCode = ((Number) v).longValue();
                } else if (v instanceof String) {
                    String s = ((String) v).trim();
                    if (!s.isEmpty()) {
                        try {
                            versionCode = Long.parseLong(s);
                        } catch (NumberFormatException ignored) {
                            throw new IllegalArgumentException("invalid version_code: " + s);
                        }
                    }
                }
            }
            Map<String, String> variables = new LinkedHashMap<>();
            JSONObject vo = obj.optJSONObject("variables");
            if (vo != null) {
                Iterator<String> keys = vo.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    Object value = vo.opt(key);
                    if (value != null && !JSONObject.NULL.equals(value)) {
                        variables.put(key, String.valueOf(value));
                    }
                }
            }
            return new AppConfig(app, versionCode, variables);
        } catch (Throwable t) {
            throw new IllegalArgumentException("invalid config json: " + t.getMessage(), t);
        }
    }

    /** 拼接配置接口地址：{@code baseUrl + "/config?app=<urlencoded>"}。 */
    public static String resolveConfigUrl(String baseUrl, String app) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        try {
            return b + "/config?app=" + URLEncoder.encode(app == null ? "" : app, "UTF-8");
        } catch (Exception e) {
            return b + "/config?app=" + (app == null ? "" : app);
        }
    }

    private static Handler mainHandler() {
        if (sMainHandler == null) {
            synchronized (KeydroidxAppConfigClient.class) {
                if (sMainHandler == null) {
                    sMainHandler = new Handler(Looper.getMainLooper());
                }
            }
        }
        return sMainHandler;
    }
}
