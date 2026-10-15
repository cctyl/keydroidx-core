package io.github.cctyl.nokia.common.permission;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

public class KeydroidxPermissionManagerTest {

    @Test
    public void testPermissionConstants() {
        assertEquals("com.unisoc.permission.CTA_QUERY_ALL_PACKAGES", KeydroidxPermissionManager.PERMISSION_CTA_QUERY_ALL_PACKAGES);
        assertEquals("android.permission.GET_INSTALLED_APPS", KeydroidxPermissionManager.PERMISSION_GET_INSTALLED_APPS);
    }

    /**
     * 弹窗可用性探测的类型判定：只有超类链上出现 {@code android.view.WindowManagerImpl}
     * 才算兼容（崩溃报告 107 的对症逻辑）。此处覆盖 null、普通类与多级继承链的判否分支。
     */
    @Test
    public void testIsWindowManagerImplTypeRejectsNonImpl() {
        assertFalse(KeydroidxPermissionManager.isWindowManagerImplType(null));
        assertFalse(KeydroidxPermissionManager.isWindowManagerImplType(String.class));
        assertFalse(KeydroidxPermissionManager.isWindowManagerImplType(Sub.class));
        assertFalse(KeydroidxPermissionManager.isWindowManagerImplType(SubSub.class));
    }

    private static class Base {
    }

    private static class Sub extends Base {
    }

    private static class SubSub extends Sub {
    }
}
