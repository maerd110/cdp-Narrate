package com.cdp.narrate.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

public interface HandView {
    void narrate$drawHand(AbstractClientPlayer player, InteractionHand hand, ItemStack item, float partial,
                           float swing, float equip, PoseStack pose, MultiBufferSource buffers, int light);
}
