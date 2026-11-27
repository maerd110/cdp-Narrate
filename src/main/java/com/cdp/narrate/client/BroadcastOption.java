package com.cdp.narrate.client;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.Locale;

public enum BroadcastOption {
    HUD, SCOREBOARD, ROSTER, MINIMAP, PLAYER_CARD, KILL_FEED, STREAK_FEED, CONTROLS, HIGHLIGHT;

    public static final ForgeConfigSpec SPEC;
    public enum MapMode { FOLLOW, OVERVIEW }
    private static final ForgeConfigSpec.EnumValue<MapMode> MAP_MODE;
    final String key = name().toLowerCase(Locale.ROOT);
    private ForgeConfigSpec.BooleanValue setting;

    static {
        var builder = new ForgeConfigSpec.Builder();
        builder.push("broadcast");
        for (var option : values()) option.setting = builder.define(option.key, option != HIGHLIGHT);
        MAP_MODE = builder.defineEnum("map_mode", MapMode.OVERVIEW);
        builder.pop();
        SPEC = builder.build();
    }

    public boolean enabled() { return setting.get(); }

    public static MapMode mapMode() { return MAP_MODE.get(); }

    static void setMapMode(MapMode mode) {
        MAP_MODE.set(mode);
        SPEC.save();
    }

    void setEnabled(boolean enabled) {
        setting.set(enabled);
        SPEC.save();
    }
}
