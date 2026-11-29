package com.cdp.narrate;

import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.compat.fpsmatch.map.FpsMatchMapRegistry;
import com.cdp.narrate.NarrateNetwork.ControlSite;
import com.cdp.narrate.NarrateNetwork.ControlStatus;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** Read-only access to the objectives and boss bars of the installed Control add-on. */
record ControlPresentation(List<ServerBossEvent> bars) {
    static ControlPresentation open(ServerPlayer viewer, RoomId room) {
        var map = FpsMatchMapRegistry.findByName(room.gameType(), room.mapName()).orElse(null);
        if (map == null) return new ControlPresentation(List.of());
        try {
            var objectives = map.getClass().getDeclaredMethod("objectives");
            objectives.setAccessible(true);
            var packet = objectives.invoke(map);
            var send = packet.getClass().getDeclaredMethod("send", ServerPlayer.class);
            send.setAccessible(true);
            send.invoke(packet, viewer);

            var field = map.getClass().getDeclaredField("bars");
            field.setAccessible(true);
            var bars = ((List<?>) field.get(map)).stream().map(ServerBossEvent.class::cast).toList();
            return new ControlPresentation(bars);
        } catch (ReflectiveOperationException | ClassCastException failure) {
            LogUtils.getLogger().warn("Cannot display the installed Control add-on's HUD for {}", room, failure);
            return new ControlPresentation(List.of());
        }
    }

    ControlStatus snapshot() {
        if (bars.size() != 3 || !(bars.get(0).getName().getContents() instanceof TranslatableContents clock)
                || !clock.getKey().equals("hud.cdp_control.clock")) return null;
        Object[] args = clock.getArgs();
        if (args.length < 6 || !(args[0] instanceof Number round) || !(args[1] instanceof Component phase)
                || !(args[2] instanceof Component attackTeam) || !(args[3] instanceof Number attackLives)
                || !(args[5] instanceof Number defenseLives)
                || !(attackTeam.getContents() instanceof TranslatableContents attack)) return null;
        boolean redAttacks = attack.getKey().equals("team.cdp_control.red");
        ControlSite a = site(bars.get(1)), b = site(bars.get(2));
        if (a == null || b == null) return null;
        return new ControlStatus(round.intValue(), phase, redAttacks,
                (redAttacks ? attackLives : defenseLives).intValue(), (redAttacks ? defenseLives : attackLives).intValue(), a, b);
    }

    private static ControlSite site(ServerBossEvent bar) {
        if (!(bar.getName().getContents() instanceof TranslatableContents title)
                || !title.getKey().equals("hud.cdp_control.site")) return null;
        Object[] args = title.getArgs();
        if (args.length < 4 || !(args[1] instanceof Component status) || !(args[2] instanceof Number segments)
                || !(args[3] instanceof Number goal)) return null;
        int color = switch (bar.getColor()) {
            case RED -> 0xFF585B;
            case BLUE -> 0x50A9FF;
            default -> 0xD5B87B;
        };
        return new ControlSite(status, segments.intValue(), goal.intValue(), bar.getProgress(), color);
    }
}
