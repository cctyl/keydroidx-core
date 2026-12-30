package io.github.cctyl.nokia.common.config;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KeydroidxAppConfigClientTest {

    @Test
    public void parse_versionCodeAndVariables() {
        String json = "{"
                + "\"app\":\"keydroidx-sample\","
                + "\"version_code\":2,"
                + "\"variables\":{\"update_url\":\"https://example.com/app.apk\",\"tip\":\"hello\"}"
                + "}";
        KeydroidxAppConfigClient.AppConfig cfg = KeydroidxAppConfigClient.parse(json);
        assertEquals("keydroidx-sample", cfg.app);
        assertEquals(Long.valueOf(2L), cfg.versionCode);
        Map<String, String> vars = cfg.variables;
        assertEquals(2, vars.size());
        assertEquals("https://example.com/app.apk", cfg.variable("update_url"));
        assertEquals("hello", cfg.variable("tip"));
    }

    @Test
    public void parse_largeVersionCodeUsesLong() {
        String json = "{\"app\":\"demo\",\"version_code\":2100000000,\"variables\":{}}";
        KeydroidxAppConfigClient.AppConfig cfg = KeydroidxAppConfigClient.parse(json);
        assertEquals(Long.valueOf(2100000000L), cfg.versionCode);
    }

    @Test
    public void parse_nullVersionCodeAndEmptyVariables() {
        String json = "{\"app\":\"demo\",\"version_code\":null,\"variables\":{}}";
        KeydroidxAppConfigClient.AppConfig cfg = KeydroidxAppConfigClient.parse(json);
        assertEquals("demo", cfg.app);
        assertNull(cfg.versionCode);
        assertTrue(cfg.variables.isEmpty());
    }

    @Test
    public void parse_missingVersionCodeIsNull() {
        KeydroidxAppConfigClient.AppConfig cfg =
                KeydroidxAppConfigClient.parse("{\"app\":\"demo\",\"variables\":{}}");
        assertNull(cfg.versionCode);
    }

    @Test
    public void resolveConfigUrl_joinsBaseAndEncodesApp() {
        assertEquals("http://w/api/prefix/config?app=keydroidx-sample",
                KeydroidxAppConfigClient.resolveConfigUrl("http://w/api/prefix/", "keydroidx-sample"));
        assertEquals("http://w/api/prefix/config?app=a+b",
                KeydroidxAppConfigClient.resolveConfigUrl("http://w/api/prefix", "a b"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void parse_invalidJsonThrows() {
        KeydroidxAppConfigClient.parse("not json");
    }

    @Test
    public void variable_fallsBackToDefaultWhenMissingOrEmpty() {
        Map<String, String> vars = new HashMap<>();
        vars.put("feature_tip", "remote tip");
        vars.put("empty_value", "");
        KeydroidxAppConfigClient.AppConfig cfg =
                new KeydroidxAppConfigClient.AppConfig("demo", 1L, vars);

        assertEquals("remote tip", cfg.variable("feature_tip", "local tip"));
        assertEquals("local tip", cfg.variable("empty_value", "local tip"));
        assertEquals("local tip", cfg.variable("not_configured", "local tip"));
        assertNull(cfg.variable("not_configured"));
    }

    @Test
    public void variablesWithDefaults_remoteNonEmptyWins() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("feature_tip", "local tip");
        defaults.put("update_channel", "stable");
        defaults.put("empty_value", "local empty fallback");
        Map<String, String> remote = new HashMap<>();
        remote.put("feature_tip", "remote tip");
        remote.put("empty_value", "");

        KeydroidxAppConfigClient.AppConfig cfg =
                new KeydroidxAppConfigClient.AppConfig("demo", null, remote);
        Map<String, String> merged = cfg.variablesWithDefaults(defaults);

        assertEquals("remote tip", merged.get("feature_tip"));
        assertEquals("stable", merged.get("update_channel"));
        assertEquals("local empty fallback", merged.get("empty_value"));
        assertEquals(3, merged.size());
    }

    @Test
    public void mergeVariables_nullSafe() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("k", "v");
        Map<String, String> merged = KeydroidxAppConfigClient.mergeVariables(defaults, null);
        assertEquals("v", merged.get("k"));
        assertTrue(KeydroidxAppConfigClient.mergeVariables(null, null).isEmpty());
    }

    @Test(expected = IllegalArgumentException.class)
    public void parse_invalidVersionCodeThrows() {
        KeydroidxAppConfigClient.parse("{\"app\":\"demo\",\"version_code\":\"abc\"}");
    }
}
