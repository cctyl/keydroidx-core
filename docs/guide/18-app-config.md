# 18 · 应用配置读取（Version Code 与下发变量）

> 平台通过同一个接口 `GET <baseUrl>/config?app=<appName>` 下发 **Version Code** 与 **全部字符串变量**，
> 客户端只需要这一个接口，无需再分别请求版本号和变量。
> SDK 封装在 `KeydroidxAppConfigClient`，与反馈、安装统计、检查更新共用同一份服务根地址与网关动态 Token 密钥。

## 一、核心类

| 类 / 方法 | 职责 |
|---|---|
| `KeydroidxAppConfigClient` | 读取 `/config` 的门面：`fetch` / `fetchWithDefaults` / `fetchSync` / `parse` / `resolveConfigUrl` |
| `KeydroidxAppConfigClient.AppConfig` | 一次读取的结果：`app`、`versionCode`、`variables` 及带默认值的读取方法 |
| `KeydroidxAppConfigClient.Callback` | 异步回调 `onResult(AppConfig config, String error)` |

所在包：`io.github.cctyl.nokia.common.config`。

## 二、接口与返回

请求地址：`GET <baseUrl>/config?app=<urlencoded appName>`

- `baseUrl`：与反馈/安装共用，可带网关前缀（如 `https://host/api/prefix`），不要带 `/config`；
- 请求头 `Token`：SDK 内部自动生成动态令牌，宿主无需参与；
- 响应带 `Cache-Control: no-store`，不占用 `/upload`、`/install` 的限流配额。

```json
{
  "app": "keydroidx",
  "version_code": 106,
  "variables": {
    "update_url": "https://download.example.com/keydroidx-106.apk",
    "changelog": "修复若干问题",
    "feature_tip": "新版本支持导入"
  }
}
```

| 字段 | 说明 |
|---|---|
| `app` | 应用标识 |
| `version_code` | 当前配置的 Version Code（正整数，对应 Android `versionCode`）；登记了应用但尚未配置时为 `null` |
| `variables` | 全部字符串变量；没有变量时为 `{}`；键名大小写敏感，服务端不解释含义 |

状态码：缺少或错误的 `app` 返回 400；未登记应用返回 404；其它非 200 一律按请求失败处理。
`version_code` 与 `variables` 在同一次请求中返回，服务端不做版本大小比较；是否提示更新由客户端判断。
请求频率由 SDK 统一节流：首次安装请求一次，成功结果持久化缓存 5 天（检查更新与变量读取共用同一份缓存），
5 天内不再请求；请求失败同样节流 5 天。

## 三、初始化与配置

`KeydroidxAppConfigClient.fetch` / `fetchWithDefaults` 直接复用 `KeydroidxFeedback.init(...)` 注册的配置
（`baseUrl`、`appName`、`tokenSecret`），因此只需在 `Application.onCreate` 初始化一次反馈配置。
使用前需按 [11 · 反馈上报](./11-feedback.md) 从 `TokenProvider.java.example` 复制生成
`TokenProvider.java`（真实实现不入库）：

```properties
# local.properties（不进 Git；换环境只改这里）
FEEDBACK_URL=https://your.server.com/api/prefix
FEEDBACK_TOKEN_SECRET=<网关动态 Token 密钥>
```

```java
KeydroidxFeedback.init(new KeydroidxFeedbackConfig(
        BuildConfig.FEEDBACK_URL,
        BuildConfig.FEEDBACK_TOKEN_SECRET,
        "myapp",
        BuildConfig.VERSION_NAME,
        null));
```

> 网关密钥与地址的完整注入方式见 [11 · 反馈上报](./11-feedback.md)。
> 宿主需声明 `android.permission.INTERNET`。

## 四、读取变量（推荐做法：必须带本地默认值）

### 1. `fetchWithDefaults`（推荐，断网也安全）

业务变量一律提供本地默认值。使用 `fetchWithDefaults` 时，**无论网络是否可用，回调中的 `config` 都不为 null**：

```java
Map<String, String> defaults = new HashMap<>();
defaults.put("feature_tip", "默认提示");
defaults.put("update_channel", "stable");
defaults.put("update_url", "https://example.com/fallback.apk");

KeydroidxAppConfigClient.fetchWithDefaults(defaults, new KeydroidxAppConfigClient.Callback() {
    @Override
    public void onResult(KeydroidxAppConfigClient.AppConfig config, String error) {
        // 成功：config.versionCode 为远端版本码；变量为「本地默认值 + 远端变量」（远端非空值优先）
        // 失败（无网/超时/非 200/解析错误/未配置）：config.versionCode == null，
        //      config.variables 为本地默认值，error 为错误描述（只用于日志或提示，不影响使用）
        String tip = config.variable("feature_tip", "默认提示");
        String channel = config.variable("update_channel", "stable");

        if (config.versionCode != null) {
            // 只有拿到版本号时才能比较是否需要更新，见 [14 · 检查更新](./14-update-check.md)
        }
    }
});
```

