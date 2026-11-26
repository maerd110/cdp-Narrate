package com.cdp.narrate.mixin;

import com.cdp.codpattern.app.match.runtime.roster.RoomRosterSyncCoordinator;
import com.cdp.narrate.NarrateServer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RoomRosterSyncCoordinator.class, remap = false)
abstract class RosterSnapshotMixin {
    @Shadow @Final private RoomRosterSyncCoordinator.Source<?> source;

    @Inject(method = "requestPreview", at = @At("HEAD"), cancellable = true)
    private void narrate$roster(Object requester, CallbackInfo callback) {
        if (!NarrateServer.collectingRoster(requester, source.roomKey())) return;
        NarrateServer.captureRoster(source.rosterSnapshot());
        callback.cancel();
    }
}
