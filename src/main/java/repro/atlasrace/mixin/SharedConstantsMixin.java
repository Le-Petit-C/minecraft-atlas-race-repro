package repro.atlasrace.mixin;

import net.minecraft.SharedConstants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 让 {@code SharedConstants.IS_RUNNING_IN_IDE} 为 true。
 *
 * <p>26.2 的 {@code GlRenderPass.VALIDATION = SharedConstants.IS_RUNNING_IN_IDE}（静态常量），
 * 只有 VALIDATION 为 true 时 {@code GlCommandEncoder.trySetup} 才会检查 "Missing uniform ..."。
 * 普通 {@code gradlew runClient} 下这个标志是 false，缺 uniform 的 draw 会静默通过、不会崩溃。
 * 崩溃发生的那个环境里它是 true（开发环境/IDE 常见配置），所以复现也要把它打开。</p>
 */
@Mixin(SharedConstants.class)
public class SharedConstantsMixin {
	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void atlasRaceRepro$enableRenderPassValidation(CallbackInfo ci) {
		SharedConstants.IS_RUNNING_IN_IDE = true;
	}
}
