package com.cdp.narrate.mixin;

import com.cdp.narrate.NarrateServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.cdp.control.ControlMatchResult", remap = false)
abstract class ControlResultMixin {
    @Shadow public abstract String mapName();
    @Shadow abstract void send(ServerPlayer player);
    @Unique private boolean narrate$relayed;

    @Inject(method = "send", at = @At("HEAD"))
    private void narrate$relay(ServerPlayer recipient, CallbackInfo callback) {
        if (narrate$relayed) return;
        narrate$relayed = true;
        NarrateServer.controlResultViewers(recipient, mapName()).forEach(this::send);
    }
}
