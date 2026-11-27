package com.cdp.narrate.mixin;

import com.cdp.narrate.client.BroadcastHighlights;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class BroadcastOutlineMixin {
    @Inject(method = {"shouldEntityAppearGlowing(Lnet/minecraft/world/entity/Entity;)Z",
            "m_91314_(Lnet/minecraft/world/entity/Entity;)Z"}, at = @At("RETURN"), cancellable = true, remap = false)
    private void narrate$highlightPlayer(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() && BroadcastHighlights.includes(entity)) result.setReturnValue(true);
    }
}
