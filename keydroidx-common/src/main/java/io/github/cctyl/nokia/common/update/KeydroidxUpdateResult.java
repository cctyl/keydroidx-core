package io.github.cctyl.nokia.common.update;

/**
 * 一次检查更新的结果。
 *
 * <p>三种状态：</p>
 * <ul>
 *   <li>{@link Status#UPDATE_AVAILABLE}：远端 Version Code 更高，{@link #info} 非空；</li>
 *   <li>{@link Status#UP_TO_DATE}：已是最新版本，{@link #info} 为远端版本（可为空）；</li>
 *   <li>{@link Status#FAILED}：网络失败 / 响应异常，{@link #error} 描述原因，
 *       建议引导用户前往 {@link KeydroidxUpdateConfig#getFallbackUrl()}。</li>
 * </ul>
 */
public class KeydroidxUpdateResult {

    public enum Status {
        UPDATE_AVAILABLE, UP_TO_DATE, FAILED
    }

    public final Status status;
    /** 最新版本信息；UP_TO_DATE 且网络正常时也携带，FAILED 时为 null */
    public final KeydroidxUpdateInfo info;
    /** 当前宿主 Version Code */
    public final long currentVersionCode;
    /** 失败原因描述；仅 FAILED 时非空 */
    public final String error;

    KeydroidxUpdateResult(Status status, KeydroidxUpdateInfo info, long currentVersionCode, String error) {
        this.status = status;
        this.info = info;
        this.currentVersionCode = currentVersionCode;
        this.error = error;
    }

    static KeydroidxUpdateResult available(KeydroidxUpdateInfo info, long currentVersionCode) {
        return new KeydroidxUpdateResult(Status.UPDATE_AVAILABLE, info, currentVersionCode, null);
    }

    static KeydroidxUpdateResult upToDate(KeydroidxUpdateInfo info, long currentVersionCode) {
        return new KeydroidxUpdateResult(Status.UP_TO_DATE, info, currentVersionCode, null);
    }

    static KeydroidxUpdateResult failed(String error, long currentVersionCode) {
        return new KeydroidxUpdateResult(Status.FAILED, null, currentVersionCode, error);
    }

    @Override
    public String toString() {
        return "KeydroidxUpdateResult{status=" + status + ", currentVersionCode=" + currentVersionCode
                + ", error=" + error + ", info=" + info + "}";
    }
}
