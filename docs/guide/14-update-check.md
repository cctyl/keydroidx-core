# 14 · 检查更新（平台 Version Code 对比）

> 版本码由自建日志平台 `GET /config?app=...` 下发（字段 `version_code`，整数），
> 与宿主 APK 自身的 `PackageInfo.versionCode` 直接做数值比较，不再解析版本名字符串，也不使用 GitHub。
> 检查失败时，引导用户前往备用网盘手动下载（默认蓝奏云，提取码 `6666`，跳转前弹窗提示）。

## 一、设计定位

作为通用 common 库，检查更新采用 **「无 UI 核心逻辑 + 可选复古弹窗」** 两层设计：

| 层 | 类 | 适用场景 |
|---|---|---|
| 纯逻辑（无 UI） | `KeydroidxUpdateChecker` | 宿主自建更新界面 / 只想拿结果数据 |
| 可选 UI | `KeydroidxUpdateDialog` | 宿主不想自建界面，一行调用完成全流程 |
| 配置读取 | `KeydroidxAppConfigClient`（见 [18 · 应用配置读取](./18-app-config.md)） | 请求 `/config` 并解析 `version_code` 与全部 `variables` |

数据模型与配置对象：

| 类 | 职责 |
|---|---|
| `KeydroidxUpdateConfig` | 检查配置（链式装配）：`(baseUrl, appName, tokenSecret)` 必填，其余有默认值 |
| `KeydroidxUpdateResult` | 检查结果：`UPDATE_AVAILABLE` / `UP_TO_DATE` / `FAILED` 三态 + `currentVersionCode` |
| `KeydroidxUpdateInfo` | 远端最新版本信息（`versionCode`、下载地址、更新说明） |

所在包：`io.github.cctyl.nokia.common.update`（`KeydroidxAppConfigClient` 在 `io.github.cctyl.nokia.common.config`）。

## 二、检查流程

```text
check(context, config, callback)
    │ 当前 Version Code：config.setCurrentVersionCode 覆盖值，否则 PackageInfo.versionCode
    │ 后台单线程池执行
    ▼
GET <baseUrl>/config?app=<appName>   （请求头 Token 为网关动态令牌）
    │ 响应 {"app":"...","version_code":106,"variables":{"update_url":"...","changelog":"..."}}
    ▼
KeydroidxUpdateInfo { versionCode, downloadUrl, htmlUrl, changelog }
    │ 远端 versionCode > 当前 versionCode ?
    ▼
UPDATE_AVAILABLE / UP_TO_DATE ──主线程回调──▶ 宿主
    │
    └─ 任何异常（无网/超时/非 200/解析失败/version_code 缺失）→ FAILED
         宿主引导用户前往 fallbackUrl（默认蓝奏云，先提示提取码再跳转）
```

要点：

- **Version Code 来源**：默认读宿主 `PackageInfo`（API 28+ 用 `longVersionCode`，低版本 `versionCode`）；
  测试或特殊场景可用 `config.setCurrentVersionCode(long)` 覆盖。服务端未配置 `version_code`（`null`）或 ≤0 时返回 `FAILED`。
- **变量约定**（均为可选字符串）：
  - `update_url` → 更新链接（可能是网盘链接，也可能是文件下载直链）；
  - `changelog` / `release_notes` / `update_log` → 更新说明。
- **失败归一**：所有异常统一收敛为 `FAILED`，绝不抛出、绝不崩溃。
- **权限**：宿主需声明 `android.permission.INTERNET`。

### 变量读取与本地默认值（断网兜底）

`KeydroidxAppConfigClient` 断网、超时、非 200 或解析失败时只回调 `(null, error)`，不抛异常。
检查更新本身只消费 `version_code` 与上表的更新变量；业务自用变量必须带本地默认值，
推荐统一用 `fetchWithDefaults`（完整 API 见 [18 · 应用配置读取](./18-app-config.md)）：

```java
Map<String, String> defaults = new HashMap<>();
defaults.put("feature_tip", "默认提示");
defaults.put("update_channel", "stable");

KeydroidxAppConfigClient.fetchWithDefaults(defaults, (config, error) -> {
    // 无论网络是否可用，config 都不为 null：
    // 成功：本地默认值 + 远端变量（远端非空值优先）；失败：纯本地默认值，versionCode=null
    String tip = config.variable("feature_tip", "默认提示");
    String channel = config.variable("update_channel", "stable");
});
```

- 已有 `AppConfig` 时用 `config.variable("名称", "本地默认值")` 读取，远端缺失或为空串自动回退；
  `config.variablesWithDefaults(defaults)` 可拿到合并后的完整变量表。
- 没有版本号（请求失败或 `version_code=null`）时检查更新返回 `FAILED`，不会提示升级：
  自动检查仅记日志、下次启动重试；手动检查弹「检查更新失败」并引导备用网盘。
