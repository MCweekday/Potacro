package dev.potacro.sowing.mixin;

import dev.potacro.sowing.SowingClient;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void sowing$turn(float tickDelta, long startTime, boolean tick, CallbackInfo ci) {
        SowingClient.onFrame();
    }
}
