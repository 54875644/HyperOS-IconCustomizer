# Hooks 与模块契约

本文档记录模块在目标宿主版本上的 Hook 点、数据契约与已知风险，便于系统更新后定位兼容性问题。

- 适配系统：HyperOS 3.0.305（Android 16，Redmi Turbo 5 Max / `dash`）
- LSPosed API：102（`io.github.libxposed:api:102.0.0`）
- 模块包名：`com.hyperos.iconcustomizer`

> 重要：libxposed 会为模块创建独立的 module classloader，模块中**不能直接链接宿主类**（包括宿主打包的 AndroidX `RecyclerView`、`LargeIconPickerAdapter` 等），否则运行时会触发 `NoClassDefFoundError` 或类型冲突。本模块对宿主的 UI/Adapter 扩展只使用 Android Framework 类 + 反射。

## 1. 作用域与入口

`META-INF/xposed/java_init.list`：

```text
com.hyperos.iconcustomizer.xposed.IconCustomizerModule
```

`META-INF/xposed/module.prop`：

```properties
minApiVersion=102
targetApiVersion=102
staticScope=true
exceptionMode=protective
```

`META-INF/xposed/scope.list`：

```text
com.android.thememanager
com.miui.home
```

`IconCustomizerModule.onPackageLoaded(PackageLoadedParam)` 按包名分发：

- `com.miui.home` → `LauncherHooks.install`
- `com.android.thememanager` → `ThemeHooks.install`

## 2. 主题壁纸（`com.android.thememanager` 10.9.2.0）

### 2.1 `LargeIconPickerActivity`

| Hook 方法 | 作用 |
| --- | --- |
| `onCreate(Bundle)` | 记录主题进程已连接（`mark_hooked`），缓存应用 Context |
| `onClick(View)` | 拦截 `confirm` 与 `cancel` 按钮；`confirm` 先执行 `PickerUi.onConfirmClick()`，失败则中断原点击；`cancel` 执行 `PickerUi.onCancelClick()` 后继续原生关闭逻辑 |
| `onActivityResult(int, int, Intent)` | 拦截本地上传请求码 `0x4943`，在后台线程解码、旋转、缩放图片并回填上传卡片与头部预览；拦截后不再交给宿主 Fragment |
| `onBackPressed()` | 等同取消：释放临时 Bitmap、恢复输入框与预览 |
| `onDestroy()` | 清理页面状态、Bitmap 缓存与 Adapter 映射 |

### 2.2 `LargeIconPickerFragment`

| Hook 方法 | 作用 |
| --- | --- |
| `onViewCreated(View, Bundle)` | 在原生视图创建完成后调用 `PickerUi.inject()`：读取 `Intent.getStringExtra("packageName")`，通过 Provider 获取当前名称/图标/隐藏“更多图标”开关，构建“应用名称”输入区并绑定上传卡片 |

注入位置：

- `scroll_layout`（`LinearLayout`）的 **index 0**：插入“应用名称”标题 `TextView` + `EditText`（位于 `large_icon_picker_selector` 的“图标尺寸”上方）。
- 已有图标列表 `purchased_list`（`RecyclerView`）：通过 `LargeIconPickerAdapter` Hook 在其数据末尾追加“上传本地图标”卡片。
- “更多图标”区域：按字符串资源 `large_icon_picker_more` 匹配标题 `TextView`，并与 `recommend_list_container` 一起在开关开启时设为 `GONE`。

### 2.3 `LargeIconHeaderView`

| Hook 方法 | 作用 |
| --- | --- |
| `r8s8(SelectedElement)`（private） | 原生刷新头部预览后，若页面存在自定义图标（已上传待保存或已有自定义图标），按 1x1 / 2x1 / 1x2 / 2x2 预览控件的真实宽高比裁剪并覆盖 `preview_image_1_1`、`preview_image_2_1`、`preview_image_1_2`、`preview_image_2_2` 的显示内容 |

方法查找采用 `Reflect.findSingleParamMethod(clazz, "r8s8", "SelectedElement")`：优先匹配同名且单参数类型名以 `SelectedElement` 结尾的方法；若混淆名变化则回退为单参数 `void` 且参数类型名以 `SelectedElement` 结尾的方法。

### 2.4 `LargeIconPickerAdapter`

目标类：`com.android.thememanager.recommend.view.listview.LargeIconPickerAdapter`
（原生 `viewType` 为 0..3，其中 0 为 `LargeIconPurchasePickerViewHolder`，根布局 `large_icon_online_view_holder.xml`，卡片宽 88dp、预览 74dp、圆角 18dp）。

为避免链接宿主 AndroidX 类，`ThemeHooks.hookAdapter()` 直接 Hook 适配器方法：

