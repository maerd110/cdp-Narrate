package com.cdp.narrate;

import com.cdp.codpattern.app.match.model.RoomId;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;

final class TerrainSurvey {
    private static final int RESOLUTION = NarrateNetwork.RASTER_LIMIT;
    private final ServerLevel level;
    private final AABB bounds;
    private final int width, height;
    private final int[] pixels;
    private final int[] elevations;
    private final int minimumY, maximumY;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int index;

    TerrainSurvey(ServerLevel level, AABB bounds) {
        this.level = level;
        this.bounds = bounds;
        double longest = Math.max(1, Math.max(bounds.getXsize(), bounds.getZsize()));
        int side = Math.min(RESOLUTION, (int) Math.ceil(longest * 1.5));
        width = Math.max(1, (int) Math.round(side * bounds.getXsize() / longest));
        height = Math.max(1, (int) Math.round(side * bounds.getZsize() / longest));
        minimumY = Math.max(level.getMinBuildHeight(), (int) Math.floor(bounds.minY) - 1);
        maximumY = Math.min(level.getMaxBuildHeight() - 1, (int) Math.ceil(bounds.maxY) - 1);
        pixels = new int[width * height];
        elevations = new int[pixels.length];
    }

    void tick() {
        int loads = 0;
        for (int cells = 0; cells < 950 && index < pixels.length; cells++) {
            int col = index % width, row = index / width;
            int x = (int) Math.floor(bounds.minX + (col + .5) * bounds.getXsize() / width);
            int z = (int) Math.floor(bounds.minZ + (row + .5) * bounds.getZsize() / height);
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) {
                if (loads >= 2) break;
                chunk = level.getChunk(x >> 4, z >> 4);
                loads++;
            }
            pixels[index] = sample(chunk, x, z, col, row);
            index++;
        }
    }

    private int sample(LevelChunk chunk, int x, int z, int col, int row) {
        int surface = Math.min(maximumY, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15));
        for (int y = surface; y >= minimumY; y--) {
            pos.set(x, y, z);
            BlockState state = chunk.getBlockState(pos);
            MapColor color = state.getMapColor(level, pos);
            if (color == MapColor.NONE) continue;
            elevations[index] = y;
            int north = row == 0 ? y : elevations[index - width];
            int west = col == 0 ? y : elevations[index - 1];
            int slope = Math.max(-8, Math.min(8, 2 * y - north - west));
            int base = color.col;
            int luminance = ((base >> 16 & 255) * 30 + (base >> 8 & 255) * 55 + (base & 255) * 15) / 100;
            int lit = 34 + luminance * 2 / 3 + slope * 4;
            return 0xFF000000 | lit << 16 | (lit + 5) << 8 | lit + 9;
        }
        elevations[index] = minimumY;
        return 0xFF161C22;
    }

    boolean ready() { return index == pixels.length; }
    NarrateNetwork.Terrain packet(RoomId room) { return new NarrateNetwork.Terrain(room.encode(), width, height, pixels); }
}
