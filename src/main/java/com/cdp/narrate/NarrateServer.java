package com.cdp.narrate;

import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.adapter.forge.network.ModNetworkChannel;
import com.cdp.codpattern.app.match.port.ModeRoomReadPort;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.cdp.codpattern.app.match.service.ModeRoomInteractionService;
import com.cdp.codpattern.compat.fpsmatch.FpsMatchGatewayProvider;
import com.cdp.codpattern.core.throwable.ThrowableInventoryService;
import com.cdp.codpattern.fpsmatch.room.PlayerInfo;
import com.cdp.codpattern.fpsmatch.room.CodTdmRoomManager;
import com.cdp.codpattern.network.match.JoinRoomResultPacket;
import com.cdp.codpattern.network.match.LeaveRoomResultPacket;
import com.cdp.codpattern.network.match.ModeRuntimeStatePacket;
import com.cdp.narrate.NarrateNetwork.*;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = NarrateMod.ID)
public final class NarrateServer {
    private static final String RETURN_KEY = "cdp_narrate_return";
    private static final Map<UUID, Seat> SEATS = new LinkedHashMap<>();
    private static final Map<UUID, Integer> LAST_REQUEST = new HashMap<>();
    private static final Map<UUID, Integer> LAST_PREVIEW = new HashMap<>();
    private static final Map<RoomId, Match> MATCHES = new HashMap<>();
    private static final ThreadLocal<RosterQuery> QUERY = new ThreadLocal<>();

    private NarrateServer() {}

    private static final class Seat {
        final RoomId room;
        final String name;
        final String previousTeam;
        UUID target;
        UUID match;
        String team;
        boolean free;
        ControlPresentation control;
        TerrainSurvey.Cursor terrain = new TerrainSurvey.Cursor();

        Seat(RoomId room, String name, String previousTeam) {
            this.room = room;
            this.name = name;
            this.previousTeam = previousTeam;
        }
    }

    private static final class Match {
        final UUID generation;
        final Map<UUID, Totals> totals = new HashMap<>();
        TerrainSurvey survey;

        Match(UUID generation) { this.generation = generation; }
    }

    private static final class Totals {
        int kills, deaths, streak;
    }

    private static final class RosterQuery {
        final ServerPlayer viewer;
        final RoomId room;
        Map<String, List<PlayerInfo>> roster = Map.of();

        RosterQuery(ServerPlayer viewer, RoomId room) {
            this.viewer = viewer;
            this.room = room;
        }
    }

    public static boolean collectingRoster(Object requester, String room) {
        RosterQuery query = QUERY.get();
        return query != null && requester == query.viewer && room.equals(query.room.encode());
    }

    public static void captureRoster(Map<String, List<PlayerInfo>> roster) {
        QUERY.get().roster = roster;
    }

    static void request(ServerPlayer player, Request request) {
        if (!player.isAlive()) return;
        int now = player.server.getTickCount();
        UUID id = player.getUUID();
        var limiter = request.action() == Action.PREVIEW ? LAST_PREVIEW : LAST_REQUEST;
        if (now - limiter.getOrDefault(id, now - 20) < 3) return;
        limiter.put(id, now);
        if (request.action() == Action.PREVIEW || request.action() == Action.JOIN) {
            RoomId room = parse(request.room());
            if (room == null) return;
            if (request.action() == Action.JOIN) join(player, room);
            sendSeats(player, room);
            return;
        }

        Seat seat = SEATS.get(id);
        if (seat == null) return;
        if (request.action() == Action.LEAVE) {
            leaveDesk(player, seat);
            sendSeats(player, seat.room);
            return;
        }
        var room = gateway().findRoomReadPort(seat.room).orElse(null);
        Match match = room == null ? null : running(player.server, room);
        ServerLevel level = room == null ? null : level(player.server, room.dimensionId());
        if (match == null || level == null || !match.generation.equals(seat.match)) return;
        var teams = teams(player, room, match, level);
        switch (request.action()) {
            case NEXT -> selectNext(seat, teams);
            case TEAM -> selectTeam(seat, teams);
            case FREE -> {
                seat.free = !seat.free;
                if (seat.free) detachCamera(player);
            }
            default -> { return; }
        }
        update(player, seat, room, match, level, teams);
    }

