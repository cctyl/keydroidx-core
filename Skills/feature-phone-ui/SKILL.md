---
name: feature-phone-ui
description: KeydroidX 功能机（按键机）UI 开发规范索引。当需要编写、修改或评审本项目的任何 UI 界面（Activity、布局 XML、对话框、列表、软键栏等）时使用本技能，强制遵循功能机 UI 设计规范与 SDK UI 组件用法。
allowed-tools: Read Grep Glob Bash
---

# KeydroidX 功能机 UI 开发技能

本项目（keydroidx-core 及其接入方）的 UI 必须遵循功能机（按键机）设计规范与 SDK 内置 UI 组件用法。**本技能不内嵌任何规范内容**，所有规范以 `docs/` 下的文档为准。更新文档后无需修改本技能。

## 优先级（冲突时严格执行）

1. **最高优先级：`D:/project/keydroidx_ecosystem/keydroidx-core/docs/reference/FEATURE_PHONE_UI_SPEC.md`** —— 功能机 UI 交互总规范（Normative）。任何 UI 行为、交互模式、焦点与软键规则，一律先以此文档为准。
2. **其次：SDK 已有 UI 组件**（`docs/guide/` 文档 + 源码实现）。在不违反总规范的前提下，优先复用现有组件，禁止自造轮子。
3. 若已有组件的实现与总规范冲突，**以总规范为准**并在回复中明确指出冲突点。

## 工作流程（必须执行）

在编写或修改任何 UI 代码之前，**必须先按需阅读下列文档中的相关部分**，不得凭记忆或经验编造规范与组件用法：

1. **先读** `D:/project/keydroidx_ecosystem/keydroidx-core/docs/reference/FEATURE_PHONE_UI_SPEC.md` 中与本次任务相关的章节（文档较长，可先读目录再定位）。
2. 再判断涉及哪些 SDK 组件主题（布局 / 字体 / 对话框 / 列表焦点等），阅读下表对应文档。
3. 用 Grep 在源码中确认组件的实际类名、构造参数与 API 签名，以源码为准。
4. 严格按文档规范与现有组件实现 UI；文档未覆盖的场景，选与总规范一致的最简方案。

## 文档索引（全部为绝对路径）

> 若下表文件缺失，先执行 `ls D:/project/keydroidx_ecosystem/keydroidx-core/docs/spec D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide D:/project/keydroidx_ecosystem/keydroidx-core/docs/reference` 查看实际文件列表。

### 最高优先级：总规范（先读）

| 文档 | 内容 |
| :--- | :--- |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/reference/FEATURE_PHONE_UI_SPEC.md` | 功能机 UI 交互总规范（D-pad 导航、软键、焦点、非触屏交互原则，规范性文档） |

### 布局与字体规范

| 文档 | 内容 |
| :--- | :--- |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/spec/typography-and-font-spec.md` | 字号与字体规范：6 级标准 Token `@dimen/keydroidx_font_*`，禁止裸写字号与 ≤13sp 加粗 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/spec/responsive-layout-spec.md` | 响应式布局规范：原生 DP + weight 均分，240×320 仅作设计基准，不做运行时缩放 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/NOKIA_DEVELOPMENT_RULES.md` | 开发红线（含 Lint `NewApi`、日志等强制规则） |

### SDK UI 组件用法（按主题查阅）

| 文档 | 内容 |
| :--- | :--- |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/04-base-activity.md` | `KeydroidxBaseActivity`：复古骨架、标题栏、三软键面板、按键分发 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/05-page-framework.md` | 页面骨架组件 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/06-list-focus.md` | 列表与焦点处理（D-pad 上下导航） |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/07-dialogs.md` | 对话框组件 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/08-text-input.md` | 文本输入页 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/09-theme-font-icons.md` | 主题、字体、图标、尺寸 Token |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/10-key-wizard.md` | 按键配置向导 |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/16-ready-made-activities.md` | 开箱即用 Activity（关于/反馈等） |
| `D:/project/keydroidx_ecosystem/keydroidx-core/docs/guide/00-development-redlines.md` | 接入方开发红线 |

### 源码位置（API 签名以源码为准）

- 通用 UI 组件与 Token：`D:/project/keydroidx_ecosystem/keydroidx-core/keydroidx-common/src/main/java/io/github/cctyl/nokia/common/`
- BaseActivity 与向导：`D:/project/keydroidx_ecosystem/keydroidx-core/keydroidx-key-core/src/main/java/io/github/cctyl/nokia/keycore/ui/`
- 布局与 dimens 资源：各模块 `src/main/res/`

## 关键约束摘要（详见文档，以此提醒必须遵守）

- **永不假设触屏**：每个可交互元素必须可用物理按键（D-pad / 软键 / 数字键）到达，焦点状态必须清晰可见（源自总规范）。
- 字号只用 `@dimen/keydroidx_font_*` 6 级 Token；≤13sp 点阵字体禁用 `bold`。
- 布局用原生 DP + `match_parent`/`weight`，禁止 240×320 运行时缩放。
- 优先复用 SDK 内置组件（BaseActivity、对话框、列表焦点、页面骨架），禁止自造轮子；组件与总规范冲突时以总规范为准。
