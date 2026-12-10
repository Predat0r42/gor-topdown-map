package ru.gor.topdownmap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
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

public final class MapRenderer {
    private final MinecraftServer server;
    private final Map<TileKey, CachedTile> cache = new ConcurrentHashMap<>();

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

        CompletableFuture<byte[]> result = new CompletableFuture<>();
        server.execute(() -> {
            try {
                result.complete(renderOnServerThread(dimension, tileX, tileZ));
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        });

        try {
            byte[] bytes = result.get();
            cache.put(key, new CachedTile(bytes, now));
            return bytes;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Tile render interrupted", exception);
        } catch (ExecutionException exception) {
            throw new IOException("Tile render failed", exception.getCause());
        }
    }

    public void clear() {
        cache.clear();
    }

    private byte[] renderOnServerThread(ResourceLocation dimension, int tileX, int tileZ) throws IOException {
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (level == null) {
            throw new IOException("Unknown dimension " + dimension);
        }

        int size = MapConfig.CONFIG.tileSize.get();
        int blockOffsetX = tileX * size;
        int blockOffsetZ = tileZ * size;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);

        for (int localZ = 0; localZ < size; localZ++) {
            for (int localX = 0; localX < size; localX++) {
                int worldX = blockOffsetX + localX;
                int worldZ = blockOffsetZ + localZ;
                int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, worldX, worldZ);
                BlockPos pos = new BlockPos(worldX, Math.max(level.getMinBuildHeight(), height - 1), worldZ);
                BlockState state = level.getBlockState(pos);
                MapColor mapColor = state.getMapColor(level, pos);
                int color = mapColor.col;

                int neighborHeight = level.getHeight(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        worldX + Math.min(1, size - localX - 1),
                        worldZ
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
