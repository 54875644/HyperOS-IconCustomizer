# HyperOS IconCustomizer

[![Android CI](https://github.com/54875644/HyperOS-IconCustomizer/actions/workflows/ci.yml/badge.svg)](https://github.com/54875644/HyperOS-IconCustomizer/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/54875644/HyperOS-IconCustomizer?display_name=tag)](https://github.com/54875644/HyperOS-IconCustomizer/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

基于 **LSPosed API 102（libxposed）** 的 HyperOS 模块：在不修改系统分区的前提下，自定义桌面应用图标与桌面应用名称，并在“主题壁纸”的大图标编辑页中提供本地上传图标入口和“应用名称”输入框。

> 适配目标：**HyperOS 3.0.305**（Android 16，Redmi Turbo 5 Max / `dash`），系统桌面 `RELEASE-6.01.05.2408`，主题壁纸 `10.9.2.0`。其他版本可能因类名/方法名变化而失效，详见[兼容性](#兼容性)。

## 功能

- **上传本地图标**：在“主题壁纸”大图标编辑页的“已有图标”列表末尾追加“上传本地图标”卡片，支持相册/文件管理器选择图片，自动裁剪、圆角并作为该应用图标。
- **修改应用名称**：在“图标尺寸”上方增加“应用名称”标题和输入框，自动预填当前名称（已有自定义名称则优先显示自定义名称）。
- **统一确认 / 取消**：
  - 顶部 **√**：保存名称与图标并刷新桌面；
  - 顶部 **×**（或返回手势）：撤回未应用的图标改动，输入框恢复为进入页面时的名称，已保存的配置保持不变。
- **全场景生效**：自定义图标和名称作用于桌面、应用抽屉、文件夹内应用图标以及大图标（1x1 / 2x1 / 1x2 / 2x2）。
- **去除“更多图标”**：模块 App 内置开关“去除主题壁纸的更多图标”，默认开启；关闭后恢复显示主题壁纸原生的“更多图标”推荐区域。
- **管理页**：在模块 App 中查看已自定义应用，支持单个恢复默认和全部恢复默认。
- **界面风格**：模块 App 的首页、功能设置、管理页、关于页参考 HyperCeiler 的 HyperOS 卡片式风格，全部使用 Android Framework 原生 View 实现，不引入 AndroidX 运行时依赖。

## 兼容性

| 项目 | 版本 / 说明 |
| --- | --- |
| 系统 | HyperOS 3.0.305（Android 16） |
| 模块框架 | LSPosed，API 102（`minApiVersion=102`、`targetApiVersion=102`） |
| 作用域 | `com.miui.home`（系统桌面）、`com.android.thememanager`（主题壁纸） |
| 系统桌面 | `RELEASE-6.01.05.2408` |
| 主题壁纸 | `10.9.2.0` |
| 模块包名 | `com.hyperos.iconcustomizer` |
| 模块 App minSdk / targetSdk | 29 / 34 |
| 模块版本 | 1.0.0（versionCode 1） |

模块通过反射定位宿主类与方法，并把所有 Hook 安装包裹在保护模式（`ExceptionMode.PROTECTIVE`）中；宿主版本不匹配时会在 LSPosed 日志中输出 `IconCustomizer/...` 警告而不会主动导致宿主崩溃。

## 安装

1. 在 [Releases](https://github.com/54875644/HyperOS-IconCustomizer/releases/latest) 下载最新正式版 APK（或从 GitHub Actions 产物下载，建议校验 `SHA256SUMS.txt`）。
2. 在支持 LSPosed API 102 的环境中安装模块 APK。
3. 打开 LSPosed 管理器 → 模块 → 启用 **图标自定义（HyperOS IconCustomizer）**。
4. 在模块作用域中勾选：
   - **系统桌面**（`com.miui.home`）
   - **主题壁纸**（`com.android.thememanager`）
5. 重启系统桌面（或重启手机）后打开模块 App；首页“系统桌面 / 主题壁纸”均显示已连接即表示 Hook 生效。

> 说明：“系统桌面”在桌面进程启动并加载 Hook 后即显示已连接；“主题壁纸”状态会在首次进入大图标编辑页后变为已连接（Hook 在主题壁纸加载编辑页时完成握手）。若首次进入时模块 App 尚未运行，随后打开模块 App 即可看到状态更新。

> 模块只读写自身应用私有目录和通过受限 ContentProvider 暴露的配置，不修改系统分区，不需要 Root 文件写入权限。

## 使用说明

### 自定义图标与名称

1. 进入 **主题壁纸** 的大图标编辑页（从桌面大图标编辑入口或主题壁纸中的图标编辑入口进入目标应用的编辑页）。
2. 页面结构变为：
   - 顶部：`×`、应用名称标题、`√`
   - **应用名称** 标题 + 输入框（位于“图标尺寸”上方，预填当前名称）
   - 图标尺寸：1x1 / 2x1 / 1x2 / 2x2
   - 已有图标：原生图标列表 + 末尾的 **上传本地图标**
3. 点击 **上传本地图标** 选择图片；也可在输入框中修改应用名称。
4. 点击 **√** 保存：模块写入配置并通知系统桌面刷新；若只想放弃本次改动，点击 **×**，输入框恢复为进入页面时的名称，刚选择但未保存的图标也会被丢弃。

### 去除“更多图标”

打开模块 App，在“功能设置”中打开或关闭 **去除“更多图标”**（默认开启）。开启后，主题壁纸大图标编辑页中的“更多图标”标题及其推荐列表会隐藏；关闭后恢复显示。

### 恢复默认

- 单个恢复：模块 App → “已自定义应用” → 对应应用行 → **恢复默认**。
- 全部恢复：模块 App → **恢复全部默认**。

## 架构

```
┌──────────────────────────────┐        ContentProvider.call / icon URI        ┌─────────────────────────────┐
│ 主题壁纸 com.android.thememanager │ ──────────────────────────────────────────▶ │ 模块 App com.hyperos.iconcustomizer │
│  LargeIconPickerActivity/Fragment │                                                │  ConfigProvider + ConfigStore      │
│  PickerUi + LargeIconPickerAdapter│ ◀──── 配置读取、图标文件读写（受限 UID） ──────── │  SharedPreferences + files/icons/  │
└──────────────────────────────┘                                                └─────────────────────────────┘
                                                                                          ▲
                                                                              CONFIG_CHANGED 广播 / 配置读取
                                                                                          │
┌──────────────────────────────┐                                                          │
│ 系统桌面 com.miui.home         │ ◀────────────────────────────────────────────────────────┘
│  LauncherHooks + RemoteConfig  │
│  ShortcutIcon / ShortcutInfo  │
│  FolderPreviewIconView / IconProvider │
└──────────────────────────────┘
```

- `ThemeHooks`：Hook 主题壁纸 `LargeIconPickerActivity`、`LargeIconPickerFragment`、`LargeIconHeaderView` 与 `LargeIconPickerAdapter`，注入名称输入框、上传卡片、顶部预览与 √/× 保存逻辑。
- `LauncherHooks`：Hook 系统桌面 `ShortcutIcon.setIconDrawable`、`ShortcutIcon.setTitle`、`ShortcutInfo.getTitle`、`FolderPreviewIconView.setImageDrawable`、`IconProvider.getActivityIcon`，并在收到刷新广播后调用桌面 `forceReload()`。
- `RemoteConfig`：桌面进程内的只读配置与图标缓存，统一通过模块 `ConfigProvider` 获取；配置变更时由广播触发失效重建。
- `ConfigStore` / `ConfigProvider`：配置唯一数据源，保存在模块 App 私有目录；Provider 按调用方 UID/包名白名单限制访问（主题壁纸可读写，桌面只读，其他应用拒绝）。
- 更详细的目标类、方法签名与风险点参见 [docs/HOOKS.md](docs/HOOKS.md)。

## 构建

### 环境要求

- JDK 17
- Android SDK Platform 36、Build-Tools 36.0.0
- 使用仓库自带的 Gradle Wrapper（Gradle 8.13，AGP 8.12.3）

### 本地构建

```bash
# Debug 构建（applicationId 追加 .debug 后缀）
./gradlew assembleDebug

# 未提供正式签名材料时的本地测试 Release 构建（回退 debug 签名，仅用于测试）
./gradlew assembleRelease
```

正式签名的 Release 构建需要四个环境变量（或同名 Gradle 属性）：

```bash
export ANDROID_KEYSTORE_FILE=/absolute/path/to/release.keystore
export ANDROID_KEYSTORE_PASSWORD='***'
export ANDROID_KEY_ALIAS='iconcustomizer'
export ANDROID_KEY_PASSWORD='***'
export REQUIRE_RELEASE_SIGNING=true
./gradlew assembleRelease --no-daemon
```

输出路径：`app/build/outputs/apk/release/app-release.apk`。

### GitHub Actions 自动化

- **CI**（`.github/workflows/ci.yml`）：每次推送 `main` 或提交 PR 时自动构建 Debug APK 并上传 Artifact。
- **Release**（`.github/workflows/release.yml`）：推送形如 `v1.0.0` 的标签（或手动 `workflow_dispatch` 指定标签）时：
  1. 安装 Android SDK 36；
  2. 从仓库 Secrets 还原正式签名 keystore；
  3. 以 `REQUIRE_RELEASE_SIGNING=true` 构建正式签名的 Release APK；
  4. 用 `apksigner` 校验签名并生成 `SHA256SUMS.txt`；
  5. 上传构建产物并创建 GitHub 正式 Release。

仓库 Secrets 配置：`ANDROID_KEYSTORE_BASE64`（keystore 文件的 base64）、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`。签名文件与密码**不会**进入仓库。

```bash
git tag v1.0.0
git push origin v1.0.0
```

## 已知限制与注意事项

- 适配基于 HyperOS 3.0.305 的系统桌面 `RELEASE-6.01.05.2408` 与主题壁纸 `10.9.2.0`；系统更新后类/方法可能变化，如出现编辑页入口不显示，请查看 LSPosed 日志中的 `IconCustomizer/...` 标签并提交 Issue。
- 仅自定义**应用图标**（桌面的应用项，`itemType == 0`）；不会修改深链快捷方式、小部件、文件夹本身或非应用项的图标与名称。
- 应用名称最长 32 个字符；保存时自动去除首尾空白、折叠连续空格和换行。
- 本地上传图标会居中裁剪并压缩为不超过 768px 的 PNG 保存在模块 App 私有目录；应用名称/图标配置不随桌面数据库写入系统分区。
- 更换图标后，模块会向桌面发送刷新广播并调用 `forceReload()`；少数情况下桌面图标刷新有延迟，可返回桌面等待或手动重启桌面。
- 图标首次保存时如果在“主题壁纸”页面出现短暂卡顿，通常是在后台解码、裁剪并压缩上传图片，属正常现象。
- 模块 App 不申请网络权限，不收集、上传任何数据。

## 参与贡献

欢迎提交 Issue 和 Pull Request。提交前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)，并尽量附上：
- HyperOS 版本、系统桌面版本、主题壁纸版本；
- LSPosed 日志中 `IconCustomizer/...` 标签相关内容；
- 复现步骤与预期/实际行为。

## 致谢

- 界面样式参考：[HyperCeiler](https://github.com/ReChronoRain/HyperCeiler)（仅作视觉风格参考，未复制其代码）。
- 模块框架：[libxposed / LSPosed](https://github.com/LSPosed/LSPosed)。

## 许可协议

本项目采用 [GNU General Public License v3.0](LICENSE) 开源。

## 免责声明

本项目仅供个人学习、研究与合法设备自定义使用。使用本模块修改系统应用行为带来的风险由使用者自行承担；请在了解 LSPosed 模块风险并备份重要数据的前提下使用。请遵守当地法律法规，不得将本模块用于任何非法用途。