package com.cdp.narrate.client;

import com.cdp.narrate.NarrateMod;
import com.cdp.narrate.NarrateNetwork;
import com.cdp.narrate.NarrateNetwork.Actor;
import com.cdp.narrate.NarrateNetwork.Broadcast;
import com.cdp.narrate.NarrateNetwork.Terrain;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class TacticalMap {
    // Combine adjacent network tiles so an overview needs only one draw per 512 × 512 blocks.
    private static final int PAGE_SIZE = 512;
    private static final int ALLY = 0xFF66D7EB, ENEMY = 0xFFFF776B, INK = 0xFF131C24;
    private static final Map<UUID, Actor> previousActors = new HashMap<>();
    private static Raster visible;
    private static Raster pending;

    private record Page(int x, int z, int width, int height, ResourceLocation id, DynamicTexture texture) {
        static Page create(int ceiling, int x, int z, int width, int height) {
            var id = NarrateMod.id("room_map/" + ceiling + "/" + x + "_" + z);
            var texture = new DynamicTexture(new NativeImage(width, height, true));
            texture.setFilter(false, false);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            return new Page(x, z, width, height, id, texture);
        }
    }

    private static final class Raster {
        private final int ceiling, width, height;
        private final long tileCount;
        private final Map<Long, Page> pages = new HashMap<>();
        private final Set<Long> tiles = new HashSet<>();

        Raster(int ceiling, int width, int height) {
            this.ceiling = ceiling;
            this.width = width;
            this.height = height;
            tileCount = (long) ((width - 1) / NarrateNetwork.TILE_SIZE + 1)
                    * ((height - 1) / NarrateNetwork.TILE_SIZE + 1);
        }

        void load(Terrain tile) {
            if (!tiles.add(key(tile.offsetX(), tile.offsetZ()))) return;
            int x = tile.offsetX() / PAGE_SIZE * PAGE_SIZE, z = tile.offsetZ() / PAGE_SIZE * PAGE_SIZE;
            var page = pages.computeIfAbsent(key(x, z), unused -> Page.create(ceiling, x, z,
                    Math.min(PAGE_SIZE, width - x), Math.min(PAGE_SIZE, height - z)));
            int u = tile.offsetX() - x, v = tile.offsetZ() - z;
            var image = page.texture().getPixels();
            for (int row = 0; row < tile.height(); row++) {
                for (int col = 0; col < tile.width(); col++) {
                    int argb = tile.pixels()[row * tile.width() + col];
                    int abgr = argb & 0xFF00FF00 | (argb & 255) << 16 | argb >>> 16 & 255;
                    image.setPixelRGBA(u + col, v + row, abgr);
                }
            }
            page.texture().bind();
            image.upload(0, u, v, u, v, tile.width(), tile.height(), false, false);
        }

        boolean complete() { return tiles.size() == tileCount; }

        void release() {
            var textures = Minecraft.getInstance().getTextureManager();
            for (var page : pages.values()) textures.release(page.id());
        }

        private static long key(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }
    }

    private TacticalMap() {}

    record Layout(int left, int top, int width, int height, boolean follow, Actor watched) {}

    static void setPrevious(Broadcast previous) {
        previousActors.clear();
        if (previous != null) {
            for (var team : previous.teams()) {
                for (var actor : team.actors()) previousActors.put(actor.player(), actor);
            }
        }
    }

    static void load(Broadcast frame, Terrain tile) {
        int mapWidth = Mth.ceil(frame.minX() + frame.width()) - Mth.floor(frame.minX());
        int mapHeight = Mth.ceil(frame.minZ() + frame.depth()) - Mth.floor(frame.minZ());
        int size = NarrateNetwork.TILE_SIZE;
        if (tile.width() != Math.min(size, mapWidth - tile.offsetX())
                || tile.height() != Math.min(size, mapHeight - tile.offsetZ())) return;
        if (visible == null) visible = new Raster(tile.ceiling(), mapWidth, mapHeight);
        if (visible.ceiling == tile.ceiling()) {
            if (!visible.complete()) visible.load(tile);
            return;
        }
        // Keep the last visible floor while its replacement arrives. Initial terrain can appear incrementally.
        if (pending == null || pending.ceiling != tile.ceiling()) {
            if (pending != null) pending.release();
            pending = new Raster(tile.ceiling(), mapWidth, mapHeight);
        }
        pending.load(tile);
        if (pending.complete()) {
            visible.release();
            visible = pending;
            pending = null;
        }
    }

    static void clearTexture() {
        if (visible != null) visible.release();
        if (pending != null) pending.release();
        visible = pending = null;
        MapLayer.release();
    }

    static Layout layout(Broadcast data, int width, int height) {
        Actor watched = data.free() || data.view() == null ? null : NarrateHud.findActor(data, data.view().target());
        boolean follow = watched != null && watched.entity() >= 0 && BroadcastOption.mapMode() == BroadcastOption.MapMode.FOLLOW;
        int side = Mth.clamp(Math.round(Math.min(width * .25f, height * .42f)), 100, 134);
        return new Layout(11, height - side - 7, side, side, follow, watched);
    }

    private record Position(double x, double z, float yaw) {}

    private static Position position(Actor actor, float blend) {
        Actor old = previousActors.get(actor.player());
        if (old == null || old.entity() != actor.entity() || old.alive() != actor.alive()) {
            return new Position(actor.x(), actor.z(), actor.yaw());
        }
        return new Position(Mth.lerp((double) blend, old.x(), actor.x()), Mth.lerp((double) blend, old.z(), actor.z()),
                Mth.rotLerp(blend, old.yaw(), actor.yaw()));
    }

    static void draw(GuiGraphics g, Broadcast data, Layout layout, float hudScale) {
        MapLayer.draw(g, layout, hudScale, () -> drawContent(g, data, layout));
    }

    private static void drawContent(GuiGraphics g, Broadcast data, Layout layout) {
        int x = layout.left(), top = layout.top(), w = layout.width(), h = layout.height();
        int left = x + 9, upper = top + 15, side = w - 18;
        int right = left + side, bottom = upper + side;
        double cx = (left + right) * .5, cy = (upper + bottom) * .5;
        var font = Minecraft.getInstance().font;
        NarrateHud.panel(g, x, top, w, h);
        g.drawString(font, label(layout.follow() ? "map_follow" : "map_overview"), left, top + 4, 0xFFF4F6F6, false);
        if (!layout.follow()) g.drawString(font, "N", right - font.width("N"), top + 4, 0xFFB8C7CE, false);
        g.fill(left, upper, right, bottom, INK);

        float blend = NarrateClient.interpolation();
        Actor watched = layout.watched();
        Position anchor = watched == null ? null : position(watched, blend);
        MapProjection projection = layout.follow()
                ? MapProjection.follow(anchor.x(), anchor.z(), anchor.yaw(), side, side, Math.max(data.width(), data.depth()))
                : MapProjection.overview(data, side - 10, side - 10);
        MapLayer.clip(g, layout, left, upper, side);
        if (visible != null) {
            drawTerrain(g, projection, data, cx, cy, side);
        } else {
            g.drawCenteredString(font, label("map_loading"), (int) cx, upper + 4, 0xFFB8C7CE);
        }
        for (int i = 0; i < data.teams().size(); i++) {
            var team = data.teams().get(i);
            boolean enemy = layout.follow() && !team.key().equals(data.view().team());
            int tint = layout.follow() ? (enemy ? ENEMY : ALLY) : 0xFF000000 | NarrateHud.teamColor(i);
            for (Actor actor : team.actors()) {
                if (actor == watched || actor.entity() < 0 || actor.blockY() > data.eyeBlockY()) continue;
                Position pos = position(actor, blend);
                double px = cx + projection.x(pos.x(), pos.z()), py = cy + projection.y(pos.x(), pos.z());
                if (px < left || px >= right || py < upper || py >= bottom) continue;
                marker(g, Mth.floor(px), Mth.floor(py), actor.alive() ? tint : 0xFF76828B, enemy);
            }
        }
        if (watched != null && watched.entity() >= 0) {
            double px = cx + projection.x(anchor.x(), anchor.z()), py = cy + projection.y(anchor.x(), anchor.z());
            drawArrow(g, px, py, layout.follow() ? 0 : anchor.yaw() + 180f);
        }
        MapLayer.endClip(g);
        g.renderOutline(left - 1, upper - 1, side + 2, side + 2, 0xFF50616D);
    }

    private static void drawTerrain(GuiGraphics g, MapProjection p, Broadcast data, double cx, double cy, int side) {
        int originX = Mth.floor(data.minX()), originZ = Mth.floor(data.minZ());
        var pose = g.pose();
        for (var page : visible.pages.values()) {
            double x = originX + page.x(), z = originZ + page.z();
            double midX = x + page.width() / 2d, midZ = z + page.height() / 2d;
            double reach = (side + Math.hypot(page.width(), page.height()) * p.pixelsPerBlock) / 2;
            if (Math.abs(p.x(midX, midZ)) > reach || Math.abs(p.y(midX, midZ)) > reach) continue;
            pose.pushPose();
            pose.translate(cx + p.x(x, z), cy + p.y(x, z), 0);
            pose.mulPose(Axis.ZP.rotationDegrees(p.rotationDegrees));
            pose.scale((float) p.pixelsPerBlock, (float) p.pixelsPerBlock, 1);
            g.blit(page.id(), 0, 0, page.width(), page.height(), 0, 0,
                    page.width(), page.height(), page.width(), page.height());
            pose.popPose();
        }
    }

    private static void marker(GuiGraphics g, int x, int y, int tint, boolean diamond) {
        if (diamond) {
            g.fill(x - 1, y - 3, x + 2, y + 4, INK);
            g.fill(x - 3, y - 1, x + 4, y + 2, INK);
            g.fill(x, y - 2, x + 1, y + 3, tint);
            g.fill(x - 1, y - 1, x + 2, y + 2, tint);
            g.fill(x - 2, y, x + 3, y + 1, tint);
        } else {
            g.fill(x - 2, y - 2, x + 3, y + 3, INK);
            g.fill(x - 1, y - 1, x + 2, y + 2, tint);
        }
    }

    private static void drawArrow(GuiGraphics g, double x, double y, float angle) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
        for (int row = 0; row < 7; row++) {
            int half = row / 2;
            g.fill(-half - 1, row - 4, half + 2, row - 2, INK);
            g.fill(-half, row - 4, half + 1, row - 3, 0xFFFFFFFF);
        }
        pose.popPose();
    }

    private static Component label(String key) { return Component.translatable("hud.cdp_narrate." + key); }
}
