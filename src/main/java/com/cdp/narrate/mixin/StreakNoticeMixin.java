package com.cdp.narrate.mixin;

import com.cdp.narrate.NarrateServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.cdp.killstreak.StreakNetwork", remap = false)
abstract class StreakNoticeMixin {
    @Inject(method = "announce", at = @At("HEAD"), require = 0)
    private static void narrate$announce(ServerPlayer listener, ResourceLocation reward, boolean ally, String user, CallbackInfo ci) {
        NarrateServer.rewardNotice(listener, reward, user);
    }
}
