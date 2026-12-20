# Atlas Race Repro (Minecraft 26.2)

最小复现：Minecraft 26.2 启动时的

```
java.lang.IllegalStateException: Missing uniform Globals (should be UNIFORM_BUFFER)
	at com.mojang.blaze3d.opengl.GlCommandEncoder.trySetup(GlCommandEncoder.java:536)
	at com.mojang.blaze3d.opengl.GlCommandEncoder.executeDraw(GlCommandEncoder.java:446)
	at com.mojang.blaze3d.opengl.GlRenderPass.draw(GlRenderPass.java:181)
	at com.mojang.blaze3d.systems.RenderPass.draw(RenderPass.java:238)
	at net.minecraft.client.renderer.texture.SpriteContents$AnimationState.drawToAtlas(SpriteContents.java:382)
	at net.minecraft.client.renderer.texture.TextureAtlas.uploadAnimationFrames(TextureAtlas.java:242)
	at net.minecraft.client.renderer.texture.TextureAtlas.cycleAnimationFrames(TextureAtlas.java:232)
	at net.minecraft.client.renderer.texture.TextureAtlas.tick(TextureAtlas.java:252)
	at net.minecraft.client.renderer.texture.TextureManager.tick(TextureManager.java:111)
	at net.minecraft.client.Minecraft.runTick(Minecraft.java:1243)
	at net.minecraft.client.Minecraft.run(Minecraft.java:959)
```

## 这个项目里有什么

纯 Fabric 模组（`minecraft 26.2` + `fabric-loader 0.20.1`，**没有 fabric-api、没有其它模组**），
没有任何功能、没有入口点，只有两个 mixin：

1. `MinecraftMixin`：在 `Minecraft.run()`（游戏主循环）的 HEAD 注入一个
   `Thread.sleep(10_000L)`，仅此而已。
2. `SharedConstantsMixin`：把 `SharedConstants.IS_RUNNING_IN_IDE` 置为 `true`。

## 为什么要 `IS_RUNNING_IN_IDE = true`

崩溃抛在 `GlCommandEncoder.trySetup` 里：

```java
if (GlRenderPass.VALIDATION) {          // static final boolean VALIDATION = SharedConstants.IS_RUNNING_IN_IDE;
    ... 检查 pipeline 的每个 uniform，缺了才 throw "Missing uniform ..."
}
```

`gradlew runClient`（非 IDE 启动）下 `IS_RUNNING_IN_IDE` 是 `false`，`VALIDATION` 也就为 false：
缺 `Globals` 的 `draw` 会**静默通过**，不会崩（我们实测过：`drawToAtlas` 确实在 Globals 未设时被调用了，但没抛）。
崩溃发生的环境里该标志是 `true`（开发/IDE 环境的常见配置，例如 Distant Horizons 之类的模组也通过 mixin 把它设为 true）。
所以要复现必须把它打开——见 `SharedConstantsMixin`。

## 为什么这一个 sleep 就能稳定复现

26.2 的启动顺序（反编译源码）：

1. `Minecraft` 构造器里调用 `resourceManager.createReload(backgroundExecutor, this /* 主线程执行器 */, ...)`
   启动**初始资源重载**；它的主线程那半由 `runTick()` 开头的 `runAllTasks()` 消化。
2. `Minecraft.runTick()` 里 `runAllTasks()` 之后紧接着：

   ```java
   if (ticksToDo > 0 && this.isLevelRunningNormally()) {
       this.textureManager.tick();          // → TextureAtlas.tick → uploadAnimationFrames
   }
   ```

   而 `isLevelRunningNormally()` 是 `this.level == null || this.level.tickRateManager().runsNormally()`，
   所以**还没进世界（level == null）时也会 tick 图集动画**。
3. `TextureAtlas.uploadAnimationFrames()` 里 `RenderSystem.bindDefaultUniforms(renderPass)`；
   其中 `Globals` 只在 `GameRenderer.render(...)` → `GlobalSettingsUniform.update(...)` →
   `RenderSystem.setGlobalSettingsUniform(...)` 时才被设置（null 时 `bindDefaultUniforms` 直接跳过它）。
4. 每帧 `renderFrame(...)` 都会调用 `GameRenderer.render(...)`，所以正常启动时第一帧渲染完
   `Globals` 就有了，之后图集就绪也不会崩。

⇒ 崩溃只发生在很窄的竞态窗口里：**某次 `runTick` 的 `runAllTasks()` 刚好把图集创建完，
同一次 tick 的 `textureManager.tick()` 上传动画，而此前 `GameRenderer.render()` 还一次都没跑过**
（"Client ticks: 0 ticks"）。

正常情况下资源重载要跨很多帧（加载动画一直在渲染），所以几乎不会命中；偶发的时序波动
（慢/快的加载、窗口最小化或全屏切换导致首帧延迟等）会撞上。

在本项目里，`Thread.sleep(10s)` 卡在 `Minecraft.run()` 的开头、循环真正开始之前：

- 这 10 秒里资源重载的**后台**线程把活干完（主线程在睡觉，不会处理主线程那半，也不会渲染第一帧）；
- 醒来后进入第一次 `runTick()` → `runAllTasks()` 一次性把重载剩下的主线程任务消化掉（创建图集）→
  同一 tick 的 `textureManager.tick()` → `uploadAnimationFrames()` → `Globals` 仍是 null → 崩溃。

## 运行

```powershell
cd D:\Codes\Java\AtlasRaceRepro
.\gradlew.bat runClient --console=plain
```

启动后会先等约 10 秒（sleep），然后日志里出现
`Created: ... minecraft:textures/atlas/particles.png-atlas` 后立刻崩溃，
`run/crash-reports/` 里是 `Missing uniform Globals (should be UNIFORM_BUFFER)` 的崩溃报告（已实测复现过，
栈与上面列的一致）。本次实测拿到的一份报告也放在了 [`docs/crash-report-26.2.txt`](docs/crash-report-26.2.txt)。

## 相关源码位置（26.2 反编译）

| 文件 | 位置 |
| --- | --- |
| `net.minecraft.client.Minecraft` | `runTick` 的 `textureManager.tick()`；`isLevelRunningNormally()` |
| `net.minecraft.client.renderer.texture.TextureAtlas` | `cycleAnimationFrames()` / `uploadAnimationFrames()` |
| `net.minecraft.client.renderer.texture.SpriteContents$AnimationState` | `drawToAtlas(...)` |
| `net.minecraft.client.renderer.GameRenderer` | `render(...)` 里 `globalSettingsUniform.update(...)` |
| `net.minecraft.client.renderer.GlobalSettingsUniform` | `update(...)` 末尾 `RenderSystem.setGlobalSettingsUniform(buffer)` |
| `com.mojang.blaze3d.systems.RenderSystem` | `bindDefaultUniforms(...)`：`Globals` 为 null 时不绑定 |
| `com.mojang.blaze3d.opengl.GlRenderPass` | `VALIDATION = SharedConstants.IS_RUNNING_IN_IDE` |
| `com.mojang.blaze3d.opengl.GlCommandEncoder#trySetup` | 缺 uniform 时抛 `Missing uniform ...` |
| `net.minecraft.client.Minecraft` | 构造器里的初始 `createReload(...)` |
