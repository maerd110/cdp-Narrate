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
    private static final Map<UUID, Integer> LIVE_PLAYERS = new HashMap<>();

    private BroadcastHighlights() {}

    static void update(List<Team> teams) {
        LIVE_PLAYERS.clear();
        for (var team : teams) {
            for (var actor : team.actors()) {
                if (actor.alive() && actor.entity() >= 0) LIVE_PLAYERS.put(actor.player(), actor.entity());
            }
        }
    }

    public static boolean includes(Entity entity) {
        if (!(entity instanceof Player player) || !NarrateClient.active() || !BroadcastOption.HIGHLIGHT.enabled()) return false;
        var client = Minecraft.getInstance();
        return player.level() == client.level && player != client.player && player.isAlive() && !player.isSpectator()
                && LIVE_PLAYERS.getOrDefault(player.getUUID(), -1) == player.getId();
    }
}
