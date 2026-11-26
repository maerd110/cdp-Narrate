package com.cdp.narrate.mixin;

import com.cdp.codpattern.client.gui.GuiTextHelper;
import com.cdp.codpattern.client.gui.refit.ModeRoomActionButton;
import com.cdp.codpattern.client.gui.screen.ModeRoomScreen;
import com.cdp.codpattern.client.gui.screen.match.ModeRoomActionController;
import com.cdp.codpattern.client.gui.screen.match.ModeRoomSessionState;
import com.cdp.codpattern.network.handler.ClientPacketHandler;
import com.cdp.narrate.NarrateNetwork;
import com.cdp.narrate.client.NarrateClient;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ModeRoomScreen.class, remap = false)
abstract class RoomScreenMixin extends Screen {
    @Shadow @Final private ModeRoomSessionState roomState;
    @Shadow @Final private ModeRoomActionController actionController;
    @Shadow private int rightPanelX;
    @Shadow private int rightPanelY;
    @Shadow private int rightPanelWidth;
    @Shadow private int rightPanelHeight;
    @Shadow private int actionTopY;
    @Shadow private boolean compact;
    @Shadow private boolean detailsOpen;
    @Shadow private String displayedRoomKey() { throw new AssertionError(); }

    @Unique private ModeRoomActionButton narrate$button;

    protected RoomScreenMixin(Component title) { super(title); }

    @Inject(method = "addButtons", at = @At("TAIL"))
    private void narrate$addButton(CallbackInfo callback) {
        narrate$button = addRenderableWidget(new ModeRoomActionButton(0, 0, 0, 0,
                Component.translatable("screen.cdp_narrate.join"), button -> {
                    var seats = NarrateClient.seats();
                    String room = displayedRoomKey();
                    if (room != null && seats != null) NarrateNetwork.request(room.equals(seats.ownRoom())
                            ? NarrateNetwork.Action.LEAVE : NarrateNetwork.Action.JOIN, room);
                }, 0xFFAEB9C3));
        narrate$button.visible = false;
    }

    @Inject(method = "layoutActions", at = @At("RETURN"))
    private void narrate$positionButton(CallbackInfo callback) {
        if (narrate$button == null) return;
        String room = displayedRoomKey();
        boolean supported = NarrateNetwork.available() && (!compact || detailsOpen);
        NarrateClient.preview(supported ? room : null);
        var seats = NarrateClient.seats();
        boolean seated = room != null && seats != null && room.equals(seats.ownRoom());
        boolean playingHere = room != null && room.equals(roomState.joinedRoom());
        narrate$button.visible = supported && (playingHere || seated);
        if (!narrate$button.visible) return;
        narrate$button.active = !actionController.hasPendingAction() && seats != null && (seated || seats.canJoin());
        narrate$button.setMessage(Component.translatable(seated ? "screen.cdp_narrate.leave" : "screen.cdp_narrate.join"));

        int inset = GuiTextHelper.referenceScaled(8);
        int gap = Math.max(3, GuiTextHelper.referenceScaled(5));
        int height = Math.max(14, GuiTextHelper.referenceScaled(20));
        int boxWidth = Math.max(40, (rightPanelWidth - inset * 2 - gap) / 2);
        actionTopY -= height + gap + (actionTopY == rightPanelY + rightPanelHeight ? inset : 0);
        narrate$button.setX(rightPanelX + inset);
        narrate$button.setY(actionTopY);
        narrate$button.setWidth(boxWidth);
        narrate$button.setHeight(height);
    }

    @Inject(method = "handleLeaveResult", at = @At("HEAD"), cancellable = true)
    private void narrate$clearStaleMembership(boolean success, String room, String code, String message, CallbackInfo callback) {
        if (success || !"NOT_IN_ROOM".equals(code) || !NarrateNetwork.available() || roomState.joinedRoom() == null) return;
        String staleRoom = roomState.joinedRoom();
        callback.cancel();
        ClientPacketHandler.handleLeaveRoomResult(true, staleRoom, "", "");
    }
}
