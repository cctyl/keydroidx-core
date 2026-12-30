# 12 · 安装统计上报（POST /install）

> 首次安装 + 版本升级时自动上报一次设备信息，服务端按 `(app, device_id)` 去重。
> 与 [11 · 反馈上报](./11-feedback.md) 共用同一台服务器、同一份配置与网关鉴权方式、
> 同一个 `KeydroidxFeedbackConfig`，仅接口路径与请求体不同。

## 一、协议速览

| 项 | 反馈上报 `/upload` | 安装统计 `/install` |
|---|---|---|
| Body | zip 二进制（`application/octet-stream`） | JSON（`application/json`） |
| 设备信息位置 | 请求头 `X-Meta`（由 SDK 组装） | Body JSON |
| 鉴权 | 网关动态 `Token` 头（由 SDK 内部生成） | **完全相同** |
| 重试 | 禁止自动重试（UI 提示用户手动） | 最多 1 次（间隔约 1 秒），失败静默 |
| 去重 | 无 | 客户端按 `(device_id, version)` 跳过 + 服务端按 `(app, device_id)` 去重 |

服务端只强制五个身份字段（`app`、`app_version`、`device_id`、`system_name`、`system_version`），
其余顶层字段任意 JSON 原样留存；`device_brand`、`device_model` 可选，提供时用于统计页。
服务端按 `(app, device_id)` 去重：**首次上报计为一次安装**；同一设备再次上报
（例如升级）不重复计安装数，但会把该设备的**版本等字段更新为最新**。
版本分布即按「设备最新一次上报的版本」统计。详细协议见 `log_upload/docs/CLIENT_API.md`。

## 二、核心类

| 类 | 职责 | 所在包 |
|---|---|---|
| `KeydroidxFeedbackConfig` | 全局配置（持有 `baseUrl` 与网关 `tokenSecret`，SDK 自动拼出 `/upload`、`/install`） | `io.github.cctyl.nokia.common.feedback` |
| `KeydroidxInstall` | 门面：`reportOnce(context)` 自动幂等上报 | 同上 |
| `InstallUploader` | 协议实现：JSON 组装、HTTP POST（复用 `FeedbackUploader` 的鉴权实现） | 同上 |
| `DeviceInfoCollector` | 设备信息采集与设备标识读取（与反馈上报共用） | 同上 |

`InstallUploader` 不重复实现鉴权，直接复用 `FeedbackUploader` 内部方法与实现，
**确保两端始终一致**。

## 三、快速接入（两步）

### ① `local.properties` 配置服务根地址与网关密钥（该文件不进 Git）

```properties
FEEDBACK_URL=https://your.server.com/api/prefix
FEEDBACK_TOKEN_SECRET=<网关服务配置里的动态 Token 密钥>
```

> 与反馈上报共用同一份配置，只配一个根地址 `FEEDBACK_URL`（可带网关前缀）。SDK 内部
> 通过 `KeydroidxFeedbackConfig.resolveInstallUrl()` 自动拼出 `baseUrl + /install`，
> 无需、也不允许单独配置安装统计地址。换环境时只改这两个值。
>
> `TokenProvider.java` 同样需按 [11 · 反馈上报](./11-feedback.md) 从
> `TokenProvider.java.example` 模板复制生成，真实实现不入库。

### ② 宿主 `build.gradle` 注入 BuildConfig

```groovy
def localProps = new Properties()
def f = rootProject.file("local.properties")
if (f.exists()) localProps.load(new FileInputStream(f))

android {
    defaultConfig {
        buildConfigField "String", "FEEDBACK_URL",
            "\"${localProps.getProperty('FEEDBACK_URL', 'http://127.0.0.1')}\""
        buildConfigField "String", "FEEDBACK_TOKEN_SECRET",
            "\"${localProps.getProperty('FEEDBACK_TOKEN_SECRET', '')}\""
    }
    buildFeatures { buildConfig true }
}
```

### ③ 初始化 + 触发上报

在 `Application.onCreate` 里，紧跟 `KeydroidxFeedback.init(...)` 之后调用一行：

```java
public class MyApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();

        KeydroidxLog.setTag("MyApp");
        KeydroidxLog.init(this);
        KeydroidxLog.installCrashHandler(this);

        // 反馈 + 安装统计共用同一份配置（只传一个根地址 baseUrl 与网关密钥）
        KeydroidxFeedback.init(new KeydroidxFeedbackConfig(
                BuildConfig.FEEDBACK_URL,
                BuildConfig.FEEDBACK_TOKEN_SECRET,
                "myapp",
                BuildConfig.VERSION_NAME,
                null));

        // 首次安装 / 版本升级时自动上报一次；同版本不重复打
        KeydroidxInstall.reportOnce(this);
    }
}
```

> 全程后台执行、不阻塞主线程、不抛异常、不等结果。
> 未初始化 `KeydroidxFeedback` 或配置无效时静默跳过，不影响反馈上报能力。

Manifest 权限（与反馈上报相同，已有则无需重复声明）：

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

## 四、上报时机与幂等

`KeydroidxInstall.reportOnce()` 内部用 `SharedPreferences`（`nokia_install_report`）
记录「已上报的 device_id + 版本」，决策流程：

