# 贡献指南

感谢关注 HyperOS IconCustomizer！提交 Issue 或 Pull Request 前请先阅读以下说明。

## 提交 Issue

- 使用仓库的 Issue 模板（Bug 报告 / 功能建议）。
- Bug 报告请尽量提供：
  - HyperOS 版本（设置 → 我的设备）、Android 版本；
  - 系统桌面版本（`RELEASE-...`）与主题壁纸版本（如 `10.9.2.0`）；
  - LSPosed 版本与模块版本；
  - 复现步骤、预期行为、实际行为；
  - LSPosed 日志中标签为 `IconCustomizer`、`IconCustomizer/Theme`、`IconCustomizer/Launcher`、`IconCustomizer/Picker` 的日志。
- 请勿在 Issue 中粘贴账号令牌、签名密钥等敏感信息。

## 提交 Pull Request

1. 从 `main` 分支创建功能分支。
2. 保持改动聚焦，一个 PR 只解决一个问题或添加一个功能。
3. 遵循现有代码风格：
   - 模块注入代码只使用 Android Framework 类 + 反射，**不要直接链接宿主类**（含宿主 AndroidX 类）；
   - 新增 Hook 必须使用 `ExceptionMode.PROTECTIVE`，并在类/方法缺失时输出 `module.log(Log.WARN, ...)` 后安全返回；
   - 新增配置项必须通过 `ConfigStore` 持久化，并通过 `ConfigProvider` 受限暴露给宿主进程；
   - 保持模块 App 无网络权限、无第三方 SDK。
4. 修改 Hook 目标或模块契约时，同步更新 `docs/HOOKS.md`。
5. 提交前请确保以下构建通过：

```bash
./gradlew assembleDebug --no-daemon
./gradlew assembleRelease --no-daemon
```

6. 在 PR 描述中说明：变更内容、验证方式（真机/模拟器/静态检查）、影响的目标宿主版本。

## 代码许可

提交 PR 即表示你同意你的贡献以 [GPL-3.0](../LICENSE) 协议授权。请勿提交来源不明或与 GPL-3.0 不兼容的代码。