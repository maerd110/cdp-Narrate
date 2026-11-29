package com.cdp.narrate.mixin;

import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.narrate.NarrateServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.cdp.codpattern.snd.room.SndBomb", remap = false)
abstract class SndBombAudioMixin {
    @Shadow private Vec3 position;
    @Unique private RoomId narrate$room;
    @Unique private ServerLevel narrate$level;

    @Inject(method = "begin", at = @At("TAIL"), require = 0)
    private void narrate$onOperation(ServerPlayer operator, @Coerce Object action, String site, Vec3 operationPosition,
                                     CallbackInfo callback) {
        narrate$room = NarrateServer.sndRoom(operator);
        narrate$level = operator.serverLevel();
        if (action instanceof Enum<?> type && type.name().equals("DEFUSE")) {
            NarrateServer.playSndCue(narrate$room, narrate$level, narrate$sound("c4.defuse_start"),
                    SoundSource.BLOCKS, .8f, operationPosition);
        }
    }

    @Inject(method = "announce", at = @At("HEAD"), require = 0)
    private void narrate$onResult(boolean attackersOnly, String key, Object[] arguments, CallbackInfo callback) {
        if (narrate$room == null) return;
        switch (key) {
            case "message.codpattern_snd.bomb_planted" -> NarrateServer.playSndCue(narrate$room, narrate$level,
                    narrate$sound("c4.plant_alert"), SoundSource.PLAYERS, 1f, null);
            case "message.codpattern_snd.bomb_defused" -> NarrateServer.playSndCue(narrate$room, narrate$level,
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 1f, position);
        }
    }

    @Inject(method = "clear", at = @At("TAIL"), require = 0)
    private void narrate$clearAudio(CallbackInfo callback) {
        narrate$room = null;
        narrate$level = null;
    }

    @Unique
    private static SoundEvent narrate$sound(String path) {
        return ForgeRegistries.SOUND_EVENTS.getValue(ResourceLocation.fromNamespaceAndPath("codpattern_snd", path));
    }
}
