package com.cdp.narrate;

import com.cdp.narrate.NarrateNetwork.Reward;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class StreakAccess {
    private static Fields fields;
    private static boolean attempted;
    private static boolean readFailed;

    private StreakAccess() {}

    record State(int streak, List<Reward> rewards) {}
    private record Fields(Field players, Field streak, Field slots, Field available) {}

    static State read(ServerPlayer player, int fallback) {
        if (!attempted) initialize();
        if (fields == null || readFailed) return new State(fallback, List.of());
        try {
            var states = (Map<?, ?>) fields.players.get(null);
            Object state = states.get(player.getUUID());
            if (state == null) return new State(fallback, List.of());
            var slots = (List<?>) fields.slots.get(state);
            var ready = (Set<?>) fields.available.get(state);
            var rewards = new ArrayList<Reward>(3);
            for (int i = 0; i < 3; i++) {
                String key = i < slots.size() && slots.get(i) instanceof String value ? value : "";
                ResourceLocation id = key.isBlank() ? null : ResourceLocation.tryParse(key);
                rewards.add(new Reward(id, id != null && ready.contains(id)));
            }
            return new State(fields.streak.getInt(state), List.copyOf(rewards));
        } catch (IllegalAccessException | RuntimeException error) {
            readFailed = true;
            LogUtils.getLogger().warn("cdp-Narrate could not read the optional killstreak loadout", error);
            return new State(fallback, List.of());
        }
    }

    private static void initialize() {
        attempted = true;
        if (!ModList.get().isLoaded("cdp_killstreak")) return;
        try {
            var service = Class.forName("com.cdp.killstreak.StreakService");
            var state = Class.forName("com.cdp.killstreak.StreakService$PlayerState");
            fields = new Fields(field(service, "PLAYERS"), field(state, "streak"), field(state, "slots"), field(state, "available"));
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("cdp-Narrate could not initialize the optional killstreak bridge", error);
        }
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
