package com.cdp.narrate;

import com.cdp.narrate.client.NarrateClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

public final class NarrateNetwork {
    private static final String PROTOCOL = "5";
    public static final int TILE_SIZE = 64;
    static final int TEAM_LIMIT = 16;
    public static final int ROSTER_LIMIT = 256;
    static final net.minecraftforge.network.simple.SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            NarrateMod.id("broadcast"), () -> PROTOCOL,
            PROTOCOL::equals, NetworkRegistry.acceptMissingOr(PROTOCOL));

    private NarrateNetwork() {}

    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, b) -> b.writeEnum(m.action()).writeUtf(m.room(), 256))
                .decoder(b -> new Request(b.readEnum(Action.class), b.readUtf(256)))
                .consumerMainThread((m, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender != null && supported(sender)) NarrateServer.request(sender, m);
                }).add();
        CHANNEL.messageBuilder(Seats.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Seats::write).decoder(Seats::read)
                .consumerMainThread((m, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NarrateClient.receive(m))).add();
        CHANNEL.messageBuilder(Broadcast.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Broadcast::write).decoder(Broadcast::read)
                .consumerMainThread((m, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NarrateClient.receive(m))).add();
        CHANNEL.messageBuilder(Terrain.class, 3, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Terrain::write).decoder(Terrain::read)
                .consumerMainThread((m, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NarrateClient.receive(m))).add();
        CHANNEL.messageBuilder(Notice.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Notice::write).decoder(Notice::read)
                .consumerMainThread((m, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NarrateClient.receive(m))).add();
        CHANNEL.messageBuilder(CameraCue.class, 5, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, b) -> b.writeUUID(m.player()).writeEnum(m.cue()))
                .decoder(b -> new CameraCue(b.readUUID(), b.readEnum(Cue.class)))
                .consumerMainThread((m, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> NarrateClient.receive(m))).add();
    }

    static boolean supported(ServerPlayer player) {
        return player.connection != null && CHANNEL.isRemotePresent(player.connection.connection);
    }

    static void send(ServerPlayer player, Object packet) {
        if (supported(player)) CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static boolean available() {
        return DistExecutor.unsafeCallWhenOn(Dist.CLIENT, () -> () -> NarrateClient.channelPresent(CHANNEL)) == Boolean.TRUE;
    }

    public static void request(Action action, String room) {
        if (available()) CHANNEL.sendToServer(new Request(action, room == null ? "" : room));
    }

    public enum Action { PREVIEW, JOIN, LEAVE, NEXT, TEAM, FREE }
    public enum Cue { SHOOT, RELOAD }
    public record Request(Action action, String room) {}

    public record Seats(String room, String ownRoom, boolean canJoin, List<String> names) {
        void write(FriendlyByteBuf b) {
            b.writeUtf(room, 256).writeUtf(ownRoom, 256).writeBoolean(canJoin);
            b.writeVarInt(names.size());
            for (String name : names) b.writeUtf(name, 64);
        }

        static Seats read(FriendlyByteBuf b) {
            return new Seats(b.readUtf(256), b.readUtf(256), b.readBoolean(), list(b, ROSTER_LIMIT, in -> in.readUtf(64)));
        }
    }

    public record Actor(UUID player, String name, int entity, int kills, int deaths, boolean alive,
                        float x, float z, float yaw, int blockY) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(player).writeUtf(name, 64).writeVarInt(entity).writeVarInt(kills).writeVarInt(deaths)
                    .writeBoolean(alive).writeFloat(x).writeFloat(z).writeFloat(yaw);
            b.writeVarInt(blockY);
        }

        static Actor read(FriendlyByteBuf b) {
            return new Actor(b.readUUID(), b.readUtf(64), b.readVarInt(), b.readVarInt(), b.readVarInt(),
                    b.readBoolean(), b.readFloat(), b.readFloat(), b.readFloat(), b.readVarInt());
        }
    }

    public record Team(String key, String label, int score, List<Actor> actors) {
        void write(FriendlyByteBuf b) {
            b.writeUtf(key, 128).writeUtf(label, 256).writeVarInt(score).writeVarInt(actors.size());
            actors.forEach(actor -> actor.write(b));
        }

        static Team read(FriendlyByteBuf b) {
            return new Team(b.readUtf(128), b.readUtf(256), b.readVarInt(), list(b, ROSTER_LIMIT, Actor::read));
        }
    }

    public record Reward(ResourceLocation id, boolean ready) {
        void write(FriendlyByteBuf b) {
            b.writeBoolean(id != null);
            if (id != null) b.writeResourceLocation(id);
            b.writeBoolean(ready);
        }

        static Reward read(FriendlyByteBuf b) {
            return new Reward(b.readBoolean() ? b.readResourceLocation() : null, b.readBoolean());
        }
    }

    public record Weapon(ItemStack item, int ammo, int reserve) {
        void write(FriendlyByteBuf b) { b.writeItem(item).writeVarInt(ammo).writeVarInt(reserve); }
        static Weapon read(FriendlyByteBuf b) { return new Weapon(b.readItem(), b.readVarInt(), b.readVarInt()); }
    }

    public record View(UUID target, String team, int streak, float aiming, boolean reloading,
                       ItemStack held, ItemStack offhand, Weapon primary, Weapon secondary, List<Reward> rewards,
                       float health, float maxHealth, int activeThrowable, List<ItemStack> throwables) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(target).writeUtf(team, 128).writeVarInt(streak).writeFloat(aiming).writeBoolean(reloading);
            b.writeItem(held).writeItem(offhand);
            primary.write(b);
            secondary.write(b);
            b.writeVarInt(rewards.size());
            rewards.forEach(reward -> reward.write(b));
            b.writeFloat(health).writeFloat(maxHealth);
            b.writeVarInt(activeThrowable);
            b.writeCollection(throwables, FriendlyByteBuf::writeItem);
        }

        static View read(FriendlyByteBuf b) {
            return new View(b.readUUID(), b.readUtf(128), b.readVarInt(), b.readFloat(), b.readBoolean(),
                    b.readItem(), b.readItem(), Weapon.read(b), Weapon.read(b), list(b, 3, Reward::read),
                    b.readFloat(), b.readFloat(), b.readVarInt(), list(b, 2, FriendlyByteBuf::readItem));
        }
    }

    public record ControlSite(Component status, int segments, int goal, float progress, int color) {
        void write(FriendlyByteBuf b) {
            b.writeComponent(status).writeVarInt(segments).writeVarInt(goal).writeFloat(progress);
            b.writeInt(color);
        }

        static ControlSite read(FriendlyByteBuf b) {
            return new ControlSite(b.readComponent(), b.readVarInt(), b.readVarInt(), b.readFloat(), b.readInt());
        }
    }

    public record ControlStatus(int round, Component phase, boolean redAttacks, int redLives, int blueLives,
                                ControlSite siteA, ControlSite siteB) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(round).writeComponent(phase).writeBoolean(redAttacks);
            b.writeVarInt(redLives).writeVarInt(blueLives);
            siteA.write(b);
            siteB.write(b);
        }

        static ControlStatus read(FriendlyByteBuf b) {
            return new ControlStatus(b.readVarInt(), b.readComponent(), b.readBoolean(), b.readVarInt(), b.readVarInt(),
                    ControlSite.read(b), ControlSite.read(b));
        }
    }

    public record Broadcast(String room, String phase, int time, boolean free, double minX, double minZ, double width, double depth,
                            int mapCeiling, int eyeBlockY, List<Team> teams, View view, ControlStatus control) {
        static final Broadcast END = new Broadcast("", "", 0, false, 0, 0, 1, 1, 0, 0, List.of(), null, null);

        void write(FriendlyByteBuf b) {
            b.writeUtf(room, 256).writeUtf(phase, 64).writeVarInt(time).writeBoolean(free).writeDouble(minX).writeDouble(minZ)
                    .writeDouble(width).writeDouble(depth);
            b.writeVarInt(mapCeiling).writeVarInt(eyeBlockY);
            b.writeVarInt(teams.size());
            teams.forEach(team -> team.write(b));
            b.writeBoolean(view != null);
            if (view != null) view.write(b);
            b.writeOptional(java.util.Optional.ofNullable(control), (buf, status) -> status.write(buf));
        }

        static Broadcast read(FriendlyByteBuf b) {
            return new Broadcast(b.readUtf(256), b.readUtf(64), b.readVarInt(), b.readBoolean(), b.readDouble(), b.readDouble(),
                    b.readDouble(), b.readDouble(), b.readVarInt(), b.readVarInt(), list(b, TEAM_LIMIT, Team::read),
                    b.readBoolean() ? View.read(b) : null, b.readOptional(ControlStatus::read).orElse(null));
        }
    }

    public record Terrain(String room, int ceiling, int offsetX, int offsetZ, int width, int height, int[] pixels) {
        void write(FriendlyByteBuf b) {
            b.writeUtf(room, 256).writeVarInt(ceiling).writeVarInt(offsetX).writeVarInt(offsetZ)
                    .writeVarInt(width).writeVarInt(height);
            for (int pixel : pixels) b.writeInt(pixel);
        }

        static Terrain read(FriendlyByteBuf b) {
            String key = b.readUtf(256);
            int ceiling = b.readVarInt(), x = b.readVarInt(), z = b.readVarInt();
            int width = b.readVarInt(), height = b.readVarInt();
            if (x < 0 || z < 0 || x % TILE_SIZE != 0 || z % TILE_SIZE != 0
                    || width < 1 || width > TILE_SIZE || height < 1 || height > TILE_SIZE)
                throw new IllegalArgumentException("Invalid commentary map tile");
            int[] pixels = new int[width * height];
            for (int i = 0; i < pixels.length; i++) pixels[i] = b.readInt();
            return new Terrain(key, ceiling, x, z, width, height, pixels);
        }
    }

    public record Notice(String room, String actor, String other, String team, String opponentTeam,
                         ItemStack item, ResourceLocation reward) {
        void write(FriendlyByteBuf b) {
            b.writeUtf(room, 256).writeUtf(actor, 64).writeUtf(other, 64).writeUtf(team, 128)
                    .writeUtf(opponentTeam, 128).writeItem(item).writeBoolean(reward != null);
            if (reward != null) b.writeResourceLocation(reward);
        }

        static Notice read(FriendlyByteBuf b) {
            return new Notice(b.readUtf(256), b.readUtf(64), b.readUtf(64), b.readUtf(128), b.readUtf(128),
                    b.readItem(), b.readBoolean() ? b.readResourceLocation() : null);
        }
    }

    public record CameraCue(UUID player, Cue cue) {}

    private static <T> List<T> list(FriendlyByteBuf b, int max, Function<FriendlyByteBuf, T> read) {
        int size = b.readVarInt();
        if (size < 0 || size > max) throw new IllegalArgumentException("Invalid commentary list size");
        List<T> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) result.add(read.apply(b));
        return List.copyOf(result);
    }
}
