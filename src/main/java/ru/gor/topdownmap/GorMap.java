package ru.gor.topdownmap;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

@Mod(GorMap.MOD_ID)
public final class GorMap {
    public static final String MOD_ID = "gortopdownmap";
    public static final String CREDITS = "Castor+Copilot for SUSI";
    public static final Logger LOGGER = LogUtils.getLogger();

    private MapHttpServer httpServer;

    public GorMap(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, MapConfig.SPEC);
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class, this::onServerStarting);
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, this::onServerStopping);
    }

    private void onServerStarting(ServerStartingEvent event) {
        httpServer = new MapHttpServer(event.getServer());
        httpServer.start();
    }

    private void onServerStopping(ServerStoppingEvent event) {
        if (httpServer != null) {
            httpServer.stop();
            httpServer = null;
        }
    }
}