    private static void join(ServerPlayer player, RoomId id) {
        var room = gateway().findRoomReadPort(id).orElse(null);
        if (room == null || !joinable(player, room)) return;
        String previousTeam = room.findTeamNameByPlayer(player).orElse(null);
        if (previousTeam == null) return;
        var left = ModeRoomInteractionService.leaveRoom(player);
        if (!left.success()) return;

        SEATS.put(player.getUUID(), new Seat(room.roomId(), player.getGameProfile().getName(), previousTeam));
        CodTdmRoomManager.getInstance().markRoomListDirty();
        ModNetworkChannel.sendToPlayer(new LeaveRoomResultPacket(true, left.roomKey(), left.code(), left.message()), player);
        gateway().findRoomRosterPort(room.roomId()).ifPresent(port -> port.requestRosterPreview(player));
    }

    private static boolean joinable(ServerPlayer player, ModeRoomReadPort room) {
        if (!room.isWaitingPhase() || room.mapArea() == null || level(player.server, room.dimensionId()) == null
                || !room.containsJoinedPlayer(player.getUUID()) || SEATS.containsKey(player.getUUID())) return false;
        return gateway().findPlayerRoomReadPort(player).filter(current -> current.roomId().equals(room.roomId())).isPresent();
    }

    private static void leaveDesk(ServerPlayer player, Seat seat) {
        boolean returningToLobby = seat.match == null;
        leave(player);
        var room = gateway().findRoomReadPort(seat.room).orElse(null);
        if (!returningToLobby || room == null || !room.isWaitingPhase() || gateway().isInMatch(player.getUUID())) return;

        var joined = ModeRoomInteractionService.joinRoom(player, seat.room.encode(), seat.previousTeam);
        ModNetworkChannel.sendToPlayer(new JoinRoomResultPacket(joined.success(), joined.roomKey(), joined.code(), joined.message()), player);
        if (joined.success()) {
            CodTdmRoomManager.getInstance().markRoomListDirty();
            gateway().findRoomRosterPort(seat.room).ifPresent(port -> port.requestRosterResync(player));
        }
    }

    private static void sendSeats(ServerPlayer player, RoomId room) {
        var data = gateway().findRoomReadPort(room).orElse(null);
        if (data == null) {
            NarrateNetwork.send(player, new Seats(room.encode(), "", false, List.of()));
            return;
        }
        var own = SEATS.get(player.getUUID());
        List<String> names = SEATS.values().stream().filter(seat -> seat.room.equals(room)).map(seat -> seat.name)
                .limit(NarrateNetwork.ROSTER_LIMIT).toList();
        NarrateNetwork.send(player, new Seats(room.encode(), own == null ? "" : own.room.encode(), joinable(player, data), names));
    }

    public static boolean blocksPlayingJoin(ServerPlayer player) {
        if (player == null) return false;
        Seat seat = SEATS.get(player.getUUID());
        return seat != null && seat.match != null;
    }

    public static void completePlayingJoin(ServerPlayer player) {
        if (player != null) leave(player);
    }

    private static void detachCamera(ServerPlayer viewer) {
        if (!(viewer.getCamera() instanceof ServerPlayer actor) || actor == viewer) return;
        var back = net.minecraft.world.phys.Vec3.directionFromRotation(0, actor.getYRot()).scale(-1.35);
        var at = actor.getEyePosition().add(back).add(0, .70, 0);
        viewer.setCamera(viewer);
        teleport(viewer, actor.serverLevel(), at.x, at.y, at.z, actor.getYRot(), actor.getXRot());
    }

