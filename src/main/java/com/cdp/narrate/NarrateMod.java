package com.cdp.narrate;

import com.cdp.narrate.client.BroadcastOption;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.network.NetworkConstants;

@Mod(NarrateMod.ID)
public final class NarrateMod {
    public static final String ID = "cdp_narrate";

    public NarrateMod() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, BroadcastOption.SPEC);
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(() -> NetworkConstants.IGNORESERVERONLY,
                        (remote, fromServer) -> !fromServer || remote != null));
        NarrateNetwork.register();
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
