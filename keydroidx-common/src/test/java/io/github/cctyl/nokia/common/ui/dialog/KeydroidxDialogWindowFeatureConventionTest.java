package io.github.cctyl.nokia.common.ui.dialog;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 防回归扫描：{@code requestWindowFeature} 的调用时序约定（崩溃报告 128 的根因）。
 *
 * <p>背景：2026-10-07 的改动让弹窗 {@code show()} 在 {@code super.show()} 之前调用
 * {@code KeydroidxDialogFocus.forceNonTouchMode}，其内部 {@code getDecorView()} 会提前
 * installDecor；此后再在 {@code onCreate} 中调 {@code requestWindowFeature} 就会抛
 * {@code AndroidRuntimeException: requestFeature() must be called before adding content}，
 * 而权限弹窗在桌面（HOME）启动自检时触发，曾导致 Android 4.4 设备启动即崩溃循环。</p>
 *
 * <p>约定（唯一合法写法）：{@code requestWindowFeature} 只能在 {@code Dialog} 子类的
 * <b>构造函数</b>中调用（{@code super(context, theme)} 之后立即调用），即必须出现在
 * {@code onCreate} / {@code show} 方法定义之前。</p>
 *
 * <p>纯 JVM 单测无法实例化 Dialog 验证行为，故以源码扫描方式守住该约定：
 * 扫描本模块全部 {@code extends Dialog} 的源文件，任何 {@code requestWindowFeature}
 * 出现在 {@code onCreate}/{@code show} 定义之后即判定违规。</p>
 */
public class KeydroidxDialogWindowFeatureConventionTest {

    /** 扫描范围：本模块主源码集（单测默认工作目录为模块根目录）。 */
    private static final String[] SOURCE_ROOT_CANDIDATES = {
            "src/main/java",
            "keydroidx-common/src/main/java",
    };

    @Test
    public void requestWindowFeatureMustBeCalledInConstructorOnly() throws IOException {
        Path sourceRoot = resolveSourceRoot();
        if (sourceRoot == null) {
            fail("未找到 keydroidx-common 主源码集（工作目录=" + System.getProperty("user.dir")
                    + "），请修正测试的源码定位逻辑而不是删除本测试");
        }
        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(sourceRoot)) {
            paths.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                // 调用位置与定义位置统一在「去行注释」的文本上查找，
                // 避免 Javadoc/说明里的方法签名或关键字造成误判
                String content = stripLineComments(readFile(p));
                // 只审 Dialog 子类；DialogFragment 的窗口在 onCreateDialog 中全新构造，不在此列
                if (!content.contains("extends Dialog")) {
                    return;
                }
                int onCreateIdx = content.indexOf("void onCreate(");
                int showIdx = content.indexOf("void show(");
                int limit = firstPositive(onCreateIdx, showIdx);
                int from = 0;
                while (true) {
                    int idx = content.indexOf("requestWindowFeature", from);
                    if (idx < 0) {
                        break;
                    }
                    if (limit >= 0 && idx > limit) {
                        violations.add(sourceRoot.relativize(p)
                                + ": requestWindowFeature 出现在 onCreate/show 定义之后"
                                + "（必须在构造函数中调用，见崩溃报告 128）");
                        break;
                    }
                    from = idx + 1;
                }
            });
        }
        assertTrue("requestWindowFeature 时序违规：\n" + join(violations), violations.isEmpty());
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String item : items) {
            sb.append("  - ").append(item).append('\n');
        }
        return sb.toString();
    }

    /** 去掉行注释，避免 Javadoc/说明文字里的方法签名或关键字被误当定义点/调用点。 */
    private static String stripLineComments(String content) {
        StringBuilder sb = new StringBuilder(content.length());
        for (String line : content.split("\n", -1)) {
            int comment = line.indexOf("//");
            sb.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return sb.toString();
    }

    private static int firstPositive(int a, int b) {
        if (a >= 0 && b >= 0) {
            return Math.min(a, b);
        }
        return a >= 0 ? a : b;
    }

    private static Path resolveSourceRoot() {
        File workDir = new File(System.getProperty("user.dir"));
        for (String candidate : SOURCE_ROOT_CANDIDATES) {
            Path p = new File(workDir, candidate).toPath();
            if (Files.isDirectory(p)) {
                return p;
            }
        }
        return null;
    }

    private static String readFile(Path path) {
        try {
            return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            fail("读取源文件失败: " + path + " - " + e.getMessage());
            return "";
        }
    }
}
