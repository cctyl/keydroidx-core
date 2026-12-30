package io.github.cctyl.nokia.common.update;

/**
 * 一次检查拿到的远端最新版本信息（平台 {@code /config} 下发）。
 */
public class KeydroidxUpdateInfo {

    /** 远端最新 Version Code（Android versionCode，单调递增） */
    public final long versionCode;
    /** 更新链接（来自变量 update_url，可能是网盘链接或文件直链）；可能为 null */
    public final String downloadUrl;
    /** 保留兼容字段；检查更新不再从变量解析网页地址，始终为 null */
    public final String htmlUrl;
    /** 更新说明（来自变量 changelog / release_notes / update_log）；可能为 null */
    public final String changelog;

    public KeydroidxUpdateInfo(long versionCode, String downloadUrl, String htmlUrl, String changelog) {
        this.versionCode = versionCode;
        this.downloadUrl = emptyToNull(downloadUrl);
        this.htmlUrl = emptyToNull(htmlUrl);
        this.changelog = emptyToNull(changelog);
    }

    private static String emptyToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }

    /** 该版本是否比传入的当前 Version Code 更新 */
    public boolean isNewerThan(long currentVersionCode) {
        return versionCode > currentVersionCode;
    }

    /**
     * 实际可用于下载的 URL：优先直链，没有时退回网页地址。
     */
    public String resolveDownloadUrl() {
        if (downloadUrl != null) {
            return downloadUrl;
        }
        return htmlUrl;
    }

    @Override
    public String toString() {
        return "KeydroidxUpdateInfo{versionCode=" + versionCode
                + ", downloadUrl=" + downloadUrl + "}";
    }
}
