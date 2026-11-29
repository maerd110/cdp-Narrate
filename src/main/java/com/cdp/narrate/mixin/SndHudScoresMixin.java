package com.cdp.narrate.mixin;

import com.cdp.codpattern.app.match.model.ModeRuntimeStateSnapshot;
import com.cdp.narrate.client.NativeModeHud;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.cdp.codpattern.snd.hud.SndRoundHud", remap = false)
abstract class SndHudScoresMixin {
    @Inject(method = "renderScorePanel", at = @At("HEAD"), cancellable = true, require = 0)
    private static void narrate$useBroadcastScores(GuiGraphics graphics, Font font, int width, int height,
                                                  ModeRuntimeStateSnapshot snapshot, CallbackInfoReturnable<Integer> cir) {
        if (NativeModeHud.rendering() != null) cir.setReturnValue(66);
    }

    @Inject(method = "renderPlayerStatus", at = @At("HEAD"), cancellable = true, require = 0)
    private static void narrate$useBroadcastPlayer(GuiGraphics graphics, Minecraft client, Player player, int width,
                                                  int height, ModeRuntimeStateSnapshot snapshot, CallbackInfo ci) {
        if (NativeModeHud.usesBroadcastPlayerCard()) ci.cancel();
    }
}