| 场景 | `config` | `versionCode` | `variables` | `error` |
|---|---|---|---|---|
| 请求成功 | 非 null | 远端值或 `null`（未配置） | 本地默认值 + 远端非空变量 | `null` |
| 断网 / 超时 / 非 200 / 解析失败 | 非 null | `null` | 本地默认值 | 错误描述 |
| 反馈配置无效（未 `init` 或缺少地址/密钥） | 非 null | `null` | 本地默认值 | 错误描述 |

### 2. 读取单个变量（带默认值）

| 方法 | 行为 |
|---|---|
| `config.variable("name", "默认值")` | 远端存在且非空时返回远端值，缺失或为空串时返回默认值 |
| `config.variable("name")` | 远端不存在时返回 `null`（不推荐用于业务配置） |
| `config.variablesWithDefaults(defaults)` | 返回合并后的只读变量表：远端非空值优先，缺失项用默认值补全 |

```java
String tip = config.variable("feature_tip", "默认提示");
Map<String, String> all = config.variablesWithDefaults(defaults);
```

### 3. `fetch`（无默认值重载）

```java
KeydroidxAppConfigClient.fetch(new KeydroidxAppConfigClient.Callback() {
    @Override
    public void onResult(KeydroidxAppConfigClient.AppConfig config, String error) {
        if (config == null) {
            // 失败：error 为原因；需自行回退到本地默认值
            return;
        }
        // 成功：仍建议用 config.variable(name, defaultValue) 读取业务变量
    }
});
```

### 4. `fetchSync`（同步，禁止主线程调用）

```java
// 只能在后台线程调用；失败会抛出异常，调用方需 catch 并回退默认值
try {
    KeydroidxAppConfigClient.AppConfig cfg = KeydroidxAppConfigClient.fetchSync(
            baseUrl, "myapp", tokenSecret, 10_000);
} catch (Throwable t) {
    // 使用本地默认值
}
```

## 五、失败与降级约定

- **绝不抛异常**：`fetch` / `fetchWithDefaults` 的所有网络异常、超时、非 200、JSON 解析错误都被收敛到回调，
  不会崩溃、不会阻塞启动（异步在后台单线程池执行，回调回到主线程）。
- **没有版本号就不检查更新**：`version_code` 为 `null` 或请求失败时，检查更新结果为 `FAILED`，
  不会误提示升级；自动检查只记日志、下次启动重试，手动检查弹「检查更新失败」并引导备用网盘。
- **没有变量就用本地默认值**：业务代码必须通过 `fetchWithDefaults` 或 `variable(name, defaultValue)` 取值；
  远端缺失、值为空串或断网时自动使用本地默认值，保证应用可正常运行。
- **超时**：`fetch` / `fetchWithDefaults` 默认连接超时 10 秒、读取超时 10 秒；`fetchSync` 可传入自定义连接超时。
- 日志 tag：`KeydroidxAppConfigClient`（失败为 `w` 级别，只影响日志，不触发崩溃上报）。

## 六、与检查更新的关系

[14 · 检查更新](./14-update-check.md) 内部使用同一个 `/config` 接口读取 `version_code`，并从 `variables` 读取可选约定变量：

| 变量名（任一命中，空值忽略） | 用途 |
|---|---|
| `update_url` | 更新链接（可能是网盘链接或文件下载直链） |
| `changelog` / `release_notes` / `update_log` | 更新说明 |

没有 `version_code` 时检查更新返回 `FAILED`；没有这些变量时自动回退到备用网盘地址，不报错。

## 七、示例验证

示例 App（`sample`）主界面提供「读取变量（带本地默认值）」按钮：
- 联网时展示远端 `versionCode` 与合并后的变量；
- 断网/超时/服务端不可用时展示本地默认值，并提示请求失败原因，页面不崩溃。

## 八、相关文档

- [11 · 反馈上报与日志](./11-feedback.md)（`baseUrl` / 网关 Token 密钥注入）
- [12 · 安装统计上报](./12-install-stats.md)
- [14 · 检查更新](./14-update-check.md)
- 服务端协议：`log_upload/docs/CLIENT_API.md`