    @SubscribeEvent
    public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (SEATS.isEmpty() && MATCHES.isEmpty()) return;
        var server = event.getServer();
        int now = server.getTickCount();
        var live = new HashMap<RoomId, ModeRoomReadPort>();
        gateway().listRoomReadPorts().forEach(room -> live.put(room.roomId(), room));
        MATCHES.keySet().removeIf(id -> !live.containsKey(id) || !active(live.get(id)));
        var frameTeams = new HashMap<RoomId, List<Team>>();
        var surveyed = new java.util.HashSet<RoomId>();
        var stale = new ArrayList<UUID>();
        for (var entry : SEATS.entrySet()) {
            UUID viewer = entry.getKey();
            Seat seat = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(viewer);
            var room = live.get(seat.room);
            if (player == null || room == null || !NarrateNetwork.supported(player) || gateway().isInMatch(viewer)) {
                stale.add(viewer);
                continue;
            }
            ServerLevel level = level(server, room.dimensionId());
            Match match = level == null ? null : running(server, room);
            if (match == null) {
                boolean hadMatch = seat.match != null;
                if (hadMatch) leaveMatch(player, seat);
                if (hadMatch || now % 20 == 0) sendSeats(player, seat.room);
                continue;
            }

            boolean entered = !match.generation.equals(seat.match);
            if (entered) {
                if (!player.isAlive()) continue;
                if (seat.match != null) leaveMatch(player, seat);
                enterMatch(player, seat, match, level, room.mapArea().getBlockInclusiveAABB());
            }
            if (surveyed.add(seat.room)) survey(match, level, room.mapArea().getBlockInclusiveAABB()).tick(now);
            if (now % 2 == 0 || entered) {
                var teams = frameTeams.computeIfAbsent(seat.room, unused -> teams(player, room, match, level));
                update(player, seat, room, match, level, teams);
            }
        }
        for (UUID id : stale) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) SEATS.remove(id);
            else if (!gateway().isInMatch(id)) leave(player);
            else {
                SEATS.remove(id);
                player.getPersistentData().remove(RETURN_KEY);
                NarrateNetwork.send(player, Broadcast.END);
            }
        }
    }

    private static TerrainSurvey survey(Match match, ServerLevel level, AABB bounds) {
        if (match.survey == null) match.survey = new TerrainSurvey(level, bounds);
        return match.survey;
    }

    private static void enterMatch(ServerPlayer player, Seat seat, Match match, ServerLevel level, AABB area) {
        var tag = new CompoundTag();
        tag.putString("dimension", player.level().dimension().location().toString());
        tag.putInt("mode", player.gameMode.getGameModeForPlayer().getId());
        tag.putDouble("x", player.getX());
        tag.putDouble("y", player.getY());
        tag.putDouble("z", player.getZ());
        tag.putFloat("yaw", player.getYRot());
        tag.putFloat("pitch", player.getXRot());
        player.getPersistentData().put(RETURN_KEY, tag);
        seat.match = match.generation;
        seat.terrain = new TerrainSurvey.Cursor();
        seat.free = false;
        player.setGameMode(GameType.SPECTATOR);
        var center = area.getCenter();
        teleport(player, level, center.x, Math.min(level.getMaxBuildHeight() - 1, area.maxY + 3),
                center.z, player.getYRot(), player.getXRot());
    }

    private static void update(ServerPlayer player, Seat seat, ModeRoomReadPort room, Match match, ServerLevel level,
                               List<Team> teams) {
        Actor watched = actor(teams, seat.target);
        if (watched == null) {
            selectFirst(seat, teams);
            watched = actor(teams, seat.target);
        }
        ServerPlayer target = watched == null ? null : player.server.getPlayerList().getPlayer(watched.player());
        if (target != null && target.level() != level) target = null;
        var bounds = room.mapArea().getBlockInclusiveAABB();
        if (seat.free || target == null) {
            if (player.getCamera() != player) player.setCamera(player);
            var leash = bounds.inflate(24, 100, 24);
            if (player.level() != level || !leash.contains(player.position())) {
                var center = bounds.getCenter();
                teleport(player, level, center.x, Math.min(level.getMaxBuildHeight() - 1, bounds.maxY + 3),
                        center.z, player.getYRot(), player.getXRot());
            }
        } else {
            if (player.level() != level) teleport(player, level, target.getX(), target.getY(), target.getZ(),
                    target.getYRot(), target.getXRot());
            if (player.getCamera() != target) player.setCamera(target);
        }
        View view = target == null || seat.free ? null : view(target, seat.team, match);
        ServerPlayer camera = seat.free || target == null ? player : target;
        int eyeBlockY = (int) Math.floor(camera.getEyeY());
        var terrainSurvey = survey(match, level, bounds);
        int ceiling = seat.terrain.stableHeight(terrainSurvey.ceiling(eyeBlockY), player.server.getTickCount());
        if (seat.control == null && room.gameType().equals("control")) seat.control = ControlPresentation.open(player, room.roomId());
        var control = seat.control == null ? null : seat.control.snapshot();
        NarrateNetwork.send(player, new Broadcast(room.roomId().encode(), room.phaseName(), room.getRemainingTimeTicks(),
                seat.free, bounds.minX, bounds.minZ, Math.max(1, bounds.getXsize()), Math.max(1, bounds.getZsize()),
                ceiling, eyeBlockY, teams, view, control));
        switch (room.gameType()) {
            case "hardpoint", "searchanddestroy" -> {
                var perspective = target == null ? player : target;
                gateway().findRoomRuntimeStatePort(room.roomId()).ifPresent(port -> ModNetworkChannel.sendToPlayer(
                        new ModeRuntimeStatePacket(port.runtimeStateSnapshot(perspective)), player));
            }
        }
        long focus = terrainSurvey.tileAt(camera.getBlockX(), camera.getBlockZ());
        long nextTile = seat.terrain.request(ceiling, view == null ? null : view.target(), focus, terrainSurvey.tileCount());
        if (nextTile >= 0) {
            var tile = terrainSurvey.packet(seat.room, player.getUUID(), ceiling, nextTile);
            if (tile != null) {
                NarrateNetwork.send(player, tile);
                seat.terrain.delivered();
            }
        }
    }

    private static List<Team> teams(ServerPlayer viewer, ModeRoomReadPort room, Match match, ServerLevel level) {
        var query = new RosterQuery(viewer, room.roomId());
        QUERY.set(query);
        try {
            gateway().findRoomRosterPort(room.roomId()).ifPresent(port -> port.requestRosterPreview(viewer));
        } finally {
            QUERY.remove();
        }
        Map<String, List<Actor>> byTeam = new LinkedHashMap<>();
        var scores = room.getTeamScoresSnapshot();
        var labels = new HashMap<String, String>();
        room.teamDescriptors().forEach(team -> {
            byTeam.putIfAbsent(team.teamName(), new ArrayList<>());
            labels.put(team.teamName(), team.displayNameKey());
        });
        var snapshotPlayers = new HashMap<UUID, PlayerInfo>();
        query.roster.values().forEach(rows -> rows.forEach(row -> snapshotPlayers.put(row.uuid(), row)));
        var players = viewer.server.getPlayerList();
        var candidates = snapshotPlayers.isEmpty() ? players.getPlayers()
                : snapshotPlayers.keySet().stream().map(players::getPlayer).filter(Objects::nonNull).toList();
        for (ServerPlayer candidate : candidates) {
            UUID id = candidate.getUUID();
            if (!room.containsJoinedPlayer(id)) continue;
            String team = room.findTeamNameByPlayer(candidate).orElse(null);
            if (team == null) continue;
            var row = snapshotPlayers.get(id);
            var totals = match.totals.computeIfAbsent(id, unused -> new Totals());
            boolean here = candidate.level() == level;
            boolean alive = here && candidate.isAlive() && !candidate.isSpectator() && (row == null || row.isAlive());
            byTeam.computeIfAbsent(team, unused -> new ArrayList<>()).add(new Actor(id, candidate.getGameProfile().getName(),
                    here ? candidate.getId() : -1, row == null ? totals.kills : row.kills(), row == null ? totals.deaths : row.deaths(),
                    alive, (float) candidate.getX(), (float) candidate.getZ(), candidate.getYRot(), candidate.getBlockY()));
        }
        var result = new ArrayList<Team>();
        byTeam.forEach((key, actors) -> {
            actors.sort(Comparator.comparing(Actor::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Actor::player));
            result.add(new Team(key, labels.getOrDefault(key, key), scores.getOrDefault(key, 0),
                    List.copyOf(actors.subList(0, Math.min(NarrateNetwork.ROSTER_LIMIT, actors.size())))));
        });
        result.sort(Comparator.comparingInt(team -> switch (team.key().toLowerCase(java.util.Locale.ROOT)) {
            case "red", "kortac" -> -2;
            case "blue", "specgru" -> -1;
            default -> 0;
        }));
        return List.copyOf(result.subList(0, Math.min(result.size(), NarrateNetwork.TEAM_LIMIT)));
    }

    private static Actor actor(List<Team> teams, UUID id) {
        for (Team team : teams) for (Actor candidate : team.actors())
            if (candidate.player().equals(id) && candidate.entity() >= 0) return candidate;
        return null;
    }

    private static void selectFirst(Seat seat, List<Team> teams) {
        Team preferred = teams.stream().filter(team -> team.key().equals(seat.team)).findFirst().orElse(null);
        if (preferred != null && first(seat, preferred)) return;
        for (Team team : teams) if (first(seat, team)) return;
        seat.target = null;
    }

    private static boolean first(Seat seat, Team team) {
        for (Actor actor : team.actors()) {
            if (actor.entity() >= 0) {
                seat.team = team.key();
                seat.target = actor.player();
                return true;
            }
        }
        return false;
    }

    private static void selectNext(Seat seat, List<Team> teams) {
        UUID firstPlayer = null;
        String firstTeam = null;
        boolean followNext = false;
        seat.free = false;
        for (Team team : teams) {
            for (Actor actor : team.actors()) {
                if (actor.entity() < 0) continue;
                if (followNext) {
                    seat.target = actor.player();
                    seat.team = team.key();
                    return;
                }
                if (firstPlayer == null) {
                    firstPlayer = actor.player();
                    firstTeam = team.key();
                }
                followNext = actor.player().equals(seat.target);
            }
        }
        seat.target = firstPlayer;
        if (firstTeam != null) seat.team = firstTeam;
    }

    private static void selectTeam(Seat seat, List<Team> teams) {
        int index = -1;
        for (int i = 0; i < teams.size(); i++) if (teams.get(i).key().equals(seat.team)) index = i;
        for (int step = 1; step <= teams.size(); step++) if (first(seat, teams.get((index + step) % teams.size()))) break;
        seat.free = false;
    }

    private static View view(ServerPlayer player, String team, Match match) {
        var gunner = IGunOperator.fromLivingEntity(player);
        var reload = gunner.getSynReloadState();
        var totals = match.totals.get(player.getUUID());
        var rewards = StreakAccess.read(player, totals == null ? 0 : totals.streak);
        return new View(player.getUUID(), team == null ? "" : team, rewards.streak(), gunner.getSynAimingProgress(),
                reload != null && reload.getCountDown() > 0, player.getMainHandItem().copy(), player.getOffhandItem().copy(),
                weapon(player.getInventory().getItem(0)), weapon(player.getInventory().getItem(1)), rewards.rewards(),
                player.getHealth(), player.getMaxHealth(), ThrowableInventoryService.getActiveSlot(player),
                List.of(ThrowableInventoryService.getDisplayStack(player, 0).copy(),
                        ThrowableInventoryService.getDisplayStack(player, 1).copy()));
    }

    private static Weapon weapon(ItemStack item) {
        var gun = IGun.getIGunOrNull(item);
        return gun == null ? new Weapon(item.copy(), -1, -1)
                : new Weapon(item.copy(), Math.max(0, gun.getCurrentAmmoCount(item)), Math.max(0, gun.getDummyAmmoAmount(item)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void death(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        var room = gateway().findPlayerRoomReadPort(victim).orElse(null);
        if (room == null || !room.containsJoinedPlayer(victim.getUUID()) || !room.canDealDamage()) return;
        Match match = running(victim.server, room);
        if (match == null) return;
        var dead = match.totals.computeIfAbsent(victim.getUUID(), unused -> new Totals());
        dead.deaths++;
        dead.streak = 0;
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer player ? player : null;
        String victimTeam = room.findTeamNameByPlayer(victim).orElse("");
        boolean credited = killer != null && killer != victim && room.containsJoinedPlayer(killer.getUUID());
        String killerTeam = credited ? room.findTeamNameByPlayer(killer).orElse("") : victimTeam;
        if (credited && !killerTeam.equals(victimTeam)) {
            var stats = match.totals.computeIfAbsent(killer.getUUID(), unused -> new Totals());
            stats.kills++;
            stats.streak++;
        }
        var notice = new Notice(room.roomId().encode(), credited ? killer.getGameProfile().getName() : "",
                victim.getGameProfile().getName(), killerTeam, victimTeam,
                credited ? killer.getMainHandItem().copy() : ItemStack.EMPTY, null);
        notice(victim.server, room.roomId(), match.generation, notice);
    }

    public static void rewardNotice(ServerPlayer listener, ResourceLocation reward, String actorName) {
        if (!listener.getGameProfile().getName().equals(actorName)) return;
        var room = gateway().findPlayerRoomReadPort(listener).orElse(null);
        if (room == null) return;
        Match match = running(listener.server, room);
        if (match == null) return;
        notice(listener.server, room.roomId(), match.generation, new Notice(room.roomId().encode(), actorName, "",
                room.findTeamNameByPlayer(listener).orElse(""), "", ItemStack.EMPTY, reward));
    }

    private static void notice(MinecraftServer server, RoomId id, UUID generation, Notice packet) {
        SEATS.forEach((uuid, seat) -> {
            var viewer = server.getPlayerList().getPlayer(uuid);
            if (viewer != null && seat.room.equals(id) && generation.equals(seat.match)) NarrateNetwork.send(viewer, packet);
        });
    }

    @SubscribeEvent
    public static void fire(GunFireEvent event) {
        if (event.getLogicalSide().isServer() && event.getShooter() instanceof ServerPlayer player)
            cue(player, Cue.SHOOT);
    }

    @SubscribeEvent
    public static void reload(GunReloadEvent event) {
        if (event.getLogicalSide().isServer() && event.getEntity() instanceof ServerPlayer player)
            cue(player, Cue.RELOAD);
    }

    private static void cue(ServerPlayer actor, Cue cue) {
        if (SEATS.isEmpty()) return;
        SEATS.forEach((uuid, seat) -> {
            if (seat.free || !actor.getUUID().equals(seat.target)) return;
            var viewer = actor.server.getPlayerList().getPlayer(uuid);
            if (viewer != null && seat.match != null && viewer.getCamera() == actor)
                NarrateNetwork.send(viewer, new CameraCue(actor.getUUID(), cue));
        });
    }

    private static void leave(ServerPlayer player) {
        Seat seat = SEATS.remove(player.getUUID());
        if (seat != null) leaveMatch(player, seat);
    }

    private static void leaveMatch(ServerPlayer player, Seat seat) {
        boolean open = seat.match != null;
        seat.control = null;
        seat.match = seat.target = null;
        seat.team = null;
        seat.free = false;
        restore(player);
        if (open) NarrateNetwork.send(player, Broadcast.END);
    }

    public static List<ServerPlayer> controlResultViewers(ServerPlayer recipient, String mapName) {
        var room = RoomId.of("control", mapName);
        return SEATS.entrySet().stream().filter(entry -> entry.getValue().match != null && entry.getValue().room.equals(room))
                .map(entry -> recipient.server.getPlayerList().getPlayer(entry.getKey()))
                .filter(viewer -> viewer != null && viewer != recipient && NarrateNetwork.supported(viewer))
                .toList();
    }

    public static RoomId sndRoom(ServerPlayer operator) {
        return gateway().findPlayerRoomReadPort(operator).filter(room -> room.gameType().equals("searchanddestroy"))
                .map(ModeRoomReadPort::roomId).orElse(null);
    }

    public static void playSndCue(RoomId room, ServerLevel level, SoundEvent sound, SoundSource source,
                                  float volume, Vec3 position) {
        if (room == null || sound == null) return;
        Match match = MATCHES.get(room);
        if (match == null) return;
        var holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);
        double range = sound.getRange(volume);
        for (var entry : SEATS.entrySet()) {
            Seat seat = entry.getValue();
            if (!seat.room.equals(room) || !match.generation.equals(seat.match)) continue;
            ServerPlayer viewer = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (viewer == null || viewer.serverLevel() != level || !NarrateNetwork.supported(viewer)
                    || viewer.connection == null) continue;
            Vec3 listener = viewer.getCamera().getEyePosition();
            // Nearby viewers already receive the original positional sound from the level.
            if (position != null && viewer.distanceToSqr(position) < range * range
                    && listener.distanceToSqr(position) < range * range) continue;
            float gain = position == null ? volume : volume * .65f;
            viewer.connection.send(new ClientboundSoundPacket(holder, source, listener.x, listener.y, listener.z,
                    gain, 1f, level.random.nextLong()));
        }
    }

    private static void restore(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(RETURN_KEY, Tag.TAG_COMPOUND)) return;
        CompoundTag tag = data.getCompound(RETURN_KEY);
        var level = level(player.server, tag.getString("dimension"));
        if (level == null) level = player.server.overworld();
        if (player.getCamera() != player) player.setCamera(player);
        player.setGameMode(GameType.byId(tag.getInt("mode")));
        teleport(player, level, tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"), tag.getFloat("yaw"), tag.getFloat("pitch"));
        data.remove(RETURN_KEY);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        leave(player);
        LAST_REQUEST.remove(player.getUUID());
        LAST_PREVIEW.remove(player.getUUID());
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) restore(player);
    }

    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        for (var player : event.getServer().getPlayerList().getPlayers()) leave(player);
        SEATS.clear();
        MATCHES.clear();
        LAST_REQUEST.clear();
        LAST_PREVIEW.clear();
    }

    private static boolean active(ModeRoomReadPort room) {
        return room.isStarted() && !room.isWaitingPhase();
    }

    private static Match running(MinecraftServer server, ModeRoomReadPort room) {
        if (!active(room)) return null;
        if ("ENDED".equals(room.phaseName())) return MATCHES.get(room.roomId());
        var service = RoomTerminationService.get(server);
        var generation = service.generation(room.roomId());
        if (!service.valid(room.roomId(), generation)) return null;
        return MATCHES.compute(room.roomId(), (id, last) ->
                last == null || !generation.equals(last.generation) ? new Match(generation) : last);
    }

    private static void teleport(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        player.teleportTo(level, x, y, z, yaw, pitch);
    }

    private static ServerLevel level(MinecraftServer server, String dimension) {
        var id = ResourceLocation.tryParse(dimension);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    private static RoomId parse(String key) {
        try { return RoomId.decode(key); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private static com.cdp.codpattern.compat.fpsmatch.FpsMatchGateway gateway() {
        return FpsMatchGatewayProvider.gateway();
    }
}
