package com.cdp.narrate.mixin;

import com.cdp.codpattern.client.ClientMatchState;
import com.cdp.codpattern.fpsmatch.room.PlayerInfo;
import com.cdp.narrate.client.NativeModeHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ClientMatchState.class, remap = false)
abstract class ModeHudContextMixin {
    @Inject(method = "hasRoomContext", at = @At("HEAD"), cancellable = true)
    private static void narrate$hasRoom(CallbackInfoReturnable<Boolean> cir) {
        if (NativeModeHud.rendering() != null) cir.setReturnValue(true);
    }

    @Inject(method = "roomContextName", at = @At("HEAD"), cancellable = true)
    private static void narrate$room(CallbackInfoReturnable<String> cir) {
        var frame = NativeModeHud.rendering();
        if (frame != null) cir.setReturnValue(frame.room());
    }

    @Inject(method = "currentPhase", at = @At("HEAD"), cancellable = true)
    private static void narrate$phase(CallbackInfoReturnable<String> cir) {
        var frame = NativeModeHud.rendering();
        if (frame != null) cir.setReturnValue(frame.phase());
    }

    @Inject(method = "remainingTimeTicks", at = @At("HEAD"), cancellable = true)
    private static void narrate$time(CallbackInfoReturnable<Integer> cir) {
        var frame = NativeModeHud.rendering();
        if (frame != null) cir.setReturnValue(frame.time());
    }

    @Inject(method = "getTeamScore", at = @At("HEAD"), cancellable = true)
    private static void narrate$score(String name, int fallback, CallbackInfoReturnable<Integer> cir) {
        var frame = NativeModeHud.rendering();
        if (frame != null) cir.setReturnValue(frame.teams().stream().filter(team -> team.key().equals(name))
                .findFirst().map(team -> team.score()).orElse(fallback));
    }

    @Inject(method = "teamPlayersSnapshot", at = @At("HEAD"), cancellable = true)
    private static void narrate$roster(CallbackInfoReturnable<java.util.Map<String, java.util.List<PlayerInfo>>> cir) {
        var frame = NativeModeHud.rendering();
        if (frame == null) return;
        var roster = new java.util.LinkedHashMap<String, java.util.List<PlayerInfo>>();
        for (var team : frame.teams()) {
            roster.put(team.key(), team.actors().stream().map(actor ->
                    new PlayerInfo(actor.player(), actor.name(), false, actor.kills(), actor.deaths(),
                            0, actor.alive(), false, 0)).toList());
        }
        cir.setReturnValue(roster);
    }
}
