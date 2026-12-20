# Atlas Race Repro (Minecraft 26.4.1)

这是 `main` 分支（26.2）的 **26.4.1** 变体。

> **结论：26.4.1 上这个 sleep 复现不了。** 见下面「为什么 26.4 复现不了」。

## 26.4 的 API 变化

- `SharedConstants.IS_RUNNING_IN_IDE` → `net.minecraft.util.DevUtil.IS_RUNNING_IN_IDE`
- 校验开关的接线变了：
  - `Minecraft` 构造 GPU device 时 `new GpuDebugOptions(..., DevUtil.IS_RUNNING_IN_IDE)` → `strictValidation`
  - `FrontendGpuDevice.strictValidation = debugOptions.strictValidation()`
  - `FrontendRenderPass.validateDraw(...)` 里 `if (this.device.strictValidation)` 才会抛
    `Missing uniform ... (should be ...)`
  - 26.2/26.3 的 `GlRenderPass.VALIDATION` / `GlCommandEncoder.trySetup` 那套校验在 26.4 已经没有
- 本分支的 `DevUtilMixin` 把 `DevUtil.IS_RUNNING_IN_IDE` 置为 `true`（实测日志里 `IDE=true`）。
  普通 `gradlew runClient` 下它是 false，缺 uniform 的 draw 会静默通过。

## 为什么 26.4 复现不了

26.4 的 `Minecraft` 构造器新增了 `showWindow()`（`Minecraft.java:740`），它在初始资源重载
（`:719` 的 `createReload(...)`）刚启动之后调用 `renderFrame(false)`（`:774`）→
`GameRenderer.render()`（`:1332`）→ `GlobalSettingsUniform.update(...)` 设置 `Globals`。

也就是说，**在游戏主循环（`Minecraft.run()`）开始之前，就已经渲染过一帧、`Globals` 已就绪**。

实测（在 `runTick` 里打日志确认）：第一次 `runTick` 时
`RenderSystem.getGlobalSettingsUniform()` 已经非 null（`Globals set=true`）。
所以 `Minecraft.run()` HEAD 的 `Thread.sleep(10_000L)` 不再能造出「图集先于首帧就绪」的窗口——
醒来后第一 tick 的 `runAllTasks()` 建出图集、`atlasManager.tick()` 上传动画时 `Globals` 早已存在。
**`showWindow()` 提前渲染的那一帧把这条启动竞态（至少这个触发方式）堵住了。**

（26.2 没有这个 `showWindow()` 的提前 `renderFrame(false)`；那里的 `renderFrame(false)` 只在加载世界/
断开连接等路径里被调用，不在构造器启动路径上。）

## 26.4 里仍存在的相关代码（但不再被触发）

- `Minecraft.runTick` 里 `atlasManager.tick()` 的闸门仍是 `ticksToDo > 0 && isLevelRunningNormally()`
  （`level == null` → true）
- `TextureAtlas.uploadAnimationFrames` 仍会 `RenderSystem.bindDefaultUniforms(renderPass)`
- 但 `GameRenderer.render()` 在循环前已经被 `showWindow()` 调过 ⇒ 不会缺 `Globals`

## 文件

- `MinecraftMixin`：`Minecraft.run()` HEAD 的 `Thread.sleep(10_000L)`（与 main 相同）
- `DevUtilMixin`：`DevUtil.<clinit>` TAIL 把 `DevUtil.IS_RUNNING_IN_IDE` 置为 `true`
- `gradle.properties`：`minecraft_version=26.4.1`，`loom_version=1.20-SNAPSHOT`
- `docs/crash-report-26.2.txt`：26.2 上得到的实测崩溃报告（26.4 没有对应报告）

## 运行

```powershell
cd D:\Codes\Java\AtlasRaceRepro
git checkout 26.4
.\gradlew.bat runClient --console=plain
```

实测：sleep 10 秒后正常进入标题界面，无崩溃，`run/crash-reports` 没有新增。
