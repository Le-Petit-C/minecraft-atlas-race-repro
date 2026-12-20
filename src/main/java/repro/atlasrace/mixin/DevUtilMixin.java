package repro.atlasrace.mixin;

import net.minecraft.util.DevUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 让 {@code DevUtil.IS_RUNNING_IN_IDE} 为 true。
 *
 * <p>26.4 把 {@code SharedConstants.IS_RUNNING_IN_IDE} 改名为 {@code net.minecraft.util.DevUtil.IS_RUNNING_IN_IDE}，
 * 校验开关也跟着搬了：{@code Minecraft} 构造 GPU device 时把该标志作为
 * {@code GpuDebugOptions.strictValidation} 传进去 → {@code FrontendGpuDevice.strictValidation} →
 * {@code FrontendRenderPass.validateDraw} 里才会检查 {@code Missing uniform ...}。</p>
 *
 * <p>普通 {@code gradlew runClient} 下这个标志是 false，缺 uniform 的 draw 会静默通过、不会崩溃。
 * 崩溃发生的那个环境里它是 true（开发环境常见配置），所以复现也要把它打开。</p>
 */
@Mixin(DevUtil.class)
public class DevUtilMixin {
	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void atlasRaceRepro$enableRenderPassValidation(CallbackInfo ci) {
		DevUtil.IS_RUNNING_IN_IDE = true;
	}
}
