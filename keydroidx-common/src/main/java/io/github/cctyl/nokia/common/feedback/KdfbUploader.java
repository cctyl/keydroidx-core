package io.github.cctyl.nokia.common.feedback;

import java.io.File;
import java.util.Map;

/**
 * @deprecated 旧协议入口，请使用 {@link FeedbackUploader}。
 */
@Deprecated
public final class KdfbUploader {

    public static final int MAX_ZIP = FeedbackUploader.MAX_ZIP;
    public static final long MAX_SINGLE_LOG = FeedbackUploader.MAX_SINGLE_LOG;

    private KdfbUploader() {
    }

    public static final class ZipResult {
        public final byte[] zipBytes;
        public final int includedFiles;
        public final int skippedFiles;
        public final long originalTotalBytes;

        public ZipResult(byte[] zipBytes, int includedFiles, int skippedFiles, long originalTotalBytes) {
            this.zipBytes = zipBytes;
            this.includedFiles = includedFiles;
            this.skippedFiles = skippedFiles;
            this.originalTotalBytes = originalTotalBytes;
        }

        public boolean isEmpty() {
            return zipBytes.length == 0;
        }

        public boolean isTrimmed() {
            return skippedFiles > 0;
        }
    }

    public static ZipResult zipLogs(File dir) {
        FeedbackUploader.ZipResult res = FeedbackUploader.zipLogs(dir);
        return new ZipResult(res.zipBytes, res.includedFiles, res.skippedFiles, res.originalTotalBytes);
    }

    public static boolean submit(String host, int port, String tokenSecret,
                                 String appName, String appVersion, String deviceId,
                                 String contact, String comment,
                                 File logDir, Map<String, Object> extras) {
        String url = "http://" + host + ":" + port + "/upload";
        return FeedbackUploader.submit(url, tokenSecret, appName, appVersion, deviceId,
                contact, comment, logDir, extras);
    }
}
