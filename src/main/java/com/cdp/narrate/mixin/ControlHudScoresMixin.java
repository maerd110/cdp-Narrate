package com.cdp.narrate.mixin;

import com.cdp.narrate.client.NativeModeHud;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.cdp.control.ControlHud", remap = false)
abstract class ControlHudScoresMixin {
    @Inject(method = "renderScores", at = @At("HEAD"), cancellable = true, require = 0)
    private static void narrate$useBroadcastScores(GuiGraphics graphics, Font font, int height, CallbackInfo ci) {
        if (NativeModeHud.rendering() != null) ci.cancel();
    }
}
