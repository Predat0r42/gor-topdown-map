package ru.gor.topdownmap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

public final class MapHttpServer {
    private final MinecraftServer server;
    private final MapRenderer renderer;
    private HttpServer httpServer;
    private ThreadPoolExecutor executor;

    public MapHttpServer(MinecraftServer server) {
        this.server = server;
        this.renderer = new MapRenderer(server);
    }

    public void start() {
        try {
            int port = MapConfig.CONFIG.port.get();
            httpServer = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
            executor = (ThreadPoolExecutor) Executors.newFixedThreadPool(4);
            httpServer.setExecutor(executor);
            httpServer.createContext("/", this::handleRoot);
            httpServer.createContext("/api/worlds", this::handleWorlds);
            httpServer.createContext("/api/players", this::handlePlayers);
            httpServer.createContext("/tiles/", this::handleTile);
            httpServer.start();
            GorMap.LOGGER.info("GOR Top-down Map by {} available at http://0.0.0.0:{}/", GorMap.CREDITS, port);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to start GOR Top-down Map HTTP server", exception);
        }
    }

    public void stop() {
        if (httpServer != null) {
            httpServer.stop(0);
            httpServer = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        renderer.clear();
    }

    private void handleRoot(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            send(exchange, 405, "text/plain; charset=utf-8", "Method not allowed".getBytes(StandardCharsets.UTF_8));
            return;
        }
        send(exchange, 200, "text/html; charset=utf-8", MapUi.INDEX.getBytes(StandardCharsets.UTF_8));
    }

    private void handleWorlds(HttpExchange exchange) throws IOException {
        JsonArray worlds = new JsonArray();
        for (ServerLevel level : server.getAllLevels()) {
            JsonObject world = new JsonObject();
            world.addProperty("id", level.dimension().location().toString());
            world.addProperty("name", level.dimension().location().getPath());
            worlds.add(world);
        }
        sendJson(exchange, worlds.toString());
    }

    private void handlePlayers(HttpExchange exchange) throws IOException {
        JsonArray players = new JsonArray();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            JsonObject marker = new JsonObject();
            marker.addProperty("name", player.getGameProfile().getName());
            marker.addProperty("world", player.serverLevel().dimension().location().toString());
            marker.addProperty("x", player.getX());
            marker.addProperty("y", player.getY());
            marker.addProperty("z", player.getZ());
            marker.addProperty("yaw", player.getYRot());
            players.add(marker);
        }
        sendJson(exchange, players.toString());
    }

    private void handleTile(HttpExchange exchange) throws IOException {
        String path = URLDecoder.decode(exchange.getRequestURI().getPath(), StandardCharsets.UTF_8);
        String[] parts = path.substring("/tiles/".length()).split("/");
        if (parts.length != 4 || !parts[3].endsWith(".png")) {
            send(exchange, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            return;
        }

        try {
            ResourceLocation dimension = ResourceLocation.parse(parts[0] + ":" + parts[1]);
            int tileX = Integer.parseInt(parts[2]);
            int tileZ = Integer.parseInt(parts[3].substring(0, parts[3].length() - 4));
            byte[] image = renderer.render(dimension, tileX, tileZ);
            send(exchange, 200, "image/png", image);
        } catch (IllegalArgumentException | IOException exception) {
            GorMap.LOGGER.warn("Unable to render map tile {}", path, exception);
            send(exchange, 404, "text/plain; charset=utf-8", "Tile unavailable".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void sendJson(HttpExchange exchange, String json) throws IOException {
        send(exchange, 200, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private void send(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "public, max-age=30");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

}