```
读 ANDROID_ID（device_id）
  ├─ null / 空白 / unknown / 全零  → 放弃本次上报（避免脏数据）
  └─ 与已记录的 (device_id, version) 相同  → 跳过
     └─ 不同（新装 / 升级 / 清数据重装）→ 上报
        ├─ 成功（HTTP 200）→ 记录新 (device_id, version)
        └─ 失败 → 不记录，下次启动还会再试
```

- **首次安装**：SharedPreferences 为空 → 上报；
- **版本升级**：`appVersion` 变化 → 上报（即使 device_id 不变）；
- **同版本重复启动**：直接跳过，零网络开销；
- **清除数据重装**：SharedPreferences 被清 → 重新上报（服务端按 `device_id` 去重，不重复计安装数，仅刷新字段）；
- **上报失败**：不记录「已上报」，下次启动自动重试（单次调用内最多 1 次重试）。

## 五、Body 字段

### 必填 5 个身份字段

| 字段 | 来源 | 约束 |
|---|---|---|
| `app` | `KeydroidxFeedbackConfig.appName` | 1–32，`[A-Za-z0-9_-]` |
| `app_version` | `KeydroidxFeedbackConfig.appVersion` | 1–32 |
| `device_id` | `Settings.Secure.ANDROID_ID` | 1–128，非空、非全零、非 `unknown` |
| `system_name` | 固定 `android` | 1–32，小写 |
| `system_version` | `Build.VERSION.RELEASE` | 1–64 |

### 设备信息（能采集到就带）

| 字段 | 来源 | 约束 |
|---|---|---|
| `device_brand` | `Build.BRAND` | ≤64 |
| `device_model` | `Build.MODEL` | ≤64 |
| `device_manufacturer` | `Build.MANUFACTURER` | ≤64 |
| `android_version` | `Build.VERSION.RELEASE` | ≤32 |
| `android_api` | `Build.VERSION.SDK_INT` | int |
| `locale` | `Locale.getDefault()` | ≤32 |
| `screen_px` | `DisplayMetrics`，如 `"1080x2400"` | ≤32 |
| `screen_density` | `DisplayMetrics.densityDpi`，如 `"440dpi"` | ≤16 |
| `total_mem_mb` | `ActivityManager.MemoryInfo.totalMem` | int |
| `total_disk_mb` | `StatFs` | int |
| `cpu_hardware` | `/proc/cpuinfo` Hardware | ≤64 |
| `cpu_cores` | `Runtime.availableProcessors()` | int |
| `gpu_renderer` | `GLES20.glGetString(GL_RENDERER)` | ≤64 |
| `gpu_vendor` | `GLES20.glGetString(GL_VENDOR)` | ≤32 |
| `supported_abis` | `Build.SUPPORTED_ABIS`，如 `"arm64-v8a,armeabi-v7a"` | ≤128 |

选填字段取不到时不写入 JSON。全部设备信息由 `DeviceInfoCollector.collect(context)` 一次性采集——
**与反馈上报的 extras 完全同源**，零额外采集开销。

## 六、行为细则

| 项目 | 实现 |
|---|---|
| 失败重试 | 单次调用内最多 1 次重试（间隔约 1 秒） |
| 失败影响 | 无网络 / 超时 / 非 200 / 服务端异常 / 配置无效均被捕获：只写日志，静默返回，不抛异常，不影响 APP；失败不记录已上报，下次启动再试 |
| Body 大小 | ≤ 16 KiB（服务端上限，超限在发送前直接放弃） |
| `device_id` 无效 | 取不到 / 全零 / unknown → 放弃本次上报 |
| 线程模型 | 后台单线程池（`Executors.newSingleThreadExecutor`），不阻塞主线程 |
| 诊断日志 | tag `KeydroidxInstall` / `InstallUploader`，走 `KeydroidxLog` |

## 七、与反馈上报的关系

```
                 ┌─────────────────────────────────────────────┐
                 │           KeydroidxFeedbackConfig            │
                 │  baseUrl / tokenSecret /                     │
                 │  appName / appVersion / logDir               │
                 └───────────────┬─────────────────────────────┘
                                 │
              ┌──────────────────┴──────────────────┐
              ▼                                     ▼
   ┌────────────────────┐              ┌────────────────────┐
   │   KeydroidxFeedback │              │   KeydroidxInstall │
   │   submit()          │              │   reportOnce()     │
   │   /upload + zip     │              │   /install + JSON  │
   └─────────┬──────────┘              └─────────┬──────────┘
             │                                    │
             ▼                                    ▼
   ┌────────────────────┐              ┌────────────────────┐
   │ FeedbackUploader    │◄──复用──────►│  InstallUploader   │
   │ 动态 Token / zip 等 │              │ JSON 组装 + Token  │
   └────────────────────┘              └────────────────────┘
```

- **同一份配置**：`KeydroidxFeedback.init(...)` 一次即可，安装统计无需单独 init；
- **同一套鉴权**：网关动态 `Token` 生成算法完全一致（由 SDK 内部完成，两端共用同一实现）；
- **同一台服务器**：仅路径 `/upload` vs `/install` 不同，均由 SDK 从 `baseUrl` 自动拼出；
- **同一份设备信息**：`DeviceInfoCollector` 采集一次，两个场景按各自字段约束裁剪后使用。

查看上报日志：

```bash
adb logcat KeydroidxInstall:V InstallUploader:V SampleApp:V *:S
```
