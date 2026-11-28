# 侧边栏黑屏：完整调试记录

日期：2026-09-04  
设备：Samsung SM-F9710，Android 17 / API 37  
依赖：Navigation Compose 2.8.5，Compose BOM 2024.12.01，Material3 1.3.1

## 现象

从 Settings 返回 Gallery 后立即点击左上角菜单，偶发整屏纯黑。Activity 没有闪退；再次系统返回会退出应用。

物理返回、Settings 顶部返回、边缘返回都可以进入同一故障流程，所以系统预测返回手势本身不是必要条件。

## 1. 稳定复现

ADB 自动化路径：

1. 冷启动 Gallery
2. 打开抽屉并进入 Settings
3. 等待 Settings 稳定
4. 执行返回
5. 在返回后约 25 至 500ms 点击左上角菜单

故障截图从正常页面（约 1.8MB）变为接近单色的 28KB；UI Automator 树只剩 Compose 空根节点。

## 2. 现场证据

黑屏时系统状态：

- `MainActivity` 仍是 `RESUMED`
- `mVisibleRequested=true`
- `mVisible=true`
- `allDrawn=true`
- Activity Surface 存在
- 无 `FATAL EXCEPTION`、ANR 或渲染崩溃

黑屏后按一次系统返回，ClipVault Activity 立即退出到前一个应用。这说明 NavHost 已没有可返回 destination，排除了 Drawer scrim 单独残留。

## 3. 临时埋点

在 Settings 返回回调、Gallery 菜单回调、路由变化处加入临时日志。原实现下，物理返回后 500ms 点击左上角得到：

```text
route=settings drawer=Closed
route=gallery drawer=Closed
settings back click current=gallery previous=null
settings back result=false current=null
```

这是决定性证据：当前 destination 已经是 Gallery，点击却进入了已出栈 Settings 的 `onBack`。随后根路由被继续 pop，`currentDestination` 变为 `null`。

## 4. Navigation Compose 2.8.5 源码核对

本机 Gradle cache 中 `navigation-compose-2.8.5-sources.jar` 的 `NavHost.kt` 默认参数：

```kotlin
enterTransition = { fadeIn(animationSpec = tween(700)) }
exitTransition = { fadeOut(animationSpec = tween(700)) }
popEnterTransition = enterTransition
popExitTransition = exitTransition
```

NavHost 使用 `AnimatedContent`。pop 时旧页面会继续保留约 700ms，并且旧 Settings 的返回按钮与新 Gallery 的菜单按钮处在相同左上区域。透明度变化不会自动禁止旧页面命中测试。

## 5. 被排除的假设

### Drawer scrim 或 `drawerState` 残留

不成立。黑屏时 NavHost UI 树为空；黑屏后系统返回会退出 Activity。此前的 `drawerState.snapTo(Closed)` 与 `LaunchedEffect(currentRoute)` 也未能消除问题。

### Samsung 预测返回特有竞态

不成立。物理返回和顶部返回同样可复现。

### Settings DataStore 加载导致黑屏

没有因果证据。Settings 加载完成只与“用户停留时间足够长”相关；直接触发条件仍是 pop 之后立即命中旧页面。

### Activity / Surface 丢失或崩溃

不成立。Activity 与 Surface 状态正常，logcat 无异常。

## 6. A/B 实验

### A：只关闭 NavHost pop 转场

```kotlin
popEnterTransition = { EnterTransition.None }
popExitTransition = { ExitTransition.None }
```

结果：

- 返回后 50ms / 100ms 点击菜单稳定打开 Drawer
- 0ms 连续 ADB 注入仍可能在同一重组帧命中旧 Settings

结论：700ms 默认 pop 转场是扩大故障窗口的主因，但仍需保证根导航栈不被过期回调破坏。

### B：增加具体 back-stack entry 守卫

每个页面捕获自己的 `NavBackStackEntry`，仅在满足以下条件时允许 pop：

```kotlin
navController.currentBackStackEntry == sourceEntry &&
    navController.previousBackStackEntry != null
```

结果：0ms 连续注入即使命中旧 Settings，也只会忽略过期回调，Gallery 不再被弹空。

## 7. 最终修复

文件：`ui/navigation/AppNavigation.kt`

1. NavHost 的 `popEnterTransition` / `popExitTransition` 设为 `None`
2. Search、Detail、Settings 返回统一通过捕获 `NavBackStackEntry` 的守卫
3. `ModalDrawerSheet` 接收外层同一个 `drawerState`，补齐 Material3 预测返回状态整合
4. 删除 `LaunchedEffect(currentRoute) { drawerState.snapTo(Closed) }` 旧补丁
5. 删除所有临时诊断日志

没有改 Settings 数据加载，没有改 Gallery 双击返回退出，没有升级依赖。

## 8. 验证结果

### 构建检查

```text
:app:assembleDebug  PASS
:app:lintDebug      PASS
:app:installDebug   PASS
```

### 高压复现

返回后仅等待 25ms 就点击菜单：

| 返回方式 | 次数 | 黑屏 | Drawer 正常打开 |
|---|---:|---:|---:|
| 物理返回 | 6 | 0 | 6 |
| 顶部返回 | 6 | 0 | 6 |
| 边缘返回 | 6 | 0 | 6 |
| 合计 | 18 | 0 | 18 |

### 导航回归

- Gallery Drawer：通过
- Search 进入 / 返回：通过
- Privacy 进入：通过
- Detail 进入 / 返回：通过
- 每一步 UI Automator 树均存在有效页面内容

## 结论

黑屏来自 Navigation Compose 2.8.5 默认 pop 动画中的旧页面继续接收点击，并非 Drawer scrim 绘制失败。修复同时消除了 700ms 可点击残留窗口，并在导航边界建立“只有当前 back-stack entry 可以执行返回”的不变量。