- 反馈上传 / 安装上报失败同样只返回 `false` 并写日志，不会抛出异常影响宿主。
- 示例 App 主界面有「读取变量（带本地默认值）」按钮，可直接断网点击验证回退行为。

## 三、快速接入

### ① 纯回调（宿主自建 UI）

```java
KeydroidxUpdateConfig config = new KeydroidxUpdateConfig(baseUrl, "myapp", tokenSecret);
KeydroidxUpdateChecker.check(this, config, result -> {
    switch (result.status) {
        case UPDATE_AVAILABLE:
            // result.currentVersionCode / result.info.versionCode
            // result.info.changelog / result.info.resolveDownloadUrl()
            break;
        case UP_TO_DATE:
            break;
        case FAILED:
            // 引导用户前往备用下载地址
            // config.getFallbackUrl() 或 KeydroidxUpdateConfig.DEFAULT_FALLBACK_URL
            break;
    }
});
```

回调保证在主线程派发；内部异常全部吞掉，不会影响宿主正常运行。

### ② 一站式弹窗（推荐，复古风格）

```java
// Activity 里一行调用：检查 → 按结果弹窗 → 跳转
KeydroidxUpdateDialog.checkAndShow(this,
        new KeydroidxUpdateConfig(baseUrl, "myapp", tokenSecret));
```

弹窗行为：

| 结果 | 标题 | 左软键 | 右软键 |
|---|---|---|---|
| 有新版本 | 发现新版本（展示当前/最新版本号 + 更新说明摘要） | 「更新」→ 浏览器打开变量下发的下载地址 | 取消 |
| 已是最新 | 已是最新版本 | 确认 | 关闭 |
| 检查失败 | 检查更新失败 | 「网盘下载」→ 先弹「网盘提取码」提示（默认 `6666`），确认后跳转备用地址 | 取消 |

### ③ 配置项一览

```java
KeydroidxUpdateConfig config = new KeydroidxUpdateConfig(baseUrl, "myapp", tokenSecret)
        .setFallbackUrl(KeydroidxUpdateConfig.DEFAULT_FALLBACK_URL) // 失败备用下载地址（默认蓝奏云）
        .setFallbackPassword(KeydroidxUpdateConfig.DEFAULT_FALLBACK_PASSWORD) // 备用网盘提取码（默认 6666，空串=无需密码）
        .setCurrentVersionCode(1L)       // 不传则自动读宿主 PackageInfo.versionCode
        .setTimeoutMs(10_000);           // 连接/读取超时
```

`baseUrl`、`appName`、`tokenSecret` 与反馈/安装统计共用同一份配置，通常直接取
`KeydroidxFeedback.getConfig()` 的 `baseUrl / appName / tokenSecret`。

### ④ 检查结果对象

```java
public class KeydroidxUpdateResult {
    public enum Status { UPDATE_AVAILABLE, UP_TO_DATE, FAILED }
    public final Status status;
    @Nullable public final KeydroidxUpdateInfo info;
    public final long currentVersionCode;   // 当前宿主 Version Code
    @Nullable public final String error;
}

public class KeydroidxUpdateInfo {
    public final long versionCode;            // 远端最新 Version Code
    public final String downloadUrl;          // 变量 update_url（网盘链接或文件直链）
    public final String htmlUrl;              // 保留兼容字段，始终为 null
    public final String changelog;            // 变量 changelog / release_notes / update_log

    public boolean isNewerThan(long currentVersionCode)
    public String resolveDownloadUrl()        // 返回 downloadUrl；为空时由弹窗回退备用网盘
}
```

### ⑤ 自检后直接弹窗

```java
KeydroidxUpdateChecker.check(context, config, result -> {
    // 业务可先自行处理 result，再决定是否弹窗
    KeydroidxUpdateDialog.showResult(context, result, config);
});
```

## 四、自动检查更新（每 5 天一次 + 进入应用弹窗提醒）

### 1. 涉及类

| 类 | 职责 |
|---|---|
| `KeydroidxAutoUpdateChecker` | 门面：每 5 天节流检查 + 落「待提醒」记录 + 弹窗展示 |
| `KeydroidxUpdatePrefs` | 持久化（SP 文件 `nokia_update_prefs`）：开关、忽略版本码、5 天节流、待提醒记录 |

### 2. 行为规则（全部自动生效，宿主无需关心）

