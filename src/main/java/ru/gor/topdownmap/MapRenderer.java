package ru.gor.topdownmap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;

public final class MapRenderer {
    private final MinecraftServer server;
    private final Map<TileKey, CachedTile> cache = new ConcurrentHashMap<>();
    private final Semaphore renderPermit = new Semaphore(1, true);

    public MapRenderer(MinecraftServer server) {
        this.server = server;
    }

    public byte[] render(ResourceLocation dimension, int tileX, int tileZ) throws IOException {
        TileKey key = new TileKey(dimension, tileX, tileZ);
        CachedTile cached = cache.get(key);
        long now = System.nanoTime();
        if (cached != null && now - cached.createdAt < MapConfig.CONFIG.cacheSeconds.get() * 1_000_000_000L) {
            return cached.bytes;
        }

        boolean acquired = false;
        try {
            renderPermit.acquire();
            acquired = true;
            CompletableFuture<byte[]> result = new CompletableFuture<>();
            server.execute(() -> {
                try {
                    loadAndRender(dimension, tileX, tileZ, result);
                } catch (Throwable throwable) {
                    result.completeExceptionally(throwable);
                }
            });

            byte[] bytes = result.get();
            cache.put(key, new CachedTile(bytes, now));
            return bytes;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Tile render interrupted", exception);
        } catch (ExecutionException exception) {
            throw new IOException("Tile render failed", exception.getCause());
        } finally {
            if (acquired) {
                renderPermit.release();
            }
        }
    }

    public void clear() {
        cache.clear();
    }

    private void loadAndRender(ResourceLocation dimension, int tileX, int tileZ, CompletableFuture<byte[]> result) {
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (level == null) {
            result.completeExceptionally(new IOException("Unknown dimension " + dimension));
            return;
        }

        int size = MapConfig.CONFIG.tileSize.get();
        int blockOffsetX = tileX * size;
        int blockOffsetZ = tileZ * size;
        int chunksPerTile = (size + 15) / 16;
        int firstChunkX = blockOffsetX >> 4;
        int firstChunkZ = blockOffsetZ >> 4;
        CompletableFuture<?>[] chunkTasks = new CompletableFuture<?>[(chunksPerTile + 1) * chunksPerTile];

        int taskIndex = 0;
        for (int chunkX = 0; chunkX < chunksPerTile + 1; chunkX++) {
            for (int chunkZ = 0; chunkZ < chunksPerTile; chunkZ++) {
                chunkTasks[taskIndex++] = level.getChunkSource().getChunkFuture(
                        firstChunkX + chunkX,
                        firstChunkZ + chunkZ,
                        ChunkStatus.FULL,
                        true
                );
            }
        }

        CompletableFuture.allOf(chunkTasks).whenComplete((ignored, throwable) -> {
            if (throwable != null) {
                result.completeExceptionally(throwable);
                return;
            }
            server.execute(() -> {
                try {
                    result.complete(renderOnServerThread(level, tileX, tileZ, chunkTasks, firstChunkX, firstChunkZ));
                } catch (Throwable error) {
                    result.completeExceptionally(error);
                }
            });
        });
    }

    private byte[] renderOnServerThread(
            ServerLevel level,
            int tileX,
            int tileZ,
            CompletableFuture<?>[] chunkTasks,
            int firstChunkX,
            int firstChunkZ
    ) throws IOException {
        int size = MapConfig.CONFIG.tileSize.get();
        int blockOffsetX = tileX * size;
        int blockOffsetZ = tileZ * size;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        int chunksPerTile = (size + 15) / 16;
        ChunkAccess[][] chunks = new ChunkAccess[chunksPerTile + 1][chunksPerTile];

        int taskIndex = 0;
        for (int chunkX = 0; chunkX < chunksPerTile + 1; chunkX++) {
            for (int chunkZ = 0; chunkZ < chunksPerTile; chunkZ++) {
                int chunkWorldX = firstChunkX + chunkX;
                int chunkWorldZ = firstChunkZ + chunkZ;
                @SuppressWarnings("unchecked")
                CompletableFuture<ChunkResult<ChunkAccess>> task =
                        (CompletableFuture<ChunkResult<ChunkAccess>>) chunkTasks[taskIndex++];
                chunks[chunkX][chunkZ] = task.join().orElseThrow(
                        () -> new IOException("Chunk load failed: " + chunkWorldX + ", " + chunkWorldZ)
                );
            }
        }

        for (int localZ = 0; localZ < size; localZ++) {
            for (int localX = 0; localX < size; localX++) {
                int worldX = blockOffsetX + localX;
                int worldZ = blockOffsetZ + localZ;
                ChunkAccess chunk = chunks[localX >> 4][localZ >> 4];
                int height = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, worldX & 15, worldZ & 15);
                BlockPos pos = new BlockPos(worldX, Math.max(level.getMinBuildHeight(), height - 1), worldZ);
                BlockState state = chunk.getBlockState(pos);
                MapColor mapColor = state.getMapColor(level, pos);
                int color = mapColor.col;

                int neighborWorldX = worldX + Math.min(1, size - localX - 1);
                ChunkAccess neighborChunk = chunks[(neighborWorldX >> 4) - firstChunkX][localZ >> 4];
                int neighborHeight = neighborChunk.getHeight(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        neighborWorldX & 15,
                        worldZ & 15
                );
                int shade = Math.max(-35, Math.min(35, (height - neighborHeight) * 12));
                image.setRGB(localX, localZ, shade(color, shade));
            }
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private static int shade(int color, int shade) {
        int red = clamp(((color >>> 16) & 0xff) + shade);
        int green = clamp(((color >>> 8) & 0xff) + shade);
        int blue = clamp((color & 0xff) + shade);
        return (red << 16) | (green << 8) | blue;
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private record TileKey(ResourceLocation dimension, int tileX, int tileZ) {
    }

    private record CachedTile(byte[] bytes, long createdAt) {
    }
}
