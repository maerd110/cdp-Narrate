package com.cdp.narrate.client;

import com.cdp.codpattern.app.match.model.ModePlayerValue;
import com.cdp.codpattern.client.ClientModeRuntimeState;
import com.cdp.narrate.NarrateNetwork.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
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
    private static final int MARGIN = 10;

    private NarrateHud() {}


    static void draw(GuiGraphics graphics, Broadcast data, int width, int height) {
        if (!BroadcastOption.HUD.enabled()) return;
        float scale = Math.min(1, Math.min(width / 425f, height / 244f));
        int w = (int) (width / scale), h = (int) (height / scale);
        graphics.pose().pushPose();
        graphics.pose().scale(scale, scale, 1);
        int headerBottom = drawHeader(graphics, data, w, h);
        TacticalMap.Layout map = BroadcastOption.MINIMAP.enabled() ? TacticalMap.layout(data, w, h) : null;
        if (map != null) TacticalMap.draw(graphics, data, map, scale);
        int mapTop = map != null ? map.top() : h;
        int playerLeft = w;
        if (BroadcastOption.PLAYER_CARD.enabled() && data.view() != null && !data.free()) {
            playerLeft = drawPlayer(graphics, data, w, h);
        }
        int feedBottom = mapTop - 4;
        if (BroadcastOption.CONTROLS.enabled()) {
            int left = map != null ? map.left() + map.width() + 6 : MARGIN;
            int right = playerLeft == w ? w - MARGIN : playerLeft - 6;
            int controlsTop = drawControls(graphics, data, w, h, left, right, headerBottom);
            if (map == null) feedBottom = controlsTop - 4;
        }
        int feedTop = headerBottom == 0 ? MARGIN
                : Math.min(headerBottom + 19, Math.max(headerBottom, feedBottom - 82));
        drawFeeds(graphics, data, w, feedTop, feedBottom);
        graphics.pose().popPose();
    }

    private static int drawHeader(GuiGraphics g, Broadcast data, int width, int height) {
        boolean scores = BroadcastOption.SCOREBOARD.enabled(), roster = BroadcastOption.ROSTER.enabled();
        if (!scores && !roster) return 0;
        var control = scores ? data.control() : null;
        int scoreHeight = control == null ? 26 : 38;
        int middle = width / 2, scoreWidth = scores ? Math.min(98, Math.max(65, width / 9)) : 0;
        int next = 7, timerY = next;
        for (int i = 0; i < data.teams().size(); i += 2) {
            var left = data.teams().get(i);
            var right = i + 1 < data.teams().size() ? data.teams().get(i + 1) : null;
            int limit = middle - scoreWidth - MARGIN - 10;
            int count = Math.max(left.actors().size(), right == null ? 0 : right.actors().size());
            int size = Mth.clamp(limit / Math.max(1, count) - 4, 11, 24);
            int perRow = Math.max(1, limit / (size + 4));
            if (scores) {
                score(g, left, middle - scoreWidth - 3, next, scoreWidth, scoreHeight, true, teamColor(i));
                if (right != null) score(g, right, middle + 3, next, scoreWidth, scoreHeight, false, teamColor(i + 1));
                if (control != null) {
                    lives(g, middle - scoreWidth - 3, next, scoreWidth, true, control.redAttacks(), control.redLives());
                    lives(g, middle + 3, next, scoreWidth, false, !control.redAttacks(), control.blueLives());
                }
                timerY = next + scoreHeight;
            }
            int rowHeight = scores ? scoreHeight : 0;
            if (roster && count > 0) {
                portraits(g, left, data, middle - scoreWidth - 6, next, size, perRow, true, teamColor(i));
                if (right != null) portraits(g, right, data, middle + scoreWidth + 6, next, size, perRow, false, teamColor(i + 1));
                rowHeight = Math.max(rowHeight, Math.min(8, (count + perRow - 1) / perRow) * (size + 12));
            }
            if (rowHeight > 0) next += rowHeight + 4;
            if (next > height / 4) break;
        }
        if (!scores) return next == 7 ? 0 : next;
        if (control != null) {
            return Math.max(next, controlFooter(g, control, middle, timerY, scoreWidth, data.phase(), data.time()));
        }
        timerY += 2;
        int ticks = data.time();
        Component sndStatus = null;
        if (data.room().startsWith("searchanddestroy|")) {
            var state = ClientModeRuntimeState.snapshot(data.room()).orElse(null);
            if (state != null) {
                var values = state.playerValues();
                String round = values.getOrDefault("round", ModePlayerValue.ofString("1")).value();
                if (round.equals("0")) round = "1";
                boolean planted = values.getOrDefault("bombState", ModePlayerValue.ofString("")).value().equals("PLANTED");
                if (planted) {
                    var fuse = values.get("fuseRemaining");
                    if (fuse != null && fuse.type() == ModePlayerValue.Type.INT) ticks = Integer.parseInt(fuse.value());
                    String site = values.getOrDefault("bombSite", ModePlayerValue.ofString("")).value();
                    sndStatus = Component.translatable("hud.cdp_narrate.snd_planted", round, site);
                } else {
                    String phase = switch (state.phaseKey()) {
                        case "PLAYING" -> "playing";
                        case "ROUND_RESOLVED", "ROUND_END" -> "round_end";
                        case "ENDED" -> "ended";
                        default -> "warmup";
                    };
                    sndStatus = Component.translatable("hud.codpattern_snd.round", round,
                            Component.translatable("hud.codpattern_snd.phase." + phase));
                }
            }
        }
        String timer = clock(ticks);
        g.fill(middle - 20, timerY, middle + 20, timerY + 13, 0xB1111920);
        g.drawCenteredString(font(), timer, middle, timerY + 2, color(WHITE));
        if (sndStatus != null) {
            int statusWidth = font().width(sndStatus) + 10;
            g.fill(middle - statusWidth / 2, timerY + 14, middle + (statusWidth + 1) / 2, timerY + 27, 0xB1111920);
            g.drawCenteredString(font(), sndStatus, middle, timerY + 16, color(WHITE));
        }
        return Math.max(timerY + (sndStatus == null ? 14 : 28), next);
    }

    private static void score(GuiGraphics g, Team team, int x, int y, int w, int height, boolean left, int accent) {
        g.drawManaged(() -> {
            for (int col = 0; col < w; col++) {
                float t = col / (float) Math.max(1, w - 1);
                if (!left) t = 1 - t;
                int alpha = Math.round(14 + 241 * t * t);
                g.fill(x + col, y, x + col + 1, y + height, alpha << 24 | accent);
                g.fill(x + col, y + height - 1, x + col + 1, y + height, alpha << 24 | 0xFFFFFF);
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

    private static String clock(int ticks) {
        int seconds = Math.max(0, (ticks + 19) / 20);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private static void lives(GuiGraphics g, int x, int y, int width, boolean left, boolean attack, int remaining) {
        g.fill(x, y + 23, x + width, y + 37, 0x43121B24);
        String info = label(attack ? "control_attack" : "control_defend", remaining).getString();
        float scale = Math.min(.85f, (width - 10f) / Math.max(1, font().width(info)));
        float anchor = left ? x + 5 : x + width - 5 - font().width(info) * scale;
        drawScaled(g, info, anchor, y + 27, scale, color(WHITE));
    }

    private static int controlFooter(GuiGraphics g, ControlStatus info, int middle, int y, int teamWidth, String phase, int ticks) {
        int left = middle - teamWidth - 3, right = middle + teamWidth + 3;
        g.fill(left, y, right, y + 34, 0xDA18222B);
        g.fill(left + 4, y + 13, right - 4, y + 14, LINE);
        g.fill(middle, y + 16, middle + 1, y + 31, LINE);
        String status = info.phase().getString();
        if (phase.equals("COUNTDOWN")) status = status + "  " + clock(ticks);
        String line = label("control_round", info.round(), status).getString();
        g.drawCenteredString(font(), font().plainSubstrByWidth(line, right - left - 12), middle, y + 3, color(WHITE));
        controlSite(g, "A", info.siteA(), left + 6, y + 17, middle - left - 11);
        controlSite(g, "B", info.siteB(), middle + 6, y + 17, right - middle - 12);
        return y + 36;
    }

    private static void controlSite(GuiGraphics g, String key, ControlSite site, int x, int y, int width) {
        g.drawString(font(), key, x, y, color(site.color()), false);
        String count = site.segments() + "/" + site.goal();
        int countWidth = font().width(count);
        String status = font().plainSubstrByWidth(site.status().getString(), Math.max(0, width - 14 - countWidth));
        g.drawString(font(), status, x + 11, y, color(WHITE), false);
        g.drawString(font(), count, x + width - countWidth, y, color(MUTED), false);
        int segments = Math.max(1, site.goal());
        for (int segment = 0; segment < segments; segment++) {
            int start = x + segment * width / segments;
            int end = x + (segment + 1) * width / segments - (segment + 1 < segments ? 2 : 0);
            float fill = Mth.clamp(site.progress() * segments - segment, 0, 1);
            g.fill(start, y + 11, end, y + 14, 0xFF38434B);
            if (fill > 0) g.fill(start, y + 11, start + Math.round((end - start) * fill), y + 14, color(site.color()));
        }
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


    private static void drawFeeds(GuiGraphics g, Broadcast data, int width, int top, int bottom) {
        var streaks = BroadcastOption.STREAK_FEED.enabled() ? NarrateClient.streaks() : List.<NarrateClient.TimedNotice>of();
        var kills = BroadcastOption.KILL_FEED.enabled() ? NarrateClient.kills() : List.<NarrateClient.TimedNotice>of();
        int w = Math.min(185, width / 3);
        if (!streaks.isEmpty()) {
            int streakBottom = kills.isEmpty() ? bottom : Math.max((top + bottom) / 2, bottom - 5 - kills.size() * 13);
            int next = feed(g, data, streaks, top, streakBottom, w, true);
            if (next > top) top = next + 5;
        }
        if (!kills.isEmpty()) feed(g, data, kills, top, bottom, w, false);
    }

    private static int feed(GuiGraphics g, Broadcast data, List<NarrateClient.TimedNotice> list, int start, int end,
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
        return y;
    }

    private static int drawPlayer(GuiGraphics g, Broadcast data, int width, int height) {
        var view = data.view();
        var player = findActor(data, view.target());
        if (player == null) return width;
        int w = Mth.clamp(Math.round(width * .275f), 156, 218);
        boolean showStatus = NativeModeHud.hasMode(data);
        int h = showStatus ? 110 : 89, x = width - MARGIN - 3 - w, y = height - h - 6;
        int accent = teamColor(data, view.team());
        int rewardsWidth = Math.min(76, w * 2 / 5), div = x + w - rewardsWidth;
        panel(g, x, y, w, h);
        g.fill(x, y, x + w, y + 2, color(accent));
        int p = x + 7;
        Team team = data.teams().stream().filter(candidate -> candidate.key().equals(view.team())).findFirst().orElse(null);
        String label = team == null ? view.team() : Component.translatable(team.label()).getString();
        if (data.room().startsWith("searchanddestroy|")) {
            var state = ClientModeRuntimeState.snapshot(data.room()).orElse(null);
            var role = state == null ? null : state.playerValues().get("role");
            if (role != null && (role.value().equals("attack") || role.value().equals("defend"))) {
                label = Component.translatable("hud.codpattern_snd.team_role", label,
                        Component.translatable("hud.codpattern_snd." + role.value())).getString();
            }
        }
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
            int slotTop = y + 22, slotBottom = y + 84;
            g.fill(side, slotTop, side + slotWidth - 2, slotBottom, ready ? 0xC456684B : 0xA22C3943);
            g.renderOutline(side, slotTop, slotWidth - 2, slotBottom - slotTop, ready ? 0xE6C9D99E : 0x715E707B);
            if (reward != null && reward.id() != null) {
                int iconSize = Math.max(8, slotWidth - 5);
                rewardIcon(g, reward.id(), side + 1, slotTop + (slotBottom - slotTop - iconSize) / 2,
                        iconSize, ready ? 1 : .37f);
            } else g.drawCenteredString(font(), "—", side + (slotWidth - 2) / 2, slotTop + 26, 0xFF647580);
        }
        if (showStatus) drawStatus(g, view, p, y + 88, x + w - 5);
        return x;
    }

    private static void drawStatus(GuiGraphics g, View view, int x, int y, int right) {
        int healthWidth = right - x - 71;
        g.fill(x, y + 12, x + healthWidth, y + 16, 0xFF34424D);
        float ratio = Mth.clamp(view.health() / Math.max(1, view.maxHealth()), 0, 1);
        g.fill(x, y + 12, x + Math.round(healthWidth * ratio), y + 16, ratio < .3f ? 0xFFE46459 : 0xFFB1DCC9);
        g.drawString(font(), Math.round(view.health()) + "/" + Math.round(view.maxHealth()), x, y + 2, color(WHITE), false);
        for (int slot = 0; slot < view.throwables().size(); slot++) {
            int left = right - 33 * (view.throwables().size() - slot);
            ItemStack item = view.throwables().get(slot);
            int tint = slot == view.activeThrowable() ? 0xFFF8D27B : color(MUTED);
            g.renderOutline(left, y, 32, 17, tint);
            if (!item.isEmpty()) g.renderItem(item, left + 1, y);
            g.drawString(font(), Integer.toString(item.getCount()), left + 19, y + 5, tint, false);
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
            var gun = IGun.getIGunOrNull(item);
            if (gun != null && gun.getFireMode(item) != null) {
                String mode = label("fire_" + gun.getFireMode(item).name().toLowerCase(Locale.ROOT)).getString();
                if ((font().width(mode) + font().width(count) + 8) * .78f <= space) {
                    drawScaled(g, mode, labelX, y + 13, .78f, color(MUTED));
                }
            }
            drawScaled(g, count, x + width - font().width(count) * .78f, y + 13, .78f, color(MUTED));
        }
    }

    private static int drawControls(GuiGraphics g, Broadcast data, int width, int height, int left, int right, int headerBottom) {
        if (data.free()) g.drawCenteredString(font(), label("free_camera"), width / 2, Math.max(MARGIN, headerBottom + 4), color(MUTED));
        String next = label("next").getString();
        String team = label("team", NarrateClient.teamKey().getTranslatedKeyMessage()).getString();
        String free = label(data.free() ? "return" : "free", NarrateClient.freeKey().getTranslatedKeyMessage()).getString();
        String leave = label("leave", NarrateClient.leaveKey().getTranslatedKeyMessage()).getString();
        String panelKey = label("panel", NarrateClient.panelKey().getTranslatedKeyMessage()).getString();
        int available = right - left;
        var lines = new ArrayList<String>();
        String line = "";
        for (String hint : List.of(next, team, free, leave, panelKey)) {
            String joined = line.isEmpty() ? hint : line + "  ·  " + hint;
            if (!line.isEmpty() && font().width(joined) * .82f > available) {
                lines.add(line);
                line = hint;
            } else line = joined;
        }
        lines.add(line);
        int top = height - 12 - (lines.size() - 1) * 10;
        for (int i = 0; i < lines.size(); i++) {
            String hints = lines.get(i);
            int textWidth = font().width(hints);
            float scale = Math.min(.82f, available / (float) Math.max(1, textWidth));
            drawScaled(g, hints, (left + right - textWidth * scale) / 2, top + i * 10, scale, color(MUTED));
        }
        return top;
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

    static Actor findActor(Broadcast data, UUID uuid) {
        for (Team team : data.teams()) for (Actor actor : team.actors()) if (actor.player().equals(uuid)) return actor;
        return null;
    }

    private static int teamColor(Broadcast data, String key) {
        for (int i = 0; i < data.teams().size(); i++) if (data.teams().get(i).key().equals(key)) return teamColor(i);
        return MUTED;
    }

    static int teamColor(int i) { return i == 0 ? RED : i == 1 ? BLUE : OTHER_TEAMS[(i - 2) % OTHER_TEAMS.length]; }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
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
