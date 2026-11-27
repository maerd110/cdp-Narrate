package com.cdp.narrate.client;

import com.cdp.narrate.NarrateNetwork.Broadcast;

/** Projects Minecraft X/Z onto the HUD, relative to the centre of the viewport. */
final class MapProjection {
    private final double centerX, centerZ, cosScale, sinScale;
    final double pixelsPerBlock;
    final float rotationDegrees;

    MapProjection(double centerX, double centerZ, double pixelsPerBlock, float rotationDegrees) {
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.pixelsPerBlock = pixelsPerBlock;
        this.rotationDegrees = rotationDegrees;
        double radians = Math.toRadians(rotationDegrees);
        cosScale = Math.cos(radians) * pixelsPerBlock;
        sinScale = Math.sin(radians) * pixelsPerBlock;
    }

    static MapProjection overview(Broadcast data, int width, int height) {
        double scale = Math.min(width / data.width(), height / data.depth());
        return new MapProjection(data.minX() + data.width() / 2, data.minZ() + data.depth() / 2, scale, 0);
    }

    static MapProjection follow(double x, double z, float yaw, int width, int height, double arenaSpan) {
        double visibleBlocks = Math.max(1, Math.min(72, arenaSpan * .55));
        return new MapProjection(x, z, Math.min(width, height) / visibleBlocks, 180f - yaw);
    }

    double x(double worldX, double worldZ) {
        return (worldX - centerX) * cosScale - (worldZ - centerZ) * sinScale;
    }

    double y(double worldX, double worldZ) {
        return (worldX - centerX) * sinScale + (worldZ - centerZ) * cosScale;
    }
}
