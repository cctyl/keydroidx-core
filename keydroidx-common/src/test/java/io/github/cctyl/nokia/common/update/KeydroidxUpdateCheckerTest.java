package io.github.cctyl.nokia.common.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import io.github.cctyl.nokia.common.config.KeydroidxAppConfigClient;

/**
 * 检查更新纯逻辑单元测试：平台配置校验、Version Code 比较、下载变量映射、备用网盘设置。
 */
public class KeydroidxUpdateCheckerTest {

    private static KeydroidxUpdateConfig newConfig() {
        return new KeydroidxUpdateConfig("https://your.server.com/api/prefix",
                "keydroidx-sample", "token-secret");
    }

    // ---------- 配置校验 ----------

    @Test
    public void config_validWhenAllFieldsPresent() {
        KeydroidxUpdateConfig c = newConfig();
        assertTrue(c.isValid());
        assertEquals("https://your.server.com/api/prefix", c.getBaseUrl());
        assertEquals("keydroidx-sample", c.getAppName());
        assertEquals("token-secret", c.getTokenSecret());
    }

    @Test
    public void config_invalidWhenAnyFieldBlank() {
        assertFalse(new KeydroidxUpdateConfig("", "app", "token").isValid());
        assertFalse(new KeydroidxUpdateConfig("https://x", " ", "token").isValid());
        assertFalse(new KeydroidxUpdateConfig("https://x", "app", "").isValid());
        assertFalse(new KeydroidxUpdateConfig(null, "app", "token").isValid());
    }

    // ---------- 备用网盘（蓝奏云 + 提取码） ----------

    @Test
    public void fallback_defaultLanzouWithPassword() {
        KeydroidxUpdateConfig c = newConfig();
        assertEquals("https://wwbbn.lanzouw.com/b01d7bpefi", c.getFallbackUrl());
        assertEquals("6666", c.getFallbackPassword());
    }

    @Test
    public void fallback_customUrlClearsDefaultPassword() {
        // 换成自定义网盘时不能把蓝奏云的提取码误提示给别的网盘
        KeydroidxUpdateConfig c = newConfig()
                .setFallbackUrl("https://example.com/dl");
        assertEquals("https://example.com/dl", c.getFallbackUrl());
        assertEquals("", c.getFallbackPassword());
    }

    @Test
    public void fallback_customUrlWithExplicitPassword() {
        KeydroidxUpdateConfig c = newConfig()
                .setFallbackUrl("https://example.com/dl")
                .setFallbackPassword("1234");
        assertEquals("1234", c.getFallbackPassword());
    }

    // ---------- 平台 /config 的 Version Code ----------

    @Test
    public void platformConfig_higherVersionCode_isUpdateAvailable() {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("update_url", "https://example.com/keydroidx-2.apk");
        vars.put("changelog", "新增变量下发");
        KeydroidxAppConfigClient.AppConfig cfg =
                new KeydroidxAppConfigClient.AppConfig("keydroidx-sample", 2L, vars);

        KeydroidxUpdateResult result = KeydroidxUpdateChecker.buildPlatformResult(cfg, 1L);
        assertEquals(KeydroidxUpdateResult.Status.UPDATE_AVAILABLE, result.status);
        assertNotNull(result.info);
        assertEquals(2L, result.info.versionCode);
        assertEquals("https://example.com/keydroidx-2.apk", result.info.resolveDownloadUrl());
        assertEquals("新增变量下发", result.info.changelog);
        assertEquals(1L, result.currentVersionCode);
        assertTrue(result.info.isNewerThan(1L));
        assertFalse(result.info.isNewerThan(2L));
    }

    @Test
    public void platformConfig_sameOrLowerVersionCode_isUpToDate() {
        KeydroidxAppConfigClient.AppConfig same =
                new KeydroidxAppConfigClient.AppConfig("app", 2L, null);
        assertEquals(KeydroidxUpdateResult.Status.UP_TO_DATE,
                KeydroidxUpdateChecker.buildPlatformResult(same, 2L).status);

        KeydroidxAppConfigClient.AppConfig lower =
                new KeydroidxAppConfigClient.AppConfig("app", 1L, null);
        assertEquals(KeydroidxUpdateResult.Status.UP_TO_DATE,
                KeydroidxUpdateChecker.buildPlatformResult(lower, 2L).status);
    }

    @Test
    public void platformConfig_missingOrInvalidVersionCode_isFailed() {
        KeydroidxUpdateResult missing = KeydroidxUpdateChecker.buildPlatformResult(
                new KeydroidxAppConfigClient.AppConfig("app", null, null), 1L);
        assertEquals(KeydroidxUpdateResult.Status.FAILED, missing.status);
        assertTrue(missing.error.contains("Version Code"));

        KeydroidxUpdateResult zero = KeydroidxUpdateChecker.buildPlatformResult(
                new KeydroidxAppConfigClient.AppConfig("app", 0L, null), 1L);
        assertEquals(KeydroidxUpdateResult.Status.FAILED, zero.status);
    }

    @Test
    public void platformConfig_onlyUpdateUrlIsUsedAsDownloadLink() {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("download_url", "https://example.com/d.apk");
        vars.put("url", "https://example.com/u.apk");
        vars.put("release_url", "https://example.com/release");
        vars.put("update_page", "https://example.com/page");
        KeydroidxAppConfigClient.AppConfig cfg =
                new KeydroidxAppConfigClient.AppConfig("app", 5L, vars);
        KeydroidxUpdateResult result = KeydroidxUpdateChecker.buildPlatformResult(cfg, 1L);
        assertNull(result.info.downloadUrl);
        assertNull(result.info.resolveDownloadUrl());
        assertNull(result.info.htmlUrl);
        assertNull(result.info.changelog);

        Map<String, String> updateUrl = new LinkedHashMap<>();
        updateUrl.put("update_url", "https://example.com/update");
        KeydroidxAppConfigClient.AppConfig cfg2 =
                new KeydroidxAppConfigClient.AppConfig("app", 5L, updateUrl);
        KeydroidxUpdateResult result2 = KeydroidxUpdateChecker.buildPlatformResult(cfg2, 1L);
        assertEquals("https://example.com/update", result2.info.resolveDownloadUrl());
    }

    @Test
    public void currentVersionCodeOverrideWinsWithoutContext() {
        KeydroidxUpdateConfig c = newConfig().setCurrentVersionCode(7L);
        assertEquals(7L, c.resolveCurrentVersionCode(null));
    }

    @Test
    public void checkInterval_firstInstallDueThenFiveDays() {
        long day = 24L * 60L * 60L * 1000L;
        assertTrue("首次安装（无记录）应立即检查", KeydroidxUpdatePrefs.isCheckDue(0L, 1000L));
        assertFalse(KeydroidxUpdatePrefs.isCheckDue(1000L, 1000L + 4L * day));
        assertTrue(KeydroidxUpdatePrefs.isCheckDue(1000L, 1000L + 5L * day));
    }
}
