package com.cdp.narrate.mixin;

import com.cdp.narrate.client.NarrateCamera;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "com.raiiiden.taczadditions.client.GunTuckHandler", remap = false)
abstract class GunTuckHandlerMixin {
    @ModifyVariable(method = "calculateTarget(Lnet/minecraft/world/entity/LivingEntity;FF)F",
            at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private static LivingEntity narrate$useWatchedPlayer(LivingEntity shooter) {
        return NarrateCamera.gunCollisionActor(shooter);
    }
}
