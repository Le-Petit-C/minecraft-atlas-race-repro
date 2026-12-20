package repro.atlasrace.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 最小复现：26.2 启动时 "Missing uniform Globals (should be UNIFORM_BUFFER)" 的时序竞态。
 *
 * 背景（26.2 源码）：
 *   - 初始资源重载在 Minecraft 构造器里就开始（createReload(backgroundExecutor, this, ...)），
 *     主线程那一半在 runTick 的 runAllTasks() 里被消化；图集（TextureAtlas）就是在某个 runAllTasks
 *     里创建出来的，创建完就有了带动画的精灵。
 *   - Minecraft.runTick 里，runAllTasks() 之后紧接着是
 *         if (ticksToDo > 0 && isLevelRunningNormally()) textureManager.tick();
 *     而 isLevelRunningNormally() 在 level == null 时返回 true，所以还没进世界也会 tick 图集动画。
 *   - textureManager.tick() -> TextureAtlas.uploadAnimationFrames() -> RenderSystem.bindDefaultUniforms(renderPass)；
 *     但 "Globals" 这个 uniform 只会在 GameRenderer.render() 里的 GlobalSettingsUniform.update(...) 被设置。
 *   - 每一帧的 renderFrame() 都会调用 GameRenderer.render() ⇒ 正常情况下第一帧渲染完 Globals 就绪，
 *     之后的重载完成再 tick 图集也不会出问题。
 *
 * 于是崩溃只可能发生在一个窗口里：某次 runTick 的 runAllTasks() 完成了图集创建，
 * 紧接着同一 tick 的 textureManager.tick() 上传动画，而这一帧的 renderFrame()（以及之前所有帧）还没让
 * GameRenderer.render() 运行过。
 * 实际游戏里这个窗口很短（重载一般要好几帧），所以偶尔才崩。
 *
 * 这里的 Thread.sleep 只做一件事：在游戏循环（Minecraft.run）开始之前睡 10 秒。
 * 资源重载的后台线程在这 10 秒里把活干完；醒来后第一帧 runTick 的 runAllTasks() 一次性把主线程
 * 那一半跑完（图集创建）→ 同 tick 的 textureManager.tick() → 上传动画 → Globals 还是 null → 崩。
 *
 * 除了这一个 sleep，没有任何别的逻辑；也不依赖任何模组。
 */
@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "run", at = @At("HEAD"))
	private void atlasRaceRepro$delayGameLoopStart(CallbackInfo ci) {
		try {
			// 期间后台的资源重载线程会继续工作；主线程还没进入循环，所以第一帧渲染一定还没发生
			Thread.sleep(10_000L);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
