package ru.gor.topdownmap;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class MapConfig {
    public static final ModConfigSpec SPEC;
    public static final MapConfig CONFIG;

    public final ModConfigSpec.IntValue port;
    public final ModConfigSpec.IntValue tileSize;
    public final ModConfigSpec.IntValue cacheSeconds;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        CONFIG = new MapConfig(builder);
        SPEC = builder.build();
    }

    private MapConfig(ModConfigSpec.Builder builder) {
        builder.comment("GOR Top-down Map server settings").push("web");
        port = builder
                .comment("HTTP port used by the map.")
                .defineInRange("port", 8080, 1024, 65535);
        builder.pop();

        builder.comment("Tile generation settings").push("render");
        tileSize = builder
                .comment("Pixel size of a tile. A smaller tile keeps server tick time predictable.")
                .defineInRange("tileSize", 128, 128, 256);
        cacheSeconds = builder
                .comment("How long generated tiles stay in memory.")
                .defineInRange("cacheSeconds", 300, 10, 86400);
        builder.pop();
    }

    private MapConfig() {
        throw new UnsupportedOperationException();
    }
}