| Hook 方法 | 作用 |
| --- | --- |
| `getItemCount()` | 原生数量 + 1（仅在绑定到当前页面的 `purchased_list` 适配器实例时生效） |
| `getItemViewType(int)` | 末尾位置返回模块自定义类型 `0x4943` |
| `onCreateViewHolder(ViewGroup, int)`（实际实现被 R8 重命名为 `eqxt`，通过返回类型 `...BaseLargeIconPickerViewHolder` 定位；找不到时回退到同名桥接方法） | 当 `viewType == 0x4943` 时用原生 `viewType 0` 创建 `LargeIconPurchasePickerViewHolder`；RecyclerView `Adapter.createViewHolder` 随后会把该 holder 的 `mItemViewType` 设为 `0x4943` |
| `onBindViewHolder(BaseLargeIconPickerViewHolder, int)`（实际实现被 R8 重命名为 `oc`，通过参数/返回类型定位；找不到时回退到同名桥接方法） | 当位置为末尾上传位置时，不调用原生绑定；`PickerUi.bindUploadViewHolder()` 清空 `itemView` 子视图并填入框架原生 View 构建的上传卡片 |

> 10.9.2.0 的 `LargeIconPickerAdapter` 中，`getItemCount` / `getItemViewType` 保留了方法名，而真实 `onCreateViewHolder` / `onBindViewHolder` 被重命名为 `eqxt` / `oc`，只保留返回 `RecyclerView.ViewHolder` 的同名桥接方法。`ThemeHooks.findCreateViewHolder()` / `findBindViewHolder()` 先按签名形状找到真实方法并 Hook；如果系统更新后恢复为未混淆方法名，同一套形状匹配仍然命中真实方法。

适配器实例通过 `WeakHashMap<Object, PageState>` 映射，且只对 `purchased_list` 的适配器生效，不影响 `recommend_list` 使用的同类型适配器。

风险点：

- 依赖 `RecyclerView` 的 `Adapter.createViewHolder` 对 holder `mItemViewType` 的统一赋值；如未来宿主替换列表库，需重新核对。
- `bindUploadViewHolder()` 会移除 `LargeIconPurchasePickerViewHolder` 的原生子视图，并覆盖 `itemView` 点击事件；原生 `onViewAttachedToWindow → holder.gyi()` 仅访问可能为旧值的 `f26494k`，不会空指针；如未来 holder 的辅助方法依赖被移除的子视图，需要增加对应的保护 Hook。
- `notifyDataSetChanged()` / `notifyItemChanged(int)` 通过反射调用宿主 `RecyclerView.Adapter` 的继承方法，调用线程均为 UI 线程。

### 2.5 √ / × 行为

- **√（`confirm`）**：
  1. 名称经 `HookContract.sanitizeName()` 清理；若为空或等于应用原始名称，则清除自定义名称；
  2. 若存在待保存的新图标，先通过 `ContentResolver.openOutputStream(iconUri, "w")` 写入 Provider（`ConfigProvider.openFile` 写入模块私有目录 `files/icons/<pkg>.png`）；
  3. 调用 `ContentProvider.call("commit", pkg, extras)` 提交名称、是否写入新图标；成功由 Provider 向系统桌面发送显式刷新广播；
  4. 提交失败时 Toast“保存失败，请重试”，并返回 `false` 阻止原生 `onClick` 关闭页面。
- **×（`cancel`） / 返回**：
  1. 释放待保存 Bitmap（不删除已保存文件）；
  2. `nameEdit` 恢复为进入页面时的 `initialEditName`（已有自定义名称优先，否则为应用原始名称）；
  3. 刷新上传卡片与头部预览，回到进入页面时的状态。

## 3. 系统桌面（`com.miui.home` RELEASE-6.01.05.2408）

### 3.1 刷新通道

- `com.miui.home.launcher.Application.onCreate()`：Hook 返回后设置 `RemoteConfig` 应用 Context，从 Provider 拉取一次配置，写入 `mark_hooked("home")`，并注册动态广播接收器（Android 13+ 使用 `Context.RECEIVER_EXPORTED`）：
  - `com.hyperos.iconcustomizer.action.CONFIG_CHANGED`
  - `com.hyperos.iconcustomizer.action.RELOAD_LAUNCHER`
- 收到广播后：`RemoteConfig.invalidate()` → 主线程延迟 80ms 重新读取配置 → 反射调用 `Application.getLauncher()` 返回对象的 `forceReload()`（实际实现位于 `BaseLauncher`，`Reflect.findMethod` 会遍历父类）。

### 3.2 `ShortcutIcon`

| Hook 方法 | 作用 |
| --- | --- |
| `setIconDrawable(Drawable, Bitmap)` | 图标显示的最终边界。仅当 `tag` 为应用项（`itemType == 0`）、非开关（`iconType != 3`）且该包配置了自定义图标时，读取 `spanX/spanY` 与视图真实绘制宽高，按比例裁剪并替换第一个参数为 `BitmapDrawable`，继续原生调用 |
| `setTitle(CharSequence)` | 仅当 `tag` 为应用项且配置了自定义名称时，把显示文本替换为自定义名称 |

大图标细节：

