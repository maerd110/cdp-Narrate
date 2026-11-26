package com.cdp.narrate.mixin;

import com.cdp.codpattern.client.gui.GuiTextHelper;
import com.cdp.narrate.client.NarrateClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.cdp.codpattern.client.gui.screen.match.ModeRoomRosterRenderer", remap = false)
abstract class RosterDisplayMixin {
    @Shadow private int height;
    @Unique private int narrate$width;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void narrate$measure(int width, String gameType, java.util.Map<?, ?> players, CallbackInfo callback) {
        narrate$width = width;
    }

    @Inject(method = "height", at = @At("RETURN"), cancellable = true)
    private void narrate$height(CallbackInfoReturnable<Integer> result) {
        var data = NarrateClient.seats();
        if (data != null) result.setReturnValue(result.getReturnValue() + narrate$height(data.names().size()));
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void narrate$roster(GuiGraphics g, Minecraft client, int x, int y, int minY, int maxY, float alpha,
                                CallbackInfo callback) {
        var data = NarrateClient.seats();
        if (data == null) return;
        int gap = Math.max(4, GuiTextHelper.referenceScaled(8));
        int top = y + height + gap, row = narrate$row(), bottom = top + row;
        if (top >= maxY || top + narrate$height(data.names().size()) <= minY) return;
        int width = Math.max(42, (narrate$width - gap) / 2);
        int background = Math.round(130 * alpha) << 24 | 0x343F49;
        int text = Math.round(255 * alpha) << 24 | 0xCCD5DD;
        if (bottom > minY) {
            g.fill(x, Math.max(top, minY), x + width, Math.min(bottom, maxY), background);
            g.fill(x, Math.max(top, minY), x + 2, Math.min(bottom, maxY), text);
            GuiTextHelper.drawReferenceString(g, client.font, Component.translatable("screen.cdp_narrate.seat")
                    .append("  " + data.names().size()), x + gap, top + 2, text, false);
        }

        int line = bottom;
        var names = data.names().isEmpty() ? java.util.List.of(Component.translatable("screen.cdp_narrate.empty").getString()) : data.names();
        for (String name : names) {
            if (line >= maxY) break;
            if (line + row > minY)
                GuiTextHelper.drawReferenceEllipsizedString(g, client.font, name, x + gap, line + 2,
                        width - gap * 2, text, false);
            line += row;
        }
    }

    @Unique private static int narrate$row() {
        return Math.max(10, GuiTextHelper.referenceLineHeight(Minecraft.getInstance().font) + 4);
    }

    @Unique private static int narrate$height(int players) {
        return Math.max(4, GuiTextHelper.referenceScaled(8)) + (1 + Math.max(1, players)) * narrate$row();
    }
}
