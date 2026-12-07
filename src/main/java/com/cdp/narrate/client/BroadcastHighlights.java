package com.cdp.narrate.client;

import com.cdp.narrate.NarrateNetwork.Team;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class BroadcastHighlights {
    private static final Map<UUID, Highlight> LIVE_PLAYERS = new HashMap<>();

    private record Highlight(int entityId, int color) {}

    private BroadcastHighlights() {}

    static void update(List<Team> teams) {
        LIVE_PLAYERS.clear();
        for (int i = 0; i < teams.size(); i++) {
            var team = teams.get(i);
            int color = switch (team.key().toLowerCase(java.util.Locale.ROOT)) {
                case "red", "kortac" -> NarrateHud.teamColor(0);
                case "blue", "specgru" -> NarrateHud.teamColor(1);
                default -> NarrateHud.teamColor(i);
            };
            for (var actor : team.actors()) {
                if (actor.alive() && actor.entity() >= 0) LIVE_PLAYERS.put(actor.player(), new Highlight(actor.entity(), color));
            }
        }
    }

    public static boolean includes(Entity entity) {
        return highlight(entity) != null;
    }

    public static int outlineColor(Entity entity) {
        var highlight = highlight(entity);
        return highlight == null ? entity.getTeamColor() : highlight.color();
    }

    private static Highlight highlight(Entity entity) {
        if (!(entity instanceof Player player) || !NarrateClient.active() || !BroadcastOption.HIGHLIGHT.enabled()) return null;
        var client = Minecraft.getInstance();
        if (player.level() != client.level || player == client.player || !player.isAlive() || player.isSpectator()) return null;
        var highlight = LIVE_PLAYERS.get(player.getUUID());
        return highlight != null && highlight.entityId() == player.getId() ? highlight : null;
    }
}
