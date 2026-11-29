package com.cdp.narrate.client;

import com.cdp.codpattern.client.gui.screen.ModeRoomScreen;
import com.cdp.narrate.NarrateMod;
import com.cdp.narrate.NarrateNetwork;
import com.cdp.narrate.NarrateNetwork.*;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.simple.SimpleChannel;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

@Mod.EventBusSubscriber(modid = NarrateMod.ID, value = Dist.CLIENT)
public final class NarrateClient {
    private static final ResourceLocation HUD = NarrateMod.id("broadcast_hud");
    private static final KeyMapping TEAM = key("team", GLFW.GLFW_KEY_LEFT_BRACKET);
    private static final KeyMapping FREE = key("free", GLFW.GLFW_KEY_RIGHT_BRACKET);
    private static final KeyMapping LEAVE = key("leave", GLFW.GLFW_KEY_BACKSLASH);
    private static final KeyMapping PANEL = key("panel", GLFW.GLFW_KEY_F8);
    private static final Deque<TimedNotice> KILLS = new ArrayDeque<>();
    private static final Deque<TimedNotice> STREAKS = new ArrayDeque<>();

    private static Broadcast frame;
    private static Broadcast previous;
    private static long updated;
    private static Seats lobby;
    private static String selectedRoom;
    private static long lastPreview;
    private static CameraType earlierCamera;

    private NarrateClient() {}

    public record TimedNotice(Notice data, long time) {}

    private static KeyMapping key(String action, int glfw) {
        return new KeyMapping("key.cdp_narrate." + action, InputConstants.Type.KEYSYM, glfw, "key.categories.cdp_narrate");
    }

    public static boolean channelPresent(SimpleChannel channel) {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && channel.isRemotePresent(connection.getConnection());
    }

    public static boolean active() { return frame != null; }
    public static String broadcastRoom() { return frame == null ? null : frame.room(); }
    static Broadcast frame() { return frame; }
    static Broadcast previous() { return previous; }
    static float interpolation() { return Math.min(1, (Util.getMillis() - updated) / 100f); }
    static List<TimedNotice> kills() { return List.copyOf(KILLS); }
    static List<TimedNotice> streaks() { return List.copyOf(STREAKS); }

    public static AbstractClientPlayer target() {
        if (frame == null || frame.free() || frame.view() == null) return null;
        var level = Minecraft.getInstance().level;
        Player player = level == null ? null : level.getPlayerByUUID(frame.view().target());
        return player instanceof AbstractClientPlayer client ? client : null;
    }

    public static void receive(Broadcast incoming) {
        if (incoming.room().isEmpty()) {
            resetView();
            return;
        }
        var client = Minecraft.getInstance();
        if (frame == null || !frame.room().equals(incoming.room())) {
            resetView();
            earlierCamera = client.options.getCameraType();
            if (client.screen instanceof ModeRoomScreen) client.setScreen(null);
        }

        previous = frame;
        TacticalMap.setPrevious(previous);
        frame = incoming;
        BroadcastHighlights.update(incoming.teams());
        updated = Util.getMillis();
        if (!incoming.free()) client.options.setCameraType(CameraType.FIRST_PERSON);
        useCamera();
    }

    public static void receive(Seats update) { lobby = update; }

    public static void receive(Terrain terrain) {
        if (frame != null && frame.room().equals(terrain.room()) && frame.mapCeiling() == terrain.ceiling())
            TacticalMap.load(frame, terrain);
    }

    public static void receive(Notice notice) {
        if (frame == null || !frame.room().equals(notice.room())) return;
        var queue = notice.reward() == null ? KILLS : STREAKS;
        queue.addFirst(new TimedNotice(notice, Util.getMillis()));
        while (queue.size() > 5) queue.removeLast();
    }

    public static void receive(CameraCue cue) {
        if (frame != null && !frame.free() && frame.view() != null && frame.view().target().equals(cue.player())) {
            NarrateCamera.cue(cue);
        }
    }