| 层级 | 规则 |
|---|---|
| 检查开关 | `auto_check_enabled` **默认开启**，用户可关（关于页开关卡片 / 宿主自建设置项） |
| 检查节流 | 首次安装立即检查一次，之后 **5 天最多检查一次**；请求失败同样记录尝试时间，5 天内不再重复请求 |
| `/config` 缓存 | `KeydroidxAppConfigClient` 持久化缓存 `/config` 成功结果（含 `version_code` 与全部变量），5 天内检查更新与变量读取共用缓存，不重复请求 |
| 提醒记录 | 发现新版本且未被忽略 → 存 `pending_update`（含 `version_code` / changelog / 下载地址） |
| 弹窗节流 | **一天最多弹一次**——弹出即记当天，无论用户选更新/忽略还是 BACK 关闭 |
| 忽略版本 | 「忽略此版本」= 该 Version Code 永不再提醒，直到出现更大的 Version Code |
| 过期清理 | 待提醒 Version Code ≤ 宿主当前 Version Code 时自动清掉 |

### 3. 接入（宿主两行代码）

```java
// ① Application.attachBaseContext 主进程块（建议延迟数百毫秒以上避开冷启动）：
KeydroidxUpdateConfig updateConfig =
        new KeydroidxUpdateConfig(baseUrl, "myapp", tokenSecret);
KeydroidxAutoUpdateChecker.checkOncePerDay(this, updateConfig, 8000);

// ② 主界面 Activity.onCreate（首帧就绪后延迟约 1.5s，避免与启动期权限弹窗抢焦点）：
KeydroidxAutoUpdateChecker.showPendingUpdateDialog(this, updateConfig);
```

**关于 ② 的两次尝试**：① 的检查在后台延迟 8s + 网络耗时，普遍晚于首帧。
推荐 postDelayed 两次（1.5s 处理「上次检查遗留的待提醒」、15s 处理「本次启动刚完成的检查」），
并用「本次会话已弹过」标志防止重弹——弹窗本身已有 `last_remind_day` 按天节流兜底。

### 4. 弹窗交互（`KeydroidxUpdateReminderDialog`）

与 `KeydroidxOptionsDialog` 同级高度（标题栏 26dp + 固定 96dp 可滚动内容区 + 软键栏 26dp），
更新说明长时在内容区内滚动，不会把软键栏挤出屏幕：

| 按键 | 行为 |
|---|---|
| LSK / CENTER | 「更新」→ 浏览器打开下载地址（无地址回退备用网盘，带提取码提示） |
| RSK | 「忽略此版本」→ 该 Version Code 永不再提醒 |
| UP / DOWN | 滚动更新说明（触屏滑动同样可滚） |
| BACK | 仅关闭（当天不再弹，次日再提醒） |

changelog 展示前会做清洗：去 markdown 标题井号/加粗星号、去空行、超长截断加省略号。

### 5. 宿主设置项（可选）

- **关于页（零成本）**：宿主使用标准 `KeydroidxAboutFragment` 且 `setShowUpdateCheck(true)` 时，
  「检查更新」与「自动检查更新」卡片自动出现；更新检查使用 `KeydroidxFeedback.getConfig()` 的平台配置，
  如需覆盖当前 Version Code 可调 `KeydroidxAboutConfig.setUpdateCurrentVersionCode(long)`；
- **自建设置项**：直接读写 `KeydroidxUpdatePrefs.isAutoCheckEnabled/setAutoCheckEnabled`。

### 6. 宿主注意事项

1. **`attachBaseContext` 阶段 `getApplicationContext()` 返回 null**（Application 尚未回填），
   common 已在内部兼容（回退用传入 context）；宿主不要在该阶段自行调用 `getApplicationContext()`；
2. 平台版本比较不再受 versionName 渠道后缀影响（使用整数 Version Code），无需剥离 flavor 后缀；
3. 宿主需声明 `android.permission.INTERNET`；弹窗不依赖任何通知权限。

### 7. 测试技巧（不污染用户数据）

debug 包可用 `run-as` 直接改 SP：

```bash
# 构造待提醒记录（pending_update 为 JSON：version_code/changelog/download_url）
adb shell run-as <pkg> cp /data/local/tmp/prefs.xml shared_prefs/nokia_update_prefs.xml
```

触发链路日志 tag：`KeydroidxAutoUpdate`（`adb logcat -d -s KeydroidxAutoUpdate:*`）。

## 五、测试

- 单元测试：`keydroidx-common/src/test/.../update/KeydroidxUpdateCheckerTest.java`
  覆盖配置校验、Version Code 比较、变量映射与缺失版本码失败；
  `.../config/KeydroidxAppConfigClientTest.java` 覆盖 `/config` JSON 解析（`version_code` 与 `variables`）
  及变量默认值回退（`variable(name, default)`、`variablesWithDefaults`、`mergeVariables`）。
- 示例 App：主界面「检查更新（复古弹窗）」「检查更新（纯回调 API）」使用
  `KeydroidxFeedback.getConfig()` 的平台配置（网关地址与密钥来自 `local.properties`）实测；
  「读取变量（带本地默认值）」按钮演示断网时回退本地默认值。
