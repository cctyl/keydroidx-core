package io.github.cctyl.nokia.common.feedback;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import io.github.cctyl.nokia.common.log.KeydroidxLog;

/**
 * 安装统计上报客户端实现（纯 Java 1.8，零第三方依赖）。
 *
 * <p>与 {@link FeedbackUploader} 共用同一台服务器、同一套网关动态 Token 鉴权，仅接口路径与请求体不同：</p>
 * <ul>
 *   <li>方法：POST /install</li>
 *   <li>请求头：每次请求动态生成 {@code Token}（与 /upload 完全一致）</li>
 *   <li>Content-Type：application/json</li>
 *   <li>Body：JSON 对象（五个必填身份字段 + 设备信息）</li>
 *   <li>应答：HTTP 200 表示成功；其余一律视为失败</li>
 * </ul>
 *
 * <p>动态 Token 直接复用 {@link TokenProvider}，
 * 不重复实现，确保两端始终一致。</p>
 *
 * <p>协议规范见 log_upload/docs/CLIENT_API.md。</p>
 */
public final class InstallUploader {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final String TAG = "InstallUploader";

    /** 服务端 Body 上限（16 KiB） */
    private static final int MAX_BODY = 16 * 1024;
    /** 失败最多重试次数（含首次），间隔约 1 秒 */
    private static final int MAX_ATTEMPTS = 2;

    private InstallUploader() {
    }

    /**
     * 发送安装统计上报。
     *
     * <p>失败时最多重试 1 次；参数不合法时直接失败，不无限重试。</p>
     *
     * @param url         安装统计接口地址（…/install）
     * @param tokenSecret 网关动态 Token 密钥（与 /upload 共用）
     * @param json        已组装好的 JSON 字符串
     * @return true 表示服务端确认成功（HTTP 200）
     */
    public static boolean send(String url, String tokenSecret, String json) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        if (body.length > MAX_BODY) {
            KeydroidxLog.w(TAG, "install body too large: " + body.length);
            return false;
        }
        if (tokenSecret == null || tokenSecret.trim().isEmpty()) {
            KeydroidxLog.w(TAG, "token secret empty");
            return false;
        }

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            if (doSend(url, tokenSecret, body)) {
                return true;
            }
            if (attempt < MAX_ATTEMPTS - 1) {
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException ignored) {
                    KeydroidxLog.w(TAG, "retry sleep interrupted, abort install upload");
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean doSend(String urlStr, String tokenSecret, byte[] body) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Connection", "close");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Token", TokenProvider.createToken(tokenSecret));
            conn.setFixedLengthStreamingMode(body.length);

            OutputStream out = conn.getOutputStream();
            out.write(body);
            out.flush();
            out.close();

            int code = conn.getResponseCode();
            if (code != 200) {
                KeydroidxLog.w(TAG, "server response code: " + code);
            }
            return code == 200;
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "send failed: " + t.getClass().getSimpleName()
                    + ": " + t.getMessage());
            return false;
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ---------- JSON 组装 ----------

    /**
     * 组装 /install 请求 JSON。
     *
     * <p>服务端只强制五个身份字段：{@code app}、{@code app_version}、{@code device_id}、
     * {@code system_name}、{@code system_version}；其余顶层字段任意 JSON，原样留存。
     * 这里把采集到的设备信息尽量写入常用统计字段（device_brand / device_model 等）。</p>
     *
     * @param appName       应用标识（仅 [A-Za-z0-9_-]，≤32）
     * @param appVersion    应用版本名（≤32）
     * @param deviceId      设备标识（ANDROID_ID）
     * @param systemName    系统名（android）
     * @param systemVersion 系统版本（如 13）
     * @param extras        {@link DeviceInfoCollector#collect} 返回的设备信息 map
     */
    public static String buildInstallJson(String appName, String appVersion,
                                          String deviceId, String systemName, String systemVersion,
                                          Map<String, Object> extras)
            throws org.json.JSONException {
        if (appName == null || appName.trim().isEmpty()) {
            throw new IllegalArgumentException("app must not be null or empty");
        }
        if (appVersion == null || appVersion.trim().isEmpty()) {
            throw new IllegalArgumentException("app_version must not be null or empty");
        }
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException("device_id must not be null or empty");
        }
        if (systemName == null || systemName.trim().isEmpty()) {
            throw new IllegalArgumentException("system_name must not be null or empty");
        }
        if (systemVersion == null || systemVersion.trim().isEmpty()) {
            throw new IllegalArgumentException("system_version must not be null or empty");
        }
        JSONObject j = new JSONObject();
        // ---- 必填 5 个身份字段 ----
        j.put("app", take(appName, 32));
        j.put("app_version", take(appVersion, 32));
        j.put("device_id", take(deviceId, 128));
        j.put("system_name", take(systemName, 32));
        j.put("system_version", take(systemVersion, 64));
        // ---- 设备信息（服务端原样留存，device_brand / device_model 用于统计） ----
        putOptionalString(j, "device_brand", stringFrom(extras, "device_brand"), 64);
        putOptionalString(j, "device_model", stringFrom(extras, "device_model"), 64);
        putOptionalString(j, "device_manufacturer", stringFrom(extras, "device_manufacturer"), 64);
        putOptionalString(j, "android_version", stringFrom(extras, "android_version"), 32);
        putOptionalInt(j, "android_api", intFrom(extras, "android_api", -1), 0, 100000);
        putOptionalString(j, "locale", stringFrom(extras, "locale"), 32);
        putOptionalString(j, "screen_px", stringFrom(extras, "screen_px"), 32);
        putOptionalString(j, "screen_density", stringFrom(extras, "screen_density"), 16);
        putOptionalInt(j, "total_mem_mb", intFrom(extras, "total_mem_mb", -1), 0, 1_000_000);
        putOptionalInt(j, "total_disk_mb", intFrom(extras, "total_disk_mb", -1), 0, 1_000_000_000);
        putOptionalString(j, "cpu_hardware", stringFrom(extras, "cpu_hardware"), 64);
        putOptionalInt(j, "cpu_cores", intFrom(extras, "cpu_cores", -1), 1, 256);
        putOptionalString(j, "gpu_renderer", stringFrom(extras, "gpu_renderer"), 64);
        putOptionalString(j, "gpu_vendor", stringFrom(extras, "gpu_vendor"), 32);
        putOptionalString(j, "supported_abis", stringFrom(extras, "supported_abis"), 128);
        return j.toString();
    }

    /** 仅在 value 非空时写入（截断到 max） */
    private static void putOptionalString(JSONObject j, String key, String value, int max)
            throws org.json.JSONException {
        if (value != null && !value.isEmpty()) {
            j.put(key, take(value, max));
        }
    }

    /** 仅在 value >= min 且在 [min,max] 范围时写入 */
    private static void putOptionalInt(JSONObject j, String key, int value, int min, int max)
            throws org.json.JSONException {
        if (value >= min && value <= max) {
            j.put(key, value);
        }
    }

    /** 从 extras 取字符串值，兼容 String/Number/Boolean */
    private static String stringFrom(Map<String, Object> extras, String key) {
        if (extras == null) return null;
        Object v = extras.get(key);
        if (v == null) return null;
        return String.valueOf(v);
    }

    /** 从 extras 取 int 值，兼容 Number/可解析数字的 String */
    private static int intFrom(Map<String, Object> extras, String key, int def) {
        if (extras == null) return def;
        Object v = extras.get(key);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException ignored) {
                KeydroidxLog.w(TAG, "extras int parse failed, key=" + key + ", value=" + v);
                return def;
            }
        }
        return def;
    }

    private static String take(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }
}
