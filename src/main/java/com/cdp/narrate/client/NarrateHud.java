package com.cdp.narrate.client;

import com.cdp.narrate.NarrateMod;
import com.cdp.narrate.NarrateNetwork.*;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class NarrateHud {
    private static final int RED = 0xFF585B;
    private static final int BLUE = 0x50A9FF;
    private static final int WHITE = 0xF4F6F6;
    private static final int MUTED = 0xB8C7CE;
    private static final int LINE = 0x31647482;
    private static final int PANEL = 0xB518222B;
    private static final int[] OTHER_TEAMS = {0xE8C16A, 0x91D3AD, 0xC2A5F0};
    private static final ResourceLocation MAP = NarrateMod.id("room_map");
    private static final int MARGIN = 10;
    private static DynamicTexture terrain;
    private static int rasterWidth, rasterHeight;

    private NarrateHud() {}

    static void loadMap(Terrain data) {
        clearMap();
        var image = new NativeImage(data.width(), data.height(), false);
        for (int i = 0; i < data.pixels().length; i++) {
            int argb = data.pixels()[i];
            int abgr = argb & 0xFF00FF00 | (argb & 255) << 16 | argb >>> 16 & 255;
            image.setPixelRGBA(i % data.width(), i / data.width(), abgr);
        }
        terrain = new DynamicTexture(image);
        terrain.setFilter(false, false);
        Minecraft.getInstance().getTextureManager().register(MAP, terrain);
        rasterWidth = data.width();
        rasterHeight = data.height();
    }

    static void clearMap() {
        if (terrain != null) Minecraft.getInstance().getTextureManager().release(MAP);
        terrain = null;
    }

    static void draw(GuiGraphics graphics, Broadcast data, int width, int height) {
        float scale = Math.min(1, Math.min(width / 425f, height / 244f));
        int w = (int) (width / scale), h = (int) (height / scale);
        graphics.pose().pushPose();
        graphics.pose().scale(scale, scale, 1);
        int headerBottom = drawScoreboard(graphics, data, w);
        int mapTop = drawMap(graphics, data, w, h);
        drawFeeds(graphics, data, w, Math.min(headerBottom + 19, Math.max(headerBottom, mapTop - 86)), mapTop - 4);
        if (data.view() != null && !data.free()) drawPlayer(graphics, data, w, h);
        drawControls(graphics, data, w, h);
        graphics.pose().popPose();
    }

    private static int drawScoreboard(GuiGraphics g, Broadcast data, int width) {
        int middle = width / 2, scoreWidth = Math.min(98, Math.max(65, width / 9));
        int next = 7;
        for (int i = 0; i < data.teams().size(); i += 2) {
            var left = data.teams().get(i);
            var right = i + 1 < data.teams().size() ? data.teams().get(i + 1) : null;
            int limit = middle - scoreWidth - MARGIN - 10;
            int count = Math.max(left.actors().size(), right == null ? 0 : right.actors().size());
            int size = Mth.clamp(limit / Math.max(1, count) - 4, 11, 24);
            int perRow = Math.max(1, limit / (size + 4));
            score(g, left, middle - scoreWidth - 3, next, scoreWidth, true, teamColor(i));
            portraits(g, left, data, middle - scoreWidth - 10, next, size, perRow, true, teamColor(i));
            if (right != null) {
                score(g, right, middle + 3, next, scoreWidth, false, teamColor(i + 1));
                portraits(g, right, data, middle + scoreWidth + 10, next, size, perRow, false, teamColor(i + 1));
            }
            next += Math.max(26, (Math.max(1, count) + perRow - 1) / perRow * (size + 12)) + 4;
            if (next > g.guiHeight() / 4) break;
        }
        int seconds = Math.max(0, (data.time() + 19) / 20);
        String timer = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        g.fill(middle - 20, 35, middle + 20, 48, 0xB1111920);
        g.drawCenteredString(font(), timer, middle, 37, color(WHITE));
        return Math.max(49, next);
    }

    private static void score(GuiGraphics g, Team team, int x, int y, int w, boolean left, int accent) {
        g.drawManaged(() -> {
            for (int col = 0; col < w; col++) {
                float t = col / (float) Math.max(1, w - 1);
                if (!left) t = 1 - t;
                int alpha = Math.round(14 + 241 * t * t);
                g.fill(x + col, y, x + col + 1, y + 26, alpha << 24 | accent);
                g.fill(x + col, y + 25, x + col + 1, y + 26, alpha << 24 | 0xFFFFFF);
            }
        });
        String value = Integer.toString(team.score());
        drawScaled(g, value, left ? x + w - 8 - Math.round(font().width(value) * 1.42f) : x + 8,
                y + 6, 1.42f, color(WHITE));
        String label = Component.translatable(team.label()).getString();
        int space = w - 29;
        label = font().plainSubstrByWidth(label, space);
        g.drawString(font(), label, left ? x + 4 : x + w - 4 - font().width(label), y + 9, color(WHITE), true);
    }

    private static void portraits(GuiGraphics g, Team team, Broadcast data, int edge, int y, int size, int perRow,
                                  boolean left, int tint) {
        int gap = 4, step = size + gap;
        for (int i = 0; i < team.actors().size(); i++) {
            var player = team.actors().get(i);
            int row = i / perRow, col = i % perRow;
            int count = Math.min(perRow, team.actors().size() - row * perRow);
            if (row >= 8) break;
            int x = left ? edge - count * step + col * step : edge + col * step;
            int top = y + row * (size + 12);
            boolean watching = data.view() != null && player.player().equals(data.view().target());
            g.fill(x - 1, top - 1, x + size + 1, top + size + 12, watching ? color(tint) : 0xC029353C);
            g.fill(x, top, x + size, top + size + 11, 0xEE19242D);
            head(g, player.player(), x, top, size, player.alive());
            g.fill(x, top + size - 1, x + size, top + size, player.alive() ? color(tint) : 0xFF66707A);
            String ratio = player.kills() + "/" + player.deaths();
            float textScale = Math.min(.82f, Math.max(.55f, size / (float) Math.max(1, font().width(ratio))));
            drawScaled(g, ratio, x + (size - font().width(ratio) * textScale) / 2, top + size + 2,
                    textScale, color(player.alive() ? WHITE : MUTED));
        }
    }

    private static void head(GuiGraphics g, UUID player, int x, int y, int side, boolean alive) {
        var client = Minecraft.getInstance();
        var connection = client.getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(player);
        var skin = info == null ? DefaultPlayerSkin.getDefaultSkin(player) : info.getSkinLocation();
        PlayerFaceRenderer.draw(g, skin, x, y, side);
        if (!alive) g.fill(x, y, x + side, y + side, 0xBA141921);
    }

    private static int drawMap(GuiGraphics g, Broadcast data, int width, int height) {
        int mapWidth = Mth.clamp(Math.round(width * .2125f), 102, 170);
        int mapHeight = Mth.clamp(Math.round(height * .3125f), 78, 142) - 17;
        int x = MARGIN + 1, top = height - mapHeight - 24, y = top + 17;
        panel(g, x, top, mapWidth, mapHeight + 17);
        g.drawString(font(), label("map"), x + 6, top + 4, color(WHITE), false);
        g.drawString(font(), "N", x + mapWidth - 12, top + 4, color(MUTED), false);
        double aspect = data.width() / data.depth();
        int w = Math.max(1, Math.min(mapWidth - 8, (int) Math.round((mapHeight - 4) * aspect)));
        int h = Math.max(1, Math.min(mapHeight - 4, (int) Math.round((mapWidth - 8) / aspect)));
        int left = x + (mapWidth - w) / 2, upper = y + (mapHeight - h) / 2;
        g.fill(left, upper, left + w, upper + h, 0x8A303C46);
        if (terrain != null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.setColor(1, 1, 1, .81f);
            g.blit(MAP, left, upper, w, h, 0, 0, rasterWidth, rasterHeight, rasterWidth, rasterHeight);
            g.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
        } else g.drawCenteredString(font(), label("map_loading"), left + w / 2, upper + h / 2 - 4, color(MUTED));
        g.enableScissor(left, upper, left + w, upper + h);
        var previous = NarrateClient.previous();
        float blend = NarrateClient.interpolation();
        for (int team = 0; team < data.teams().size(); team++) {
            int accent = teamColor(team);
            for (Actor actor : data.teams().get(team).actors()) {
                if (actor.entity() < 0) continue;
                Actor old = previous == null ? null : findActor(previous, actor.player());
                float px = old == null ? actor.x() : Mth.lerp(blend, old.x(), actor.x());
                float pz = old == null ? actor.z() : Mth.lerp(blend, old.z(), actor.z());
                int dx = left + Mth.clamp((int) ((px - data.minX()) / data.width() * w), 2, Math.max(2, w - 3));
                int dy = upper + Mth.clamp((int) ((pz - data.minZ()) / data.depth() * h), 2, Math.max(2, h - 3));
                boolean selected = data.view() != null && data.view().target().equals(actor.player());
                if (selected) g.renderOutline(dx - 4, dy - 4, 9, 9, 0xFFE8F2F8);
                g.fill(dx - 2, dy - 2, dx + 3, dy + 3, actor.alive() ? 0xE9111920 : 0x7E111920);
                int mark = actor.alive() ? color(accent) : 0x8B000000 | accent;
                g.fill(dx - 1, dy - 1, dx + 2, dy + 2, mark);
                if (actor.alive()) {
                    float yaw = old == null ? actor.yaw() : Mth.rotLerp(blend, old.yaw(), actor.yaw());
                    int tipX = dx + Math.round(-Mth.sin(yaw * Mth.DEG_TO_RAD) * 4);
                    int tipY = dy + Math.round(Mth.cos(yaw * Mth.DEG_TO_RAD) * 4);
                    g.fill(tipX, tipY, tipX + 1, tipY + 1, mark);
                }
            }
        }
        g.disableScissor();
        g.renderOutline(left - 1, upper - 1, w + 2, h + 2, 0x736A7D89);
        return top;
    }

    private static void drawFeeds(GuiGraphics g, Broadcast data, int width, int top, int bottom) {
        int w = Math.min(185, width / 3);
        int middle = top + Math.max(28, (bottom - top) / 2);
        feed(g, data, NarrateClient.streaks(), top, middle - 5, w, true);
        feed(g, data, NarrateClient.kills(), middle, bottom, w, false);
    }

    private static void feed(GuiGraphics g, Broadcast data, List<NarrateClient.TimedNotice> list, int start, int end,
                             int width, boolean streak) {
        int x = MARGIN, rowH = streak ? 18 : 13;
        int y = start;
        long now = Util.getMillis();
        for (var notice : list) {
            if (y + rowH > end) break;
            var entry = notice.data();
            float alpha = Mth.clamp(((streak ? 4500 : 5600) - (now - notice.time())) / 550f, 0, 1);
            int tint = teamColor(data, entry.team());
            g.fill(x, y, x + width, y + rowH - 1, withAlpha(0x16212B, .76f * alpha));
            g.fill(x, y, x + 2, y + rowH - 1, withAlpha(tint, alpha));
            if (streak) {
                rewardIcon(g, entry.reward(), x + 3, y + 1, 15, alpha);
                String reward = Component.translatable("reward." + entry.reward().getNamespace() + "." + entry.reward().getPath()).getString();
                text(g, entry.actor() + "  " + reward, x + 22, y + 5, width - 25, withAlpha(WHITE, alpha));
            } else {
                int half = (width - 24) / 2;
                text(g, entry.actor().isEmpty() ? "—" : entry.actor(), x + 5, y + 2, half,
                        withAlpha(tint, alpha));
                if (entry.item().isEmpty()) g.drawString(font(), "›", x + half + 7, y + 2, withAlpha(MUTED, alpha), false);
                else gunIcon(g, entry.item(), x + half + 5, y + 2, 16, 8, alpha);
                text(g, entry.other(), x + half + 23, y + 2, half - 1,
                        withAlpha(teamColor(data, entry.opponentTeam()), alpha));
            }
            y += rowH;
        }
    }

    private static void drawPlayer(GuiGraphics g, Broadcast data, int width, int height) {
        var view = data.view();
        var player = findActor(data, view.target());
        if (player == null) return;
        int w = Mth.clamp(Math.round(width * .275f), 156, 218);
        int h = 89, x = width - MARGIN - 3 - w, y = height - h - 6;
        int accent = teamColor(data, view.team());
        int rewardsWidth = Math.min(76, w * 2 / 5), div = x + w - rewardsWidth;
        panel(g, x, y, w, h);
        g.fill(x, y, x + w, y + 2, color(accent));
        int p = x + 7;
        Team team = data.teams().stream().filter(candidate -> candidate.key().equals(view.team())).findFirst().orElse(null);
        String label = team == null ? view.team() : Component.translatable(team.label()).getString();
        String name = font().plainSubstrByWidth(player.name(), w - font().width(label) - 25);
        g.drawString(font(), name, p, y + 6, color(WHITE), false);
        g.drawString(font(), label, p + font().width(name) + 10, y + 6, color(accent), false);
        g.fill(x, y + 18, x + w, y + 19, LINE);
        int half = p + (div - p) / 2;
        g.fill(half - 2, y + 20, half - 1, y + 35, LINE);
        stat(g, "streak", view.streak(), p, y + 24);
        stat(g, "deaths", player.deaths(), half + 3, y + 24);
        g.fill(x, y + 36, div, y + 37, LINE);
        g.fill(x, y + 62, div, y + 63, LINE);
        weapon(g, view.primary(), p, y + 39, div - p - 4, "primary");
        weapon(g, view.secondary(), p, y + 65, div - p - 4, "secondary");

        int slotWidth = (w - (div - x) - 7) / 3;
        for (int i = 0; i < 3; i++) {
            var reward = i < view.rewards().size() ? view.rewards().get(i) : null;
            boolean ready = reward != null && reward.ready();
            int side = div + i * slotWidth + 1;
            int slotTop = y + 22, slotBottom = y + h - 5;
            g.fill(side, slotTop, side + slotWidth - 2, slotBottom, ready ? 0xC456684B : 0xA22C3943);
            g.renderOutline(side, slotTop, slotWidth - 2, slotBottom - slotTop, ready ? 0xE6C9D99E : 0x715E707B);
            if (reward != null && reward.id() != null) {
                int iconSize = Math.max(8, slotWidth - 5);
                rewardIcon(g, reward.id(), side + 1, slotTop + (slotBottom - slotTop - iconSize) / 2,
                        iconSize, ready ? 1 : .37f);
            } else g.drawCenteredString(font(), "—", side + (slotWidth - 2) / 2, slotTop + 26, 0xFF647580);
        }
    }

    private static void stat(GuiGraphics g, String key, int value, int x, int y) {
        String label = label(key).getString();
        g.drawString(font(), label, x, y, color(MUTED), false);
        g.drawString(font(), Integer.toString(value), x + font().width(label) + 4, y, color(WHITE), true);
    }

    private static void weapon(GuiGraphics g, Weapon weapon, int x, int y, int width, String fallback) {
        ItemStack item = weapon.item();
        boolean shown = !item.isEmpty();
        int iconWidth = Math.min(48, width * 2 / 5);
        if (shown) gunIcon(g, item, x, y + 1, iconWidth, 18, .98f);
        String name = shown ? item.getHoverName().getString() : label(fallback).getString();
        int labelX = shown ? x + iconWidth + 4 : x;
        int space = Math.max(4, width + x - labelX);
        float labelScale = Mth.clamp(space / (float) Math.max(1, font().width(name)), .72f, 1f);
        drawScaled(g, font().plainSubstrByWidth(name, (int) (space / labelScale)), labelX, y + 1,
                labelScale, color(shown ? WHITE : MUTED));
        if (weapon.ammo() >= 0) {
            String count = weapon.ammo() + "/" + weapon.reserve();
            drawScaled(g, count, x + width - font().width(count) * .78f, y + 13, .78f, color(MUTED));
        }
    }

    private static void drawControls(GuiGraphics g, Broadcast data, int width, int height) {
        int mid = width / 2;
        if (data.free()) g.drawCenteredString(font(), label("free_camera"), mid, 54, color(MUTED));
        String next = label("next").getString();
        String team = label("team", NarrateClient.teamKey().getTranslatedKeyMessage()).getString();
        String free = label(data.free() ? "return" : "free", NarrateClient.freeKey().getTranslatedKeyMessage()).getString();
        String leave = label("leave", NarrateClient.leaveKey().getTranslatedKeyMessage()).getString();
        String controls = next + "  ·  " + team + "  ·  " + free + "  ·  " + leave;
        int available = data.view() == null ? width - 95 : Math.max(130, width / 3);
        float scale = Math.min(.82f, available / (float) Math.max(1, font().width(controls)));
        drawScaled(g, controls, mid - font().width(controls) * scale / 2, height - 12, scale, color(MUTED));
    }

    private static void rewardIcon(GuiGraphics g, ResourceLocation id, int x, int y, int side, float opacity) {
        if (id == null) return;
        icon(g, ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "textures/gui/reward/" + id.getPath() + ".png"),
                x, y, side, side, opacity);
    }

    private static void gunIcon(GuiGraphics g, ItemStack stack, int x, int y, int w, int h, float opacity) {
        var display = IGun.getIGunOrNull(stack) == null ? null : TimelessAPI.getGunDisplay(stack).orElse(null);
        if (display != null && display.getHUDTexture() != null) icon(g, display.getHUDTexture(), x, y, w, h, opacity);
        else {
            g.pose().pushPose();
            g.pose().translate(x + w / 3f, y + 1, 0);
            float scale = Math.min(1, h / 17f);
            g.pose().scale(scale, scale, 1);
            g.renderItem(stack, 0, 0);
            g.pose().popPose();
        }
    }

    private static void icon(GuiGraphics g, ResourceLocation sprite, int x, int y, int w, int h, float alpha) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor(1, 1, 1, alpha);
        g.blit(sprite, x, y, w, h, 0, 0, 128, 128, 128, 128);
        g.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    private static Actor findActor(Broadcast data, UUID uuid) {
        for (Team team : data.teams()) for (Actor actor : team.actors()) if (actor.player().equals(uuid)) return actor;
        return null;
    }

    private static int teamColor(Broadcast data, String key) {
        for (int i = 0; i < data.teams().size(); i++) if (data.teams().get(i).key().equals(key)) return teamColor(i);
        return MUTED;
    }

    private static int teamColor(int i) { return i == 0 ? RED : i == 1 ? BLUE : OTHER_TEAMS[(i - 2) % OTHER_TEAMS.length]; }

    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fillGradient(x, y, x + w, y + h, PANEL, 0xBE101820);
        g.renderOutline(x, y, w, h, 0x6880929E);
    }

    private static void text(GuiGraphics g, String text, int x, int y, int w, int color) {
        if (w <= 3) return;
        g.drawString(font(), font().plainSubstrByWidth(text, w), x, y, color, false);
    }

    private static void drawScaled(GuiGraphics g, String text, float x, float y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font(), text, 0, 0, color, true);
        g.pose().popPose();
    }

    private static net.minecraft.client.gui.Font font() { return Minecraft.getInstance().font; }
    private static int color(int rgb) { return 0xFF000000 | rgb; }
    private static int withAlpha(int rgb, float alpha) { return Math.round(alpha * 255) << 24 | rgb; }
    private static Component label(String name, Object... args) { return Component.translatable("hud.cdp_narrate." + name, args); }
}