    public static void preview(String room) {
        selectedRoom = room;
        if (room == null || room.isBlank() || !NarrateNetwork.available()) return;
        long now = Util.getMillis();
        if (now - lastPreview < 150) return;
        if (lobby != null && lobby.room().equals(room) && now - lastPreview < 1000) return;
        lastPreview = now;
        NarrateNetwork.request(Action.PREVIEW, room);
    }

    public static Seats seats() {
        return lobby != null && lobby.room().equals(selectedRoom) ? lobby : null;
    }

    private static void useCamera() {
        if (frame == null) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) return;
        var target = target();
        var desired = target == null ? client.player : target;
        if (client.getCameraEntity() != desired) client.setCameraEntity(desired);
    }

    private static void resetView() {
        var client = Minecraft.getInstance();
        if (frame != null && client.player != null) client.setCameraEntity(client.player);
        if (earlierCamera != null) client.options.setCameraType(earlierCamera);
        earlierCamera = null;
        frame = previous = null;
        if (client.screen instanceof BroadcastControlScreen) client.setScreen(null);
        BroadcastHighlights.update(List.of());
        TacticalMap.clearTexture();
        TacticalMap.setPrevious(null);
        NarrateCamera.clear();
        KILLS.clear();
        STREAKS.clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetView();
        lobby = null;
        selectedRoom = null;
        lastPreview = 0;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (frame == null) {
            while (TEAM.consumeClick()) {}
            while (FREE.consumeClick()) {}
            while (LEAVE.consumeClick()) {}
            while (PANEL.consumeClick()) {}
            return;
        }
        useCamera();
        NarrateCamera.tickAnimation();
        var client = Minecraft.getInstance();
        if (!frame.free() && client.options.getCameraType() != CameraType.FIRST_PERSON)
            client.options.setCameraType(CameraType.FIRST_PERSON);
        long now = Util.getMillis();
        KILLS.removeIf(notice -> now - notice.time() > 5600);
        STREAKS.removeIf(notice -> now - notice.time() > 4500);
        if (client.screen != null) return;
        if (PANEL.consumeClick()) {
            client.setScreen(new BroadcastControlScreen());
            return;
        }
        if (TEAM.consumeClick()) NarrateNetwork.request(Action.TEAM, "");
        if (FREE.consumeClick()) NarrateNetwork.request(Action.FREE, "");
        if (LEAVE.consumeClick()) NarrateNetwork.request(Action.LEAVE, "");
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouse(InputEvent.MouseButton.Pre event) {
        if (frame == null || Minecraft.getInstance().screen != null) return;
        if (PANEL.matchesMouse(event.getButton())) {
            if (event.getAction() == GLFW.GLFW_PRESS) Minecraft.getInstance().setScreen(new BroadcastControlScreen());
            event.setCanceled(true);
            return;
        }
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (event.getAction() == GLFW.GLFW_PRESS) NarrateNetwork.request(Action.NEXT, "");
            event.setCanceled(true);
        } else if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void hidePlayerHud(RenderGuiOverlayEvent.Pre event) {
        if (frame == null) return;
        var id = event.getOverlay().id();
        if (id.equals(HUD)) return;
        if (NativeModeHud.drawOverlay(event)) {
            event.setCanceled(true);
            return;
        }
        if (id.getNamespace().equals("minecraft") && switch (id.getPath()) {
            case "subtitles", "debug_text" -> true;
            case "chat_panel" -> Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.ChatScreen;
            default -> false;
        }) return;
        event.setCanceled(true);
    }

    static KeyMapping teamKey() { return TEAM; }
    static KeyMapping freeKey() { return FREE; }
    static KeyMapping leaveKey() { return LEAVE; }
    static KeyMapping panelKey() { return PANEL; }

    @Mod.EventBusSubscriber(modid = NarrateMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) {
            event.register(TEAM);
            event.register(FREE);
            event.register(LEAVE);
            event.register(PANEL);
        }

        @SubscribeEvent public static void overlay(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("broadcast_hud", (gui, graphics, partial, width, height) -> {
                if (frame != null && !Minecraft.getInstance().options.hideGui)
                    NarrateHud.draw(graphics, frame, width, height);
            });
        }
    }
}
