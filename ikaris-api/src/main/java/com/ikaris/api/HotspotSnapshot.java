package com.ikaris.api;

/**
 * Immutable snapshot of a chunk's entity and tile-entity load.
 */
public record HotspotSnapshot(
        String world,
        int chunkX,
        int chunkZ,
        int entityCount,
        int tileEntityCount,
        String dominantEntityType,
        int score
) {
    public int blockX() {
        return chunkX * 16 + 8;
    }

    public int blockZ() {
        return chunkZ * 16 + 8;
    }
}
