package com.cdp.narrate.mixin;

import com.cdp.codpattern.app.match.model.ModeRuntimeStateSnapshot;
import com.cdp.codpattern.client.ClientMatchState;
import com.cdp.codpattern.client.ClientModeRuntimeState;
import com.cdp.narrate.client.NarrateClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Optional;

@Pseudo
@Mixin(targets = "com.cdp.codpattern.snd.client.SndC4Countdown", remap = false)
abstract class SndCountdownMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/cdp/codpattern/snd/client/SndBombClientInput;snapshot()Ljava/util/Optional;"), require = 0)
    private static Optional<ModeRuntimeStateSnapshot> narrate$countdownState() {
        String room = NarrateClient.broadcastRoom();
        if (room == null) room = ClientMatchState.roomContextName();
        if (room == null || !room.startsWith("searchanddestroy|")) return Optional.empty();
        String expectedRoom = room;
        return ClientModeRuntimeState.snapshot(room).filter(snapshot -> snapshot.roomKey().equals(expectedRoom));
    }
}
