package com.cdp.narrate.mixin;

import com.cdp.narrate.client.NarrateClient;
import com.tacz.guns.client.event.TickAnimationEvent;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TickAnimationEvent.class, remap = false)
abstract class TaCZAnimationTickMixin {
    // Guns with the same display share a state machine. Only the watched player's movement should drive it.
    @Inject(method = "tickAnimation(Lnet/minecraftforge/event/TickEvent$ClientTickEvent;)V", at = @At("HEAD"),
            cancellable = true, require = 0)
    private static void narrate$skipViewerMovement(TickEvent.ClientTickEvent event, CallbackInfo callback) {
        if (NarrateClient.target() != null) callback.cancel();
    }
}
