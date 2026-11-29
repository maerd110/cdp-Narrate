package com.cdp.narrate;

import com.cdp.codpattern.app.match.model.RoomId;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class TerrainSurvey {
    private static final int SIDE = NarrateNetwork.TILE_SIZE;
    private static final int EMPTY = 0xFF161C22;
    private static final int CACHED_TILES = 128;
    private static final int COLUMNS_PER_TICK = 2048;
    private static final int BLOCK_CHECKS_PER_TICK = 32768;
    private static final int CHUNK_LOADS_PER_TICK = 2;

    private record TileKey(int ceiling, long index) {}
    private record Request(TileKey tile, int tick) {}

    private final ServerLevel level;
    private final int originX, originZ, width, height, across;
    private final long tileCount;
    private final int minimumY, maximumY;
    private final Map<TileKey, int[]> cache = new LinkedHashMap<>(16, .75f, true);
    private final Map<UUID, Request> waiting = new LinkedHashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private TileJob active;
    private int now;

    TerrainSurvey(ServerLevel level, AABB bounds) {
        this.level = level;
        originX = (int) Math.floor(bounds.minX);
        originZ = (int) Math.floor(bounds.minZ);
        width = (int) Math.ceil(bounds.maxX) - originX;
        height = (int) Math.ceil(bounds.maxZ) - originZ;
        across = (width - 1) / SIDE + 1;
        tileCount = (long) across * ((height - 1) / SIDE + 1);
        minimumY = level.getMinBuildHeight();
        maximumY = level.getMaxBuildHeight() - 1;
    }

    int ceiling(int eyeY) { return Math.max(minimumY - 1, Math.min(maximumY, eyeY)); }
    long tileCount() { return tileCount; }

    long tileAt(int worldX, int worldZ) {
        int x = Math.max(0, Math.min(width - 1, worldX - originX));
        int z = Math.max(0, Math.min(height - 1, worldZ - originZ));
        return (long) (z / SIDE) * across + x / SIDE;
    }

    // The sequential position is independent of the shared tile cache. Remember only out-of-order
    // deliveries so a moving camera can get its current tile early without duplicating it later.
    static final class Cursor {
        private static final int MAX_EARLY_TILES = 256;
        private static final int FLOOR_SETTLE_TICKS = 10;
        private final Set<Long> sentAhead = new HashSet<>();
        private long next;
        private long pending = -1;
        private Integer ceiling;
        private UUID target;
        private boolean preferCamera;
        private Integer displayedHeight;
        private int candidateHeight, candidateSince;

        int stableHeight(int height, int now) {
            if (displayedHeight == null) {
                displayedHeight = candidateHeight = height;
                candidateSince = now;
            } else if (height != candidateHeight) {
                candidateHeight = height;
                candidateSince = now;
            } else if (height != displayedHeight && now - candidateSince >= FLOOR_SETTLE_TICKS) {
                displayedHeight = height;
            }
            return displayedHeight;
        }

        long request(int height, UUID cameraTarget, long focus, long count) {
            if (ceiling == null || ceiling != height) {
                sentAhead.clear();
                next = 0;
                pending = -1;
                preferCamera = true;
                ceiling = height;
            } else if (!java.util.Objects.equals(target, cameraTarget)) {
                pending = -1;
                preferCamera = true;
            }
            target = cameraTarget;
            if (next >= count) return -1;
            if (pending < 0) {
                boolean canPrioritize = preferCamera && focus > next && !sentAhead.contains(focus)
                        && sentAhead.size() < MAX_EARLY_TILES;
                pending = canPrioritize ? focus : next;
            }
            return pending;
        }

        void delivered() {
            if (pending == next) {
                do { next++; } while (sentAhead.remove(next));
                preferCamera = true;
            } else {
                sentAhead.add(pending);
                preferCamera = false; // Reserve the next delivery for the rest of the room.
            }
            pending = -1;
        }
    }

    private int offsetX(long index) { return (int) (index % across) * SIDE; }
    private int offsetZ(long index) { return (int) (index / across) * SIDE; }

    NarrateNetwork.Terrain packet(RoomId room, UUID viewer, int ceiling, long tileIndex) {
        if (tileIndex < 0 || tileIndex >= tileCount) return null;
        var key = new TileKey(ceiling, tileIndex);
        var pixels = cache.get(key);
        if (pixels == null) {
            if (active != null && active.key.equals(key)) waiting.remove(viewer);
            else waiting.put(viewer, new Request(key, now));
            return null;
        }
        waiting.remove(viewer);
        int x = offsetX(tileIndex), z = offsetZ(tileIndex);
        return new NarrateNetwork.Terrain(room.encode(), ceiling, x, z,
                Math.min(SIDE, width - x), Math.min(SIDE, height - z), pixels);
    }

    void tick(int tick) {
        now = tick;
        // Requests are refreshed by each active seat every two ticks. On camera changes the same seat
        // replaces its request, while other seats keep their position in the queue.
        waiting.values().removeIf(request -> now - request.tick() > 2);
        if (active == null && !waiting.isEmpty()) {
            TileKey next = waiting.values().iterator().next().tile();
            waiting.values().removeIf(request -> request.tile().equals(next));
            active = new TileJob(next);
        }
        if (active != null && active.advance()) {
            if (cache.size() >= CACHED_TILES) cache.remove(cache.keySet().iterator().next());
            cache.put(active.key, active.pixels);
            active = null;
        }
    }

    private final class TileJob {
        private final TileKey key;
        private final int offsetX, offsetZ, tileWidth, haloX, haloZ, scanWidth, scanHeight;
        private final int[] pixels;
        private final int[] previousRow;
        private int cursor, west;
        private int nextY = Integer.MAX_VALUE;

        TileJob(TileKey key) {
            this.key = key;
            offsetX = offsetX(key.index());
            offsetZ = offsetZ(key.index());
            tileWidth = Math.min(SIDE, width - offsetX);
            int tileHeight = Math.min(SIDE, height - offsetZ);
            // The first row and column inside the map need the same north/west neighbours they would
            // have if the entire room were shaded as one raster.
            haloX = offsetX == 0 ? 0 : 1;
            haloZ = offsetZ == 0 ? 0 : 1;
            scanWidth = tileWidth + haloX;
            scanHeight = tileHeight + haloZ;
            previousRow = new int[scanWidth];
            pixels = new int[tileWidth * tileHeight];
        }

        boolean advance() {
            if (key.ceiling() < minimumY) {
                Arrays.fill(pixels, EMPTY);
                return true;
            }
            int loads = 0, checks = 0;
            for (int columns = 0; columns < COLUMNS_PER_TICK && checks < BLOCK_CHECKS_PER_TICK
                    && cursor < scanWidth * scanHeight; columns++) {
                int col = cursor % scanWidth, row = cursor / scanWidth;
                int x = originX + offsetX + col - haloX, z = originZ + offsetZ + row - haloZ;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) {
                    if (loads >= CHUNK_LOADS_PER_TICK) break;
                    chunk = level.getChunk(x >> 4, z >> 4);
                    loads++;
                }
                if (nextY == Integer.MAX_VALUE)
                    nextY = Math.min(key.ceiling(), chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15));
                int light = 0;
                while (nextY >= minimumY && checks < BLOCK_CHECKS_PER_TICK) {
                    checks++;
                    if (chunk.getSection(chunk.getSectionIndex(nextY)).hasOnlyAir()) {
                        nextY = (nextY & ~15) - 1;
                        continue;
                    }
                    pos.set(x, nextY, z);
                    MapColor color = chunk.getBlockState(pos).getMapColor(level, pos);
                    if (color != MapColor.NONE) {
                        int rgb = color.col;
                        int luminance = ((rgb >> 16 & 255) * 30 + (rgb >> 8 & 255) * 55 + (rgb & 255) * 15) / 100;
                        light = 34 + luminance * 2 / 3;
                        break;
                    }
                    nextY--;
                }
                if (light == 0 && nextY >= minimumY) break; // Continue this column next tick.
                int elevation = light == 0 ? minimumY : nextY;
                if (row >= haloZ && col >= haloX) {
                    int north = row == 0 ? elevation : previousRow[col];
                    int slope = Math.max(-8, Math.min(8, 2 * elevation - north - (col == 0 ? elevation : west)));
                    int lit = light + slope * 4;
                    pixels[(row - haloZ) * tileWidth + col - haloX] = light == 0 ? EMPTY
                            : 0xFF000000 | lit << 16 | (lit + 5) << 8 | lit + 9;
                }
                previousRow[col] = west = elevation;
                cursor++;
                nextY = Integer.MAX_VALUE;
            }
            return cursor == scanWidth * scanHeight;
        }
    }
}
