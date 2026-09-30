package io.github.cctyl.nokia.common.ui;

import io.github.cctyl.nokia.common.log.KeydroidxLog;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 诺基亚复古点阵字体管理器（生态唯一实现）。
 * <p>
 * 负责全局字体加载/缓存/分发与字号缩放，是 KeydroidX 生态字体体系的<strong>单一事实源</strong>。
 * 规范见 {@code docs/spec/typography-and-font-spec.md}。
 * <p>
 * 缩放链路：桌面【设置→字体大小】→ {@code font_scale} → 本类 {@link #setFontScale(float)} →
 * {@link #applyToViewTree(android.view.View)} 遍历时乘以 {@code sFontScale}。
 * <b>严禁</b>在 {@code attachBaseContext} 修改 {@code Configuration.fontScale}（双重缩放陷阱）。
 * <p>
 * 本类同时承载原 Launcher 本地 {@code KeydroidxFontManager} 的全部能力（自定义外部字体导入、
 * {@code textSize}、{@code applyFontToViewHierarchy}、{@code FontItem} 等），以便桌面与衍生 App
 * 共用同一份实现，不再有第二套静态缩放字段。
 */
public class KeydroidxFontManager {

    private static final String TAG = "KeydroidxFontManager";

    public static final String FONT_ID_ARK_12PX = "ark_pixel_12px";
    public static final String FONT_ID_FUSION_12PX = "fusion_pixel_12px";
    public static final String FONT_ID_SYSTEM_DEFAULT = "system_default";
    /** 别名：兼容原 Launcher 本地常量名 */
    public static final String FONT_ID_SYSTEM = FONT_ID_SYSTEM_DEFAULT;
    /** 自定义外部字体前缀（fontId = custom_ + 文件名） */
    public static final String FONT_ID_CUSTOM_PREFIX = "custom_";

    private static final String PATH_ARK_12PX = "fonts/ArkPixel-12px.ttf";
    private static final String PATH_FUSION_12PX = "fonts/FusionPixel-12px.ttf";

    private static final ConcurrentHashMap<String, Typeface> sCache = new ConcurrentHashMap<>();
    private static String sCurrentFontId = FONT_ID_ARK_12PX;
    private static float sFontScale = 1.0f;

    /** 外部存储允许降级直读的根（物理路径 fallback 用）。 */
    private static final String ROOT_STORAGE = "/storage/";
    private static final String ROOT_SDCARD = "/sdcard/";
    private static final String ROOT_MNT = "/mnt/";

    /** 字体导入后台单线程：拷贝落盘 + Typeface 解析（大字体数 MB，不占主线程）。 */
    private static final ExecutorService sImportExecutor = Executors.newSingleThreadExecutor();

    // ====================================================================
    // 缩放倍率（生态唯一缩放源）
    // ====================================================================

    public static synchronized void setFontScale(float scale) {
        if (scale > 0.1f && scale < 5.0f) {
            sFontScale = scale;
        }
    }

    public static synchronized float getFontScale() {
        return sFontScale;
    }

    /**
     * 兼容旧 API：与 {@link #setFontScale} 等价。
     * 原 Launcher 本地 KeydroidxFontManager.setUserFontScale 的同义入口，保留以减少迁移面。
     */
    public static void setUserFontScale(float scale) {
        setFontScale(scale);
    }

    // ====================================================================
    // 当前字体 ID
    // ====================================================================

    public static synchronized void setCurrentFontId(String fontId) {
        if (fontId != null) {
            if ("ark_12px".equals(fontId)) fontId = FONT_ID_ARK_12PX;
            else if ("fusion_12px".equals(fontId)) fontId = FONT_ID_FUSION_12PX;
        }
        sCurrentFontId = (fontId != null) ? fontId : FONT_ID_ARK_12PX;
    }

    public static synchronized String getCurrentFontId() {
        return sCurrentFontId;
    }

    // ====================================================================
    // Typeface 加载（内置 + 自定义外部字体）
    // ====================================================================

    public static Typeface getTypeface(Context context) {
        return getTypeface(context, sCurrentFontId);
    }

    public static Typeface getTypeface(Context context, String fontId) {
        if (fontId == null || FONT_ID_SYSTEM_DEFAULT.equals(fontId) || context == null) {
            return Typeface.DEFAULT;
        }
        Typeface cached = sCache.get(fontId);
        if (cached != null) return cached;
        Typeface tf = loadTypeface(context, fontId);
        return tf != null ? tf : Typeface.DEFAULT;
    }

    /**
     * 获取当前全局生效的 Typeface。原 Launcher 本地 getGlobalTypeface，现统一走 {@link #sCurrentFontId}。
     * 注意：系统默认字体返回 {@link Typeface#DEFAULT}（原本地实现返回 null，调用方 Font.java 以
     * 非 null 判定使用全局字体，DEFAULT 与其 fallback 等价，行为一致）。
     */
    public static Typeface getGlobalTypeface(Context context) {
        return getTypeface(context);
    }

    /**
     * 根据 fontId 加载 Typeface（内置 assets 或应用私有目录下的自定义字体文件）。
     * 成功则缓存。失败返回 null（由调用方回退到系统默认）。
     */
    public static Typeface loadTypeface(Context context, String fontId) {
        if (fontId == null || FONT_ID_SYSTEM_DEFAULT.equals(fontId)) return Typeface.DEFAULT;
        Typeface cached = sCache.get(fontId);
        if (cached != null) return cached;

        Typeface tf = null;
        try {
            if (FONT_ID_ARK_12PX.equals(fontId)) {
                tf = Typeface.createFromAsset(context.getAssets(), PATH_ARK_12PX);
            } else if (FONT_ID_FUSION_12PX.equals(fontId)) {
                tf = Typeface.createFromAsset(context.getAssets(), PATH_FUSION_12PX);
            } else if (fontId.startsWith(FONT_ID_CUSTOM_PREFIX)) {
                File fontDir = new File(context.getFilesDir(), "fonts");
                File fontFile = new File(fontDir, fontId.substring(FONT_ID_CUSTOM_PREFIX.length()));
                if (fontFile.exists() && fontFile.canRead()) {
                    tf = Typeface.createFromFile(fontFile);
                }
            }
        } catch (Throwable t) {
            KeydroidxLog.e(TAG, "加载字体失败: " + fontId, t);
        }

        if (tf != null) {
            sCache.put(fontId, tf);
        }
        return tf;
    }

    // ====================================================================
    // 自定义外部字体管理（原 Launcher 本地能力）
    // ====================================================================

    /** 可用字体条目。 */
    public static class FontItem {
        public final String id;
        public final String name;
        public final String description;
        public final boolean isCustom;

        public FontItem(String id, String name, String description, boolean isCustom) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.isCustom = isCustom;
        }
    }

    /** 获取可用字体列表（内置 + 自定义）。 */
    public static List<FontItem> getAvailableFonts(Context context) {
        List<FontItem> list = new ArrayList<>();
        list.add(new FontItem(FONT_ID_ARK_12PX, "方舟像素体 (12px 经典)", "经典 12 点阵像素字体，紧凑精致", false));
        list.add(new FontItem(FONT_ID_FUSION_12PX, "缝合怪像素体 (12px 全字符)", "CJK 全字符无死角覆盖，大字符集推荐", false));
        list.add(new FontItem(FONT_ID_SYSTEM, "系统默认字体", "系统原生无衬线字体 (Roboto / 默认)", false));

        File fontDir = new File(context.getFilesDir(), "fonts");
        if (fontDir.exists() && fontDir.isDirectory()) {
            File[] files = fontDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && (f.getName().endsWith(".ttf") || f.getName().endsWith(".otf"))) {
                        list.add(new FontItem(FONT_ID_CUSTOM_PREFIX + f.getName(), f.getName(),
                                "自定义导入字体文件 (" + (f.length() / 1024) + " KB)", true));
                    }
                }
            }
        }
        return list;
    }

    /**
     * 从 Uri 导入外部字体文件并存入应用私有目录。
     * <p>
     * <b>同步版本</b>：全程在调用线程完成，调用点必须处于 Uri 临时授权有效期内
     * （例如 {@code onActivityResult}）。字体文件可达数 MB，会阻塞调用线程，
     * UI 场景请优先使用 {@link #importFontFromUriAsync(Context, Uri, ImportCallback)}。
     *
     * @return 导入后的 fontId，失败返回 null
     */
    public static String importFontFromUri(Context context, Uri uri) {
        PreparedImport prepared = prepareImport(context, uri);
        if (prepared == null) return null;
        return finishImport(prepared);
    }

    /** 字体导入结果回调（主线程派发，失败时 fontId 为 null）。 */
    public interface ImportCallback {
        void onResult(String fontId);
    }

    /**
     * 异步导入。
     * <p>
     * <b>为什么这样分工：</b>文件选择器返回的 Uri 只授予临时读权限，且仅在
     * {@code onActivityResult} 期间可靠——把「打开输入流」也丢给后台线程，线程真正启动时
     * 授权可能已被系统回收并抛 {@code SecurityException}。因此本方法在<b>调用线程同步</b>
     * 完成取名与 {@code openInputStream}，随后把拷贝落盘 + Typeface 解析（CPU/IO 密集）
     * 交给后台单线程，结果回主线程回调。
     */
    public static void importFontFromUriAsync(Context context, Uri uri, ImportCallback callback) {
        PreparedImport prepared = prepareImport(context, uri);
        if (prepared == null) {
            deliverImportResult(callback, null);
            return;
        }
        try {
            sImportExecutor.execute(() -> deliverImportResult(callback, finishImport(prepared)));
        } catch (Throwable t) {
            // 线程池拒绝（如已关闭）：不能泄漏已打开的输入流
            KeydroidxLog.w(TAG, "字体导入任务提交失败: " + t.getMessage());
            closeQuietly(prepared.in);
            deleteQuietly(prepared.destFile);
            deliverImportResult(callback, null);
        }
    }

    private static void deliverImportResult(final ImportCallback callback, final String fontId) {
        if (callback == null) return;
        new Handler(Looper.getMainLooper()).post(() -> callback.onResult(fontId));
    }

    /** 导入上下文：已解析的文件名 + 目标文件 + 已打开的输入流。 */
    private static final class PreparedImport {
        final String fileName;
        final File destFile;
        final InputStream in;

        PreparedImport(String fileName, File destFile, InputStream in) {
            this.fileName = fileName;
            this.destFile = destFile;
            this.in = in;
        }
    }

    /**
     * 导入第一步（须在 Uri 授权有效期内同步调用）：解析文件名、准备目标文件、打开输入流。
     * 第三方文件管理器（如 ES 文件浏览器）的 Provider 未 exported / 未授权时全程只记 {@code w}：
     * 这是外部环境问题，不是本库缺陷，不允许触发自动上报。
     */
    private static PreparedImport prepareImport(Context context, Uri uri) {
        if (context == null || uri == null) return null;
        InputStream in = null;
        try {
            String fileName = resolveFontFileName(context, uri);
            File fontDir = new File(context.getFilesDir(), "fonts");
            if (!fontDir.exists() && !fontDir.mkdirs() && !fontDir.exists()) {
                KeydroidxLog.w(TAG, "创建字体目录失败: " + fontDir);
            }

            File destFile = new File(fontDir, fileName);
            in = openFontInputStream(context, uri);
            if (in == null) {
                KeydroidxLog.w(TAG, "无法打开字体输入流（第三方文件管理器可能未授权，或文件不可读）: " + uri);
                return null;
            }
            return new PreparedImport(fileName, destFile, in);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "导入字体文件失败: " + uri, t);
            closeQuietly(in);
            return null;
        }
    }

    /** 导入第二步：拷贝落盘 + 解析 Typeface。任何一步失败都会清理半截文件并返回 null。 */
    private static String finishImport(PreparedImport prepared) {
        try (InputStream is = prepared.in;
             OutputStream out = new FileOutputStream(prepared.destFile)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = is.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "字体文件写入失败: " + prepared.fileName, t);
            deleteQuietly(prepared.destFile);
            return null;
        }

        Typeface tf;
        try {
            tf = Typeface.createFromFile(prepared.destFile);
        } catch (Throwable t) {
            // 用户挑了个非字体文件：预期内的降级失败，用 w
            KeydroidxLog.w(TAG, "字体文件解析失败（可能不是合法 .ttf/.otf）: " + prepared.fileName, t);
            tf = null;
        }
        if (tf == null) {
            deleteQuietly(prepared.destFile);
            return null;
        }
        return FONT_ID_CUSTOM_PREFIX + prepared.fileName;
    }

    /** 解析导入文件名：优先 Provider 的 DISPLAY_NAME，失败降级 URI 末段，最后兜底时间戳名。 */
    private static String resolveFontFileName(Context context, Uri uri) {
        String fileName = null;
        // 1. 第三方 Provider（如 ES 文件浏览器）可能未 exported 或未授权 query，会抛
        //    SecurityException，必须独立防御，不可中断后续导入。
        try {
            Cursor cursor = context.getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (nameIndex >= 0) {
                            fileName = cursor.getString(nameIndex);
                        }
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "从 Provider 查询字体文件名失败（可降级）: " + t.getMessage());
        }

        // 2. 降级：取 URI 末段（getLastPathSegment 返回的已是解码后的片段，切勿再 Uri.decode，
        //    否则文件名里字面存在的 %xx 会被二次解码成错误字符）
        if (fileName == null || fileName.trim().isEmpty()) {
            String lastSeg = uri.getLastPathSegment();
            if (lastSeg != null && !lastSeg.trim().isEmpty()) {
                fileName = lastSeg;
            }
        }
        if (fileName == null || fileName.trim().isEmpty()) {
            fileName = "font_" + System.currentTimeMillis() + ".ttf";
        }

        // 净化外部 Provider 提供的 DISPLAY_NAME：先取最后一段路径，再剔除 ".."，
        // 否则形如 "../../databases/x" 的名字会越出 fonts 目录（路径穿越/覆盖任意文件）。
        int sepIdx = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        if (sepIdx >= 0) {
            fileName = fileName.substring(sepIdx + 1);
        }
        fileName = fileName.replace("..", "").trim();
        if (fileName.isEmpty()) {
            fileName = "font_" + System.currentTimeMillis() + ".ttf";
        }

        // 3. 后缀规范化：getAvailableFonts 只列 .ttf/.otf，缺后缀的文件会「导入成功却永远看不到」
        String lower = fileName.toLowerCase(Locale.US);
        if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) {
            fileName = fileName + ".ttf";
        }
        return fileName;
    }

    /**
     * 打开字体输入流：优先走 ContentResolver（尊重 Provider 授权模型）；
     * 失败且 URI 内部含物理路径时降级直读。
     */
    private static InputStream openFontInputStream(Context context, Uri uri) {
        try {
            InputStream in = context.getContentResolver().openInputStream(uri);
            if (in != null) return in;
            KeydroidxLog.w(TAG, "openInputStream 返回 null，尝试本地物理路径降级: " + uri);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "openInputStream 失败，尝试本地物理路径降级: " + t.getMessage());
        }
        return openFromRawPath(uri);
    }

    /**
     * 物理路径降级读：仅当 URI 路径段落在外部存储根之下、且当前进程确实可读时生效。
     * <p>
     * 这是「尽力而为」的兜底，用于旧机型上第三方文件管理器给出
     * {@code content://<pkg>.files/storage/...} 这类「假 content、真路径」URI 的场景
     * （其 Provider 未 exported，任何授权都取不到流）。API 29+ 分区存储下对非本应用目录
     * 基本无效，会被可读性与规范化校验拦下，不会误读。
     */
    private static InputStream openFromRawPath(Uri uri) {
        try {
            String path = uri.getPath();
            if (path == null) return null;

            int idx = path.indexOf(ROOT_STORAGE);
            if (idx < 0) idx = path.indexOf(ROOT_SDCARD);
            if (idx < 0) idx = path.indexOf(ROOT_MNT);
            if (idx < 0) return null;

            File raw = new File(path.substring(idx));
            if (!raw.exists() || !raw.canRead()) {
                KeydroidxLog.w(TAG, "物理路径降级不可读: " + raw.getPath());
                return null;
            }

            // 规范化后必须仍落在允许的根之下，防止外部 Provider 用 ".." 穿越到其他目录
            String canonical = raw.getCanonicalPath();
            if (!canonical.startsWith(ROOT_STORAGE)
                    && !canonical.startsWith(ROOT_MNT)
                    && !canonical.startsWith(ROOT_SDCARD)) {
                KeydroidxLog.w(TAG, "物理路径降级越界，已拒绝: " + canonical);
                return null;
            }
            return new FileInputStream(raw);
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "物理路径降级读取失败: " + t.getMessage());
            return null;
        }
    }

    /** 资源清理路径只记 w，避免刷屏淹没真实崩溃。 */
    private static void closeQuietly(InputStream in) {
        if (in == null) return;
        try {
            in.close();
        } catch (Throwable t) {
            KeydroidxLog.w(TAG, "关闭字体输入流失败: " + t.getMessage());
        }
    }

    private static void deleteQuietly(File file) {
        if (file == null || !file.exists()) return;
        if (!file.delete()) {
            KeydroidxLog.w(TAG, "清理字体残留文件失败: " + file.getName());
        }
    }

    /** 删除自定义字体。 */
    public static boolean deleteCustomFont(Context context, String fontId) {
        if (context == null || fontId == null || !fontId.startsWith(FONT_ID_CUSTOM_PREFIX)) {
            return false;
        }
        File fontDir = new File(context.getFilesDir(), "fonts");
        File fontFile = new File(fontDir, fontId.substring(FONT_ID_CUSTOM_PREFIX.length()));
        boolean ok = fontFile.delete();
        if (ok) {
            sCache.remove(fontId);
        }
        return ok;
    }

    /** 清除内存缓存，触发重新加载。 */
    public static void invalidate() {
        sCache.clear();
    }

    // ====================================================================
    // View 树应用：字体 + 字号缩放（统一入口）
    // ====================================================================

    private static final int TAG_HIERARCHY_WATCHER_ATTACHED = 0x7f099998;

    /**
     * 遍历并应用字体和字号缩放，默认开启自动监听（自动劫持后续动态 addView）。
     * 这是生态统一的 View 树应用入口：既换点阵字体，又乘以 {@code sFontScale} 缩放字号。
     */
    public static void applyToViewTree(View root) {
        applyToViewTree(root, true);
    }

    public static void applyToViewTree(View root, boolean autoAttachWatcher) {
        if (root == null) return;
        Typeface tf = getTypeface(root.getContext());
        applyTypefaceRecursively(root, tf, sFontScale, autoAttachWatcher);
    }

    /**
     * 全局动态监听：为指定 ViewGroup 树挂载 OnHierarchyChangeListener，
     * 后续动态 addView / inflate 的子节点在挂载瞬间自动应用字体与缩放。
     */
    public static void attachAutoHierarchyWatcher(View root) {
        if (root == null) return;
        Typeface tf = getTypeface(root.getContext());
        attachHierarchyWatcherRecursively(root, tf);
    }

    /**
     * 兼容旧 API：与 {@link #applyToViewTree(View)} 等价。
     * 原 Launcher 本地 applyFontToViewHierarchy 仅替换 Typeface 不缩字号（导致缩放不一致的 bug 源），
     * 现统一收口为"换字体 + 乘 sFontScale 缩字号"，与 Music/common Fragment 走同一套逻辑。
     */
    public static void applyFontToViewHierarchy(View root) {
        applyToViewTree(root);
    }

    /**
     * 兼容旧 API：以指定 Typeface 应用（含字号缩放）。
     */
    public static void applyFontToViewHierarchy(View root, Typeface tf) {
        if (root == null) return;
        applyTypefaceRecursively(root, tf != null ? tf : getTypeface(root.getContext()),
                sFontScale, true);
    }

    private static final int TAG_ORIGINAL_TEXT_SIZE = 0x7f099999;

    /**
     * 以 SP 为单位设置设计字号，按当前字体倍率缩放并应用。
     */
    public static void setTextSize(TextView tv, float spSize) {
        setTextSize(tv, TypedValue.COMPLEX_UNIT_SP, spSize);
    }

    /**
     * 从 dimens 资源读取尺寸并作为设计字号应用。
     * @param dimenResId 尺寸资源 ID（如 R.dimen.keydroidx_font_body）
     */
    public static void setTextSizeResource(TextView tv, int dimenResId) {
        if (tv == null || tv.getResources() == null) return;
        float designPx = tv.getResources().getDimension(dimenResId);
        setTextSize(tv, TypedValue.COMPLEX_UNIT_PX, designPx);
    }

    /**
     * 以「未缩放的设计字号」设置文字大小，按当前桌面缩放基准立即生效。
     * 实际字号 = 设计字号 × sFontScale，设计值只记录一次、可重复应用不漂移。
     */
    public static void setTextSize(TextView tv, int unit, float size) {
        if (tv == null) return;
        float designPx;
        switch (unit) {
            case TypedValue.COMPLEX_UNIT_SP:
            case TypedValue.COMPLEX_UNIT_DIP:
                designPx = TypedValue.applyDimension(
                        unit, size, tv.getResources().getDisplayMetrics());
                break;
            default:
                designPx = size;
                break;
        }
        tv.setTag(TAG_ORIGINAL_TEXT_SIZE, designPx);
        applyScaledTextSize(tv);
    }

    /**
     * 兼容旧 API：以 dp 为单位设置设计字号，并同步应用全局点阵字体。
     * 原 Launcher 本地 textSize(TextView, float dpValue) 的同义入口：
     * 内部走 {@link #setTextSize(TextView, int, float)} 以 DIP 单位计算设计 px，
     * 再乘以统一 {@code sFontScale}，结果与原实现（dp × density × userFontScale）一致。
     * 同时为该 TextView 应用当前全局字体（带 MaterialIcons 保护），避免动态创建的文字漏字体。
     */
    public static void textSize(TextView tv, float dpValue) {
        if (tv == null) return;
        setTextSize(tv, TypedValue.COMPLEX_UNIT_DIP, dpValue);
        applyTypefaceToSingleView(tv);
    }

    /** 按已记录的设计字号 × 当前缩放应用实际字号（无记录则以当前字号为设计值） */
    private static void applyScaledTextSize(TextView tv) {
        Object tag = tv.getTag(TAG_ORIGINAL_TEXT_SIZE);
        float designPx;
        if (tag instanceof Float) {
            designPx = (Float) tag;
        } else {
            designPx = tv.getTextSize(); // 首次遇到：XML 在缩放前填充，当前值即设计值
            tv.setTag(TAG_ORIGINAL_TEXT_SIZE, designPx);
        }
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, designPx * sFontScale);
    }

    /** 对单个 TextView 应用全局字体（含 MaterialIcons 保护），不递归、不挂监听。 */
    private static void applyTypefaceToSingleView(TextView tv) {
        if (tv == null) return;
        Typeface curTf = tv.getTypeface();
        Typeface iconTf = KeydroidxIcons.getTypeface(tv.getContext());
        if (curTf != null && iconTf != null && curTf.equals(iconTf)) {
            return;
        }
        Typeface tf = getTypeface(tv.getContext());
        tv.setTypeface(tf != null ? tf : Typeface.DEFAULT);
    }

    private static void applyTypefaceRecursively(View view, Typeface tf, float scale, boolean autoAttachWatcher) {
        if (view == null) return;
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            // 保护 Material Icons 字体：当前 TextView 用的是 MaterialIcons 则跳过
            Typeface current = tv.getTypeface();
            Typeface iconTf = KeydroidxIcons.getTypeface(tv.getContext());
            if (current != null && iconTf != null && current.equals(iconTf)) {
                return;
            }
            tv.setTypeface(tf);
            applyScaledTextSize(tv);
        } else if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            if (autoAttachWatcher) {
                attachHierarchyWatcherInternal(vg, tf);
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyTypefaceRecursively(vg.getChildAt(i), tf, scale, autoAttachWatcher);
            }
        }
    }

    private static void attachHierarchyWatcherRecursively(View view, Typeface tf) {
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            attachHierarchyWatcherInternal(vg, tf);
            for (int i = 0; i < vg.getChildCount(); i++) {
                attachHierarchyWatcherRecursively(vg.getChildAt(i), tf);
            }
        }
    }

    private static void attachHierarchyWatcherInternal(ViewGroup vg, Typeface tf) {
        if (vg == null) return;
        Object tag = vg.getTag(TAG_HIERARCHY_WATCHER_ATTACHED);
        if (Boolean.TRUE.equals(tag)) {
            return;
        }
        vg.setTag(TAG_HIERARCHY_WATCHER_ATTACHED, Boolean.TRUE);

        vg.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {
                if (child != null) {
                    applyTypefaceRecursively(child, tf, sFontScale, true);
                }
            }

            @Override
            public void onChildViewRemoved(View parent, View child) {
            }
        });
    }
}