- 当 `ShortcutInfo.getIconType() == 8` 或视图类名包含 `BigShortcutIcon` 时视为大图标视图；
- 大图标不预烘焙圆角（`spanIconAspect(..., preRound=false)`），并确保 `mEnableIconMask = 1`，由 `BigShortcutIcon.roundedIcon()` 使用 HyperOS 精确圆角遮罩；
- `BigShortcutIcon.drawableToBitmap()` 会把 Drawable 拉伸绘制到 `mLauncherIconWidth × mLauncherIconHeight`，该宽高由 `DeviceConfigs.getMiuiWidgetSizeSpec(spanX, spanY, true)` 计算，**2x1 / 1x2 的真实比例并非严格的 2:1 / 1:2**。因此模块读取视图的 `mLauncherIconWidth/Height`（回退 `getWidth()/Height()`、再回退 span 比例）作为裁剪比例，避免拉伸变形；
- 普通 1x1 图标使用 384px 正方形并预烘焙 23.5% 圆角（`IconArt.spanIcon`）；大图标按真实宽高比输出最长边 512px 的 Bitmap。

### 3.3 `ShortcutInfo`

| Hook 方法 | 作用 |
| --- | --- |
| `getTitle(Context)` | 仅对 `itemType == 0` 的应用项返回自定义名称；`getTitleStr(Context)` 内部调用该方法，因此搜索、无障碍等场景同步生效 |

### 3.4 `FolderPreviewIconView`

| Hook 方法 | 作用 |
| --- | --- |
| `setImageDrawable(Drawable)` | 文件夹预览图标在 `ShortcutIcon` 之外单独加载，通过 `getMBuddyInfo()` 获取对应应用包名，若配置了自定义图标则替换为 1x1 圆角版本 |

### 3.5 `IconProvider`

| Hook 方法 | 作用 |
| --- | --- |
| `getActivityIcon(LauncherActivityInfo)` | 原生返回后，如果对应包配置了自定义图标则返回 1x1 圆角自定义 Bitmap，覆盖从 `IconProvider` 直接取图的路径 |

### 3.6 限制范围

模块只修改 `itemType == 0` 的真实应用图标（`isAppItem()`）。以下项目**不会**被修改：

- 深链快捷方式（`DeepShortcutInfo`，`itemType == 14`）与普通快捷方式（`itemType == 1`）；
- 应用小部件（`itemType == 4` 等）、应用组合图标等非应用项；
- 文件夹图标本身（文件夹内应用图标会生效）。

## 4. 模块内部契约（`HookContract`）

| 项 | 值 |
| --- | --- |
| Provider Authority | `com.hyperos.iconcustomizer.provider` |
| 图标 URI | `content://com.hyperos.iconcustomizer.provider/icon/{包名}` |
| 刷新广播 | `com.hyperos.iconcustomizer.action.CONFIG_CHANGED`、`com.hyperos.iconcustomizer.action.RELOAD_LAUNCHER` |
| 调用方法 | `get_all_config`、`get_app_config`、`commit`、`reset_app`、`reset_all`、`mark_hooked`、`get_status` |
| `get_all_config` 返回 | `hide_more_icons:Boolean`、`global_rev:Long`、`entries:StringArrayList`（每行：`pkg\u0001name\u0001hasIcon(0/1)\u0001version`） |
| `commit` 参数 | `arg = pkg`；`extras = { name, has_new_icon, remove_icon }` |
| 私有存储 | SharedPreferences `icon_customizer`；图标文件 `<filesDir>/icons/<safePkg>.png` |

Provider 调用方校验（`ConfigProvider`）：

- 模块自身 UID、root（uid 0）：全部允许；
- 主题壁纸 UID（`com.android.thememanager`）：允许读取、提交、重置与图标文件读写；
- 桌面 UID（`com.miui.home`）：仅允许只读调用、读取图标文件与 `mark_hooked`，拒绝 `commit` / `reset_*` 写入；
- 其他 UID：抛出 `SecurityException` 或拒绝访问。

## 5. 兼容性排查清单

系统更新后如功能失效，按以下顺序排查（日志标签 `IconCustomizer`）：

1. 主题壁纸 `LargeIconPickerActivity` / `LargeIconPickerFragment` / `LargeIconPickerAdapter` 类是否仍存在、方法签名是否变化（`ThemeHooks` 会输出 `not found` 警告）；
2. 头部预览方法 `LargeIconHeaderView.r8s8(SelectedElement)` 是否改名（`findSingleParamMethod` 回退是否命中）；
3. `LargeIconPickerAdapter` 的 `getItemCount` / `getItemViewType` / `onCreateViewHolder` / `onBindViewHolder` 是否仍是 Java 方法且可反射（Kotlin 生成的类/方法名变化需要调整 `ThemeHooks.findDeclared`）；
4. 系统桌面 `ShortcutIcon.setIconDrawable(Drawable, Bitmap)`、`setTitle(CharSequence)`、`ShortcutInfo.getTitle(Context)` 是否仍存在；
5. `BigShortcutIcon` 是否仍使用 `mLauncherIconWidth/mLauncherIconHeight` 拉伸绘制；
6. 桌面是否仍接收显式广播并存在 `Application.getLauncher().forceReload()`。

若系统类名或方法名发生混淆变化，请提交 Issue 并附上对应 APK 版本与反编译方法签名。