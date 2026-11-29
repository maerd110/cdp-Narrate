package com.cdp.narrate.mixin;

import com.cdp.codpattern.app.match.model.ModeRuntimeStateSnapshot;
import com.cdp.narrate.client.NativeModeHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.cdp.codpattern.snd.hud.SndEquipmentHud", remap = false)
abstract class SndEquipmentHudMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private static void narrate$useBroadcastEquipment(GuiGraphics graphics, Minecraft client, int width, int height,
                                                     ModeRuntimeStateSnapshot snapshot, CallbackInfo ci) {
        if (NativeModeHud.usesBroadcastPlayerCard()) ci.cancel();
    }
}
