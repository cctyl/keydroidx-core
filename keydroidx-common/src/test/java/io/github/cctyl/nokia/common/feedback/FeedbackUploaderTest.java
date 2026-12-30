package io.github.cctyl.nokia.common.feedback;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class FeedbackUploaderTest {

    @Test
    public void testBytesToHex() {
        byte[] original = new byte[]{0x00, 0x01, 0x0f, 0x10, (byte) 0xaa, (byte) 0xff};
        assertEquals("00010f10aaff", FeedbackUploader.bytesToHex(original));
    }

    @Test
    public void testTokenProviderReturnsToken() {
        assertNotNull(TokenProvider.createToken("test-token-secret"));
    }

    @Test
    public void testBuildMetaJson() throws Exception {
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("brand", "Nokia");
        extras.put("api_level", 28);
        extras.put("is_root", false);

        String json = FeedbackUploader.buildMetaJson(
                "demoApp",
                "1.0.0",
                "device-abc123",
                "android",
                "13",
                "user@example.com",
                "App crashed when opening menu",
                extras
        );

        JSONObject obj = new JSONObject(json);
        assertEquals("demoApp", obj.getString("app"));
        assertEquals("1.0.0", obj.getString("app_version"));
        assertEquals("device-abc123", obj.getString("device_id"));
        assertEquals("android", obj.getString("system_name"));
        assertEquals("13", obj.getString("system_version"));
        assertEquals("user@example.com", obj.getString("contact"));
        assertEquals("App crashed when opening menu", obj.getString("comment"));
        JSONObject ex = obj.getJSONObject("extras");
        assertEquals("Nokia", ex.getString("brand"));
        assertEquals(28, ex.getInt("api_level"));
        assertEquals(false, ex.getBoolean("is_root"));
        assertTrue("不再发送旧字段 os_version", !obj.has("os_version"));
    }

    /**
     * 服务端 comment 硬限 500 UTF-8 字节，中文 3 字节/字。客户端必须按字节裁剪，
     * 否则 500 个中文字符（1500 字节）会被服务端拒绝。
     */
    @Test
    public void buildMetaJson_commentTruncatedByUtf8Bytes() throws Exception {
        // 200 个中文字 = 600 UTF-8 字节，超过 500 字节上限
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append('测');
        }
        String longComment = sb.toString();

        String json = FeedbackUploader.buildMetaJson(
                "demoApp", "1.0.0", "device-abc123", "android", "13",
                "user@example.com", longComment, null);

        // 提取 comment 值并验证其 UTF-8 字节数 ≤ 500
        JSONObject obj = new JSONObject(json);
        String comment = obj.getString("comment");
        int bytes = comment.getBytes(StandardCharsets.UTF_8).length;
        assertTrue("comment UTF-8 bytes = " + bytes + " must be <= 500", bytes <= 500);
        // 200 字 * 3 = 600 字节 -> 至少裁掉 100 字节（约 33 个中文字）
        assertTrue("comment must be truncated", comment.length() < longComment.length());
        // 不得出现半个字符（解码后乱码）；这里只断言为完整中文字符
        for (char c : comment.toCharArray()) {
            assertTrue("truncated comment contains non-trimmed char", c == '测');
        }
    }

    @Test
    public void buildInstallJson_usesNewIdentityFields() throws Exception {
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("device_brand", "Nokia");
        extras.put("device_model", "N900");
        extras.put("android_version", "13");
        extras.put("android_api", 33);
        extras.put("cpu_cores", 4);
        extras.put("total_mem_mb", 2048);

        String json = InstallUploader.buildInstallJson(
                "keydroidx-sample", "1.1", "android-id-123", "android", "13", extras);

        JSONObject obj = new JSONObject(json);
        assertEquals("keydroidx-sample", obj.getString("app"));
        assertEquals("1.1", obj.getString("app_version"));
        assertEquals("android-id-123", obj.getString("device_id"));
        assertEquals("android", obj.getString("system_name"));
        assertEquals("13", obj.getString("system_version"));
        assertEquals("Nokia", obj.getString("device_brand"));
        assertEquals("N900", obj.getString("device_model"));
        assertEquals(33, obj.getInt("android_api"));
        assertEquals(4, obj.getInt("cpu_cores"));
        assertTrue("不再发送旧字段 android_id", !obj.has("android_id"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void buildInstallJson_rejectsMissingDeviceId() throws Exception {
        InstallUploader.buildInstallJson(
                "keydroidx-sample", "1.1", "", "android", "13", null);
    }
}
