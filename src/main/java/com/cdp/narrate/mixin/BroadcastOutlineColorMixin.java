package com.cdp.narrate.mixin;

import com.cdp.narrate.client.BroadcastHighlights;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
abstract class BroadcastOutlineColorMixin {
    @Group(name = "narrate$outlineColor", min = 1, max = 1)
    @Redirect(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getTeamColor()I"), remap = false, require = 0)
    private int narrate$outlineColor(Entity entity) {
        return BroadcastHighlights.outlineColor(entity);
    }

    @Group(name = "narrate$outlineColor", min = 1, max = 1)
    @Redirect(method = "m_109599_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;m_19876_()I"), remap = false, require = 0)
    private int narrate$srgOutlineColor(Entity entity) {
        return BroadcastHighlights.outlineColor(entity);
    }
}
