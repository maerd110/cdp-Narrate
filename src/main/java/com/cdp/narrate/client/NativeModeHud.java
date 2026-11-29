package com.cdp.narrate.client;

import com.cdp.narrate.NarrateMod;
import com.cdp.narrate.NarrateNetwork.Broadcast;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;

@Mod.EventBusSubscriber(modid = NarrateMod.ID, value = Dist.CLIENT)
public final class NativeModeHud {
    private static Broadcast rendering;
    private static boolean sndPresentationResolved;
    private static Method sndOpening, sndResult, sndDrawResult;
    private static boolean sndWorldModelResolved;
    private static Method sndWorldModel;

    private NativeModeHud() {}

    public static Broadcast rendering() { return rendering; }

    public static boolean usesBroadcastPlayerCard() {
        return rendering != null && rendering.view() != null && !rendering.free()
                && BroadcastOption.HUD.enabled() && BroadcastOption.PLAYER_CARD.enabled();
    }

    private enum Mode {
        HARDPOINT("hardpoint", "codpattern_hardpoint", "hardpoint", "hill_markers",
                "com.cdp.codpattern.hardpoint.client.HardpointMarkers", "render"),
        SND("searchanddestroy", "codpattern_snd", "round_status", "",
                "com.cdp.codpattern.snd.client.SndBombWorldMarkers", "render"),
        CONTROL("control", "cdp_control", "control_hud", "",
                "com.cdp.control.ControlObjectiveMarkers", "onRenderLevel");

        final String prefix, namespace, overlay, markers;
        final String markerClass, markerMethod;
        boolean markerResolved;
        Method marker;

        Mode(String mode, String namespace, String overlay, String markers, String markerClass, String markerMethod) {
            this.prefix = mode + "|";
            this.namespace = namespace;
            this.overlay = overlay;
            this.markers = markers;
            this.markerClass = markerClass;
            this.markerMethod = markerMethod;
        }

        boolean owns(ResourceLocation id) {
            return id.getNamespace().equals(namespace) && (id.getPath().equals(overlay) || id.getPath().equals(markers));
        }

        void drawMarkers(RenderLevelStageEvent event) {
            if (!markerResolved) {
                markerResolved = true;
                try {
                    marker = Class.forName(markerClass).getMethod(markerMethod, RenderLevelStageEvent.class);
                } catch (ReflectiveOperationException failure) {
                    LogUtils.getLogger().warn("Cannot find {} objective markers", namespace, failure);
                }
            }
            if (marker != null) {
                try {
                    marker.invoke(null, event);
                } catch (ReflectiveOperationException failure) {
                    LogUtils.getLogger().warn("Cannot draw {} objective markers", namespace, failure);
                    marker = null;
                }
            }
        }
    }

    private static Mode mode(Broadcast data) {
        if (data == null) return null;
        for (var mode : Mode.values()) if (data.room().startsWith(mode.prefix)) return mode;
        return null;
    }

    static boolean hasMode(Broadcast data) { return mode(data) != null; }

    static boolean drawOverlay(RenderGuiOverlayEvent.Pre event) {
        var data = NarrateClient.frame();
        var mode = mode(data);
        var id = event.getOverlay().id();
        if (mode == null || !mode.owns(id)) return false;
        if (mode == Mode.HARDPOINT && id.getPath().equals(mode.overlay) && data.phase().equals("PLAYING")) return true;
        var client = Minecraft.getInstance();
        if (client.options.hideGui || client.screen != null || client.getOverlay() != null) return true;
        var graphics = event.getGuiGraphics();
        var pose = graphics.pose();
        pose.pushPose();
        try {
            rendering = data;
            event.getOverlay().overlay().render((ForgeGui) client.gui, graphics, event.getPartialTick(),
                    event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight());
        } finally {
            rendering = null;
            pose.popPose();
        }
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void drawSndPresentation(RenderGuiEvent.Post event) {
        var data = NarrateClient.frame();
        if (mode(data) != Mode.SND) return;
        var client = Minecraft.getInstance();
        if (client.options.hideGui || client.screen != null || client.getOverlay() != null) return;
        if (!sndPresentationResolved) {
            sndPresentationResolved = true;
            try {
                var opening = Class.forName("com.cdp.codpattern.snd.hud.SndOpeningHud");
                sndOpening = opening.getMethod("render", float.class);
                var result = Class.forName("com.cdp.codpattern.snd.hud.SndRoundResultHud");
                sndResult = result.getMethod("visibleResult");
                sndDrawResult = result.getMethod("render", com.cdp.codpattern.app.match.model.ModeRuntimeStateSnapshot.class, float.class);
            } catch (ReflectiveOperationException failure) {
                LogUtils.getLogger().warn("Cannot find the installed S&D add-on's opening or result display", failure);
            }
        }
        if (sndOpening == null || sndDrawResult == null) return;
        try {
            rendering = data;
            var result = (java.util.Optional<?>) sndResult.invoke(null);
            if (result.isPresent()) sndDrawResult.invoke(null, result.get(), event.getPartialTick());
            else sndOpening.invoke(null, event.getPartialTick());
        } catch (ReflectiveOperationException failure) {
            LogUtils.getLogger().warn("Cannot draw the installed S&D add-on's opening or result display", failure);
            sndOpening = null;
        } finally {
            rendering = null;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void drawWorldMarkers(RenderLevelStageEvent event) {
        var data = NarrateClient.frame();
        var mode = mode(data);
        if (mode == null) return;
        boolean model = event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && mode == Mode.SND;
        if (!model && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) return;
        try {
            rendering = data;
            if (model) drawSndWorldModel(event);
            else mode.drawMarkers(event);
        } finally {
            rendering = null;
        }
    }

    private static void drawSndWorldModel(RenderLevelStageEvent event) {
        if (!sndWorldModelResolved) {
            sndWorldModelResolved = true;
            try {
                var renderer = Class.forName("com.cdp.codpattern.snd.client.render.SndC4WorldRenderer");
                sndWorldModel = renderer.getMethod("render", RenderLevelStageEvent.class);
            } catch (ReflectiveOperationException failure) {
                LogUtils.getLogger().warn("Cannot find the installed S&D add-on's bomb model renderer", failure);
            }
        }
        if (sndWorldModel == null) return;
        try {
            sndWorldModel.invoke(null, event);
        } catch (ReflectiveOperationException failure) {
            LogUtils.getLogger().warn("Cannot draw the installed S&D add-on's bomb model", failure);
            sndWorldModel = null;
        }
    }
}
