package com.cdp.narrate.mixin;

import com.cdp.narrate.client.HandView;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ItemInHandRenderer.class)
abstract class HandRendererMixin implements HandView {
    @Shadow(prefix = "shadow$", aliases = "m_109371_", remap = false)
    protected abstract void shadow$renderArmWithItem(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand,
                                                     float swing, ItemStack item, float equip, PoseStack pose,
                                                     MultiBufferSource buffers, int light);

    @Override
    public void narrate$drawHand(AbstractClientPlayer player, InteractionHand hand, ItemStack item, float partial,
                                float swing, float equip, PoseStack pose, MultiBufferSource buffers, int light) {
        shadow$renderArmWithItem(player, partial, player.getViewXRot(partial), hand, swing, item, equip, pose, buffers, light);
    }
}
