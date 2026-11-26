package com.cdp.narrate.mixin;

import com.cdp.codpattern.app.match.service.ModeRoomInteractionService;
import com.cdp.narrate.NarrateServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ModeRoomInteractionService.class, remap = false)
abstract class RoomJoinMixin {
    @Inject(method = "joinRoom", at = @At("HEAD"), cancellable = true)
    private static void narrate$leaveDesk(ServerPlayer player, String room, String team,
                                          CallbackInfoReturnable<ModeRoomInteractionService.JoinResult> result) {
        if (NarrateServer.blocksPlayingJoin(player)) {
            result.setReturnValue(new ModeRoomInteractionService.JoinResult(false, room, "NARRATE_ACTIVE",
                    Component.translatable("message.cdp_narrate.leave_before_join").getString()));
        }
    }

    @Inject(method = "joinRoom", at = @At("RETURN"))
    private static void narrate$completeTeamJoin(ServerPlayer player, String room, String team,
                                                  CallbackInfoReturnable<ModeRoomInteractionService.JoinResult> result) {
        if (result.getReturnValue().success()) NarrateServer.completePlayingJoin(player);
    }
}
