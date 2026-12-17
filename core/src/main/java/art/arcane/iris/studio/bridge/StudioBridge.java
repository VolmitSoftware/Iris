/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.studio.bridge;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.map.blocks.BlockSource;
import art.arcane.iris.studio.map.blocks.BlockTiles;
import art.arcane.iris.studio.map.StudioAssets;
import art.arcane.iris.studio.map.StudioHover;
import art.arcane.iris.studio.map.StudioPicks;
import art.arcane.iris.studio.imagemap.ImageMapPreviews;
import art.arcane.iris.studio.map.PalettePatterns;
import art.arcane.iris.studio.noise.NoiseSources;
import art.arcane.iris.studio.noise.NoiseTile;
import art.arcane.iris.studio.scene.SceneBakeTiming;
import art.arcane.iris.studio.scene.SceneBlocks;
import art.arcane.iris.studio.scene.SceneEntry;
import art.arcane.iris.studio.scene.SceneForm;
import art.arcane.iris.studio.scene.SceneRequest;
import art.arcane.iris.studio.scene.SceneSizes;
import art.arcane.iris.studio.scene.SceneView;
import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.studio.view.GuiMarker;
import art.arcane.iris.studio.view.GuiOverlay;
import art.arcane.iris.studio.view.PregenRenderSnapshot;
import art.arcane.iris.studio.view.PregeneratorJob;
import art.arcane.volmlib.util.function.NoiseProvider;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * An Iris Studio app's connection to one world: HTTP on the loopback interface, on a free port, each request carrying
 * the bridge's token as {@code Authorization: Bearer <token>}. JSON for the world, hovers and players; tiles in
 * {@link StudioTile}; {@code /v1/events} streams {@link StudioEvents}. Requests run on a small pool of daemon threads,
 * so a busy studio cannot hold up the server.
 */
public final class StudioBridge implements AutoCloseable {
    private static final String API = "/v1/";
    /** The version of this API, sent with the world; it goes up only for a change that breaks apps built for the one before. */
    public static final int PROTOCOL = 1;
    private static final int TOKEN_BYTES = 24;
    private static final int DEFAULT_TILE_SIZE = 128;
    private static final int LARGEST_TILE_SIZE = 512;
    private static final double SMALLEST_BLOCKS_PER_PIXEL = 1D / 16D;
    private static final double LARGEST_BLOCKS_PER_PIXEL = 4_096D;
    private static final double SMALLEST_NOISE_BLOCKS_PER_PIXEL = 1D / 64D;
    private static final int LARGEST_PATTERN_BLOCKS_PER_COLUMN = 64;
    private static final int DEFAULT_IMAGE_MAP_PREVIEW_PIXELS = 768;
    private static final ModuleViewInfo PALETTES_VIEW = new ModuleViewInfo("iris:terrain/palettes", "Palettes",
            "The blocks each biome's palette layers place");
    private static final long DROPPED_TILE_KEPT_MINUTES = 10;
    private static final long ENTITY_WAIT_MILLIS = 3_000L;
    private static final String ASSETS_ENDPOINT = "assets/";
    private static final String ASSET_RETRY_SECONDS = "2";
    private static final long ASSET_CACHE_SECONDS = 86_400L;
    private static final String OVERRIDE_PREFIX = "set.";
    private static final int LARGEST_BODY_BYTES = 4 * 1024 * 1024;
    private static final long PACK_OPEN_TIMEOUT_MINUTES = 5;
    /** How long a bridge the studio switched away from stays up, so its answer naming the new bridge gets out first. */
    private static final long REPLACED_BRIDGE_GRACE_SECONDS = 5;
    private static final String VIEW_BIOMES = "biomes";
    private static final String VIEW_REGIONS = "regions";
    private static final String VIEW_RIVERS = "rivers";
    static final int STATUS_OK = 200;
    static final int STATUS_NO_CONTENT = 204;
    static final int STATUS_BAD_REQUEST = 400;
    static final int STATUS_UNAUTHORIZED = 401;
    static final int STATUS_FORBIDDEN = 403;
    static final int STATUS_NOT_FOUND = 404;
    static final int STATUS_METHOD_NOT_ALLOWED = 405;
    static final int STATUS_CONFLICT = 409;
    static final int STATUS_UNPROCESSABLE = 422;
    static final int STATUS_SERVER_ERROR = 500;
    static final int STATUS_UNAVAILABLE = 503;

    private static final String VIEW_HEIGHT = "height";
    private static final String GROUP_WORLD = "WORLD";
    private static final String GROUP_BIOME_LAYERS = "BIOME_LAYERS";
    private static final String GROUP_DIAGNOSTICS = "DIAGNOSTICS";

    private static final List<ViewInfo> VIEWS = List.of(
            new ViewInfo(VIEW_BIOMES, "Biomes", "The biome at each spot, in the biome's colour", GROUP_WORLD, "World"),
            new ViewInfo(VIEW_REGIONS, "Regions", "The region each spot belongs to", GROUP_WORLD, "World"),
            new ViewInfo(VIEW_HEIGHT, "Height", "Terrain height, from deep water to snowy peaks", GROUP_WORLD, "World"),
            new ViewInfo(VIEW_RIVERS, "Rivers", "Streams, rivers, falls, ponds, lakes, sea inlets, grottos and cave pools from the hydrology",
                    GROUP_WORLD, "World"),
            new ViewInfo("land-biomes", "Land biomes", "The land biome each spot would get, also where the sea is", GROUP_BIOME_LAYERS, "Biome layers"),
            new ViewInfo("sea-biomes", "Sea biomes", "The sea biome each spot would get, also where the land is", GROUP_BIOME_LAYERS, "Biome layers"),
            new ViewInfo("cave-biomes", "Cave biomes", "The cave biome under each spot", GROUP_BIOME_LAYERS, "Biome layers"),
            new ViewInfo("object-load", "Object load", "Configuration estimate of object density and chance, not measured performance",
                    GROUP_DIAGNOSTICS, "Diagnostics"),
            new ViewInfo("decorator-load", "Decorator load", "Configuration estimate of decorator chance and stacks, not measured performance",
                    GROUP_DIAGNOSTICS, "Diagnostics"),
            new ViewInfo("layer-load", "Layer load", "Configuration estimate of biome layer count, not measured performance",
                    GROUP_DIAGNOSTICS, "Diagnostics"),
            new ViewInfo("noise", "Noise", "The pack's generators and the built-in noise styles, from above or as terrain",
                    "GENERATORS", "Generators"),
            new ViewInfo("pregen", "Pregeneration", "The chunks of the running pregeneration as they are generated, with its progress", GROUP_WORLD, "World"),
            new ViewInfo("imageMaps","Image maps", "Terrain height, biomes or masks painted from a PNG, previewed over the world area they cover",
                    "GENERATORS", "Generators"));

    /** The studio's optional features that this bridge serves: the generated blocks on map tiles. */
    private static final List<String> FEATURES = List.of("blockTiles");

    private final StudioWorld world;
    /** One token per player the bridge was opened for, so each studio's teleports move its own player. */
    private final Map<String, Opener> openersByToken = new ConcurrentHashMap<>();
    private final Map<Opener, String> tokensByOpener = new ConcurrentHashMap<>();
    private final AtomicInteger packSwitchesRunning = new AtomicInteger();
    private volatile boolean worldClosed;
    private final Gson gson = new GsonBuilder().serializeNulls().create();
    private final HttpServer server;
    private final int port;
    private final ExecutorService workers;
    private final ScheduledExecutorService ticker;
    private final StudioEvents events;
    private final StudioScenes scenes = new StudioScenes();
    private final Runnable hotloadHook;
    private final Cache<String, AtomicBoolean> droppedTiles = Caffeine.newBuilder().expireAfterWrite(DROPPED_TILE_KEPT_MINUTES, TimeUnit.MINUTES).build();
    private volatile boolean closed;

    private StudioBridge(StudioWorld world) throws IOException {
        this.world = world;
        this.events = new StudioEvents(world, gson);
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.port = server.getAddress().getPort();
        this.workers = Executors.newFixedThreadPool(workerCount(), daemonThreads("Iris Studio Bridge"));
        this.ticker = Executors.newSingleThreadScheduledExecutor(daemonThreads("Iris Studio Events"));
        this.hotloadHook = events::hotloaded;
        server.setExecutor(workers);
        server.createContext(API, this::handle);
    }

    static StudioBridge start(StudioWorld world) throws IOException {
        StudioBridge bridge = new StudioBridge(world);
        bridge.server.start();
        bridge.ticker.scheduleWithFixedDelay(bridge::pollEvents, 0L, StudioEvents.POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
        GuiHost.get().registerHotloadHook(bridge.hotloadHook);
        return bridge;
    }

    public String worldName() {
        return world.name();
    }

    public int port() {
        return port;
    }

    /**
     * The token of the studio opened for {@code openerId}, made the first time that player asks.
     *
     * @param openerId the player the studio's teleports move, or null for the console
     */
    public String token(UUID openerId) {
        Opener opener = new Opener(openerId);
        return tokensByOpener.computeIfAbsent(opener, key -> {
            String token = newToken();
            openersByToken.put(token, key);
            return token;
        });
    }

    /** What the studio app opens to connect as {@code openerId}; it holds the token, so it is never logged. */
    public String link(UUID openerId) {
        return "iris-studio://127.0.0.1:" + port() + "/?token=" + token(openerId);
    }

    /** Asks {@code engines} for the world's engine from now on when the one in use has none running any more. */
    void useEnginesWhenStale(Supplier<Engine> engines) {
        world.useEnginesWhenStale(engines);
    }

    /**
     * Closes the bridge now that its world is gone, or once a pack switch it runs has answered, as that answer names
     * the bridge of the new world and must get out first.
     *
     * @return whether the bridge closes now
     */
    boolean closesWithWorld() {
        worldClosed = true;
        return packSwitchesRunning.get() == 0;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        GuiHost.get().unregisterHotloadHook(hotloadHook);
        ticker.shutdownNow();
        events.closeAll();
        server.stop(0);
        workers.shutdownNow();
    }

    private void pollEvents() {
        try {
            events.poll();
        } catch (Throwable error) {
            IrisLogging.debug("Studio events failed: " + error);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            allowAnyOrigin(exchange.getResponseHeaders());
            if ("OPTIONS".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(STATUS_NO_CONTENT, -1);
                exchange.close();
                return;
            }
            Opener opener = openerOf(exchange);
            if (opener == null) {
                throw new RequestError(STATUS_UNAUTHORIZED, "Missing or wrong token");
            }
            route(exchange, opener);
        } catch (RequestError error) {
            sendJson(exchange, error.status, new ErrorBody(error.getMessage()));
        } catch (CancellationException stopped) {
            sendJson(exchange, STATUS_UNAVAILABLE, new ErrorBody("The world stopped"));
        } catch (IOException clientHungUp) {
            exchange.close();
        } catch (Throwable error) {
            IrisLogging.reportError("Studio bridge request " + exchange.getRequestURI().getPath(), error);
            sendJson(exchange, STATUS_SERVER_ERROR, new ErrorBody(String.valueOf(error.getMessage())));
        }
    }

    private void route(HttpExchange exchange, Opener opener) throws IOException {
        String endpoint = exchange.getRequestURI().getPath().substring(API.length());
        Query query = Query.of(exchange.getRequestURI());
        if (endpoint.startsWith(ASSETS_ENDPOINT)) {
            sendAsset(exchange, endpoint);
            return;
        }
        switch (endpoint) {
            case "world" -> sendJson(exchange, STATUS_OK, worldInfo(get(exchange)));
            case "tile" -> sendBytes(exchange, "application/octet-stream", tile(get(exchange), query));
            case "tile-cancel" -> cancelTile(exchange, query);
            case "hover" -> sendJson(exchange, STATUS_OK, hover(get(exchange).engine(), query));
            case "picks" -> sendJson(exchange, STATUS_OK, picks(get(exchange).engine(), query));
            case "regions" -> sendJson(exchange, STATUS_OK, StudioHover.previewableRegions(get(exchange).engine()));
            case "entities" -> sendJson(exchange, STATUS_OK, entities(get(exchange), opener));
            case "scenes" -> sendJson(exchange, STATUS_OK, scenes.infos());
            case "scene-entries" -> sendJson(exchange, STATUS_OK, sceneEntries(get(exchange).engine(), query));
            case "scene" -> sendBytes(exchange, "application/octet-stream", scene(get(exchange).engine(), query).encode(gson));
            case "cave-tile" -> sendBytes(exchange, "application/octet-stream", caveTile(get(exchange).engine(), query));
            case "scene-parts" -> sendBytes(exchange, "application/octet-stream", StudioScenes.encodeParts(scene(get(exchange).engine(), query)));
            case "profile-form" -> sendJson(exchange, STATUS_OK, sceneForm(get(exchange).engine(), query));
            case "scene-bake" -> sendJson(exchange, STATUS_OK, sceneBake(get(exchange).engine(), query));
            case "scene-file" -> sendJson(exchange, STATUS_OK, sceneFile(get(exchange).engine(), query));
            case "scene-edit" -> sendJson(exchange, STATUS_OK, sceneEdit(exchange, query));
            case "scene-write" -> sendJson(exchange, STATUS_OK, sceneWrite(exchange, query));
            case "scene-create" -> sendJson(exchange, STATUS_OK, sceneCreate(exchange, query));
            case "scene-uses" -> sendJson(exchange, STATUS_OK, sceneUses(get(exchange).engine(), query));
            case "scene-delete" -> sendJson(exchange, STATUS_OK, sceneDelete(exchange, query));
            case "suggestions" -> sendJson(exchange, STATUS_OK, suggestions(get(exchange).engine(), query));
            case "noise-sources" -> sendJson(exchange, STATUS_OK, NoiseSources.of(get(exchange).engine()).list());
            case "noise-tile" -> sendBytes(exchange, "application/octet-stream", noiseTile(get(exchange).engine(), query));
            case "patterns" -> sendJson(exchange, STATUS_OK, List.of(PALETTES_VIEW));
            case "pattern-entries" -> sendJson(exchange, STATUS_OK, patternEntries(get(exchange).engine(), query));
            case "pattern" -> sendBytes(exchange, "application/octet-stream", pattern(get(exchange).engine(), query));
            case "pregen" -> sendJson(exchange, STATUS_OK, pregenStatus(exchange));
            case "pregen-map" -> sendBytes(exchange, "image/png", pregenMap(exchange));
            case "pregen-pause" -> sendJson(exchange, STATUS_OK, pregenPause(exchange));
            case "image-maps" -> sendJson(exchange, STATUS_OK, ImageMapPreviews.entries(get(exchange).engine()));
            case "image-map" -> sendJson(exchange, STATUS_OK, answering(() -> ImageMapPreviews.details(get(exchange).engine(), query.text("key"))));
            case "image-map-preview" -> sendBytes(exchange, "image/png", imageMapPreview(get(exchange).engine(), query));
            case "saved-worlds" -> sendJson(exchange, STATUS_OK, List.of());
            case "events" -> streamEvents(exchange);
            case "teleport" -> teleport(exchange, query, opener);
            case "packs" -> sendJson(exchange, STATUS_OK, packs(exchange));
            case "open-pack" -> openPack(exchange, query, opener);
            case "open" -> throw new RequestError(STATUS_NOT_FOUND, "Opening a pack file from the studio is not available in Iris v4");
            default -> throw new RequestError(STATUS_NOT_FOUND, "No such endpoint: " + endpoint);
        }
    }

    private StudioWorld.Session get(HttpExchange exchange) {
        requireMethod(exchange, "GET");
        return runningSession();
    }

    private StudioWorld.Session post(HttpExchange exchange) {
        requireMethod(exchange, "POST");
        return runningSession();
    }

    private StudioWorld.Session runningSession() {
        StudioWorld.Session session = world.session();
        if (session == null) {
            throw new RequestError(STATUS_UNAVAILABLE, "The world " + world.name() + " has no running engine");
        }
        return session;
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!method.equals(exchange.getRequestMethod())) {
            throw new RequestError(STATUS_METHOD_NOT_ALLOWED, "Use " + method);
        }
    }

    private WorldInfo worldInfo(StudioWorld.Session session) {
        Engine engine = session.engine();
        return new WorldInfo(
                PROTOCOL,
                world.name(),
                engine.getDimension().getLoadKey(),
                engine.getDimension().getName(),
                engine.getDimension().getVersion(),
                Long.toString(engine.getWorld().getRawWorldSeed()),
                engine.getMinHeight(),
                engine.getHeight(),
                engine.getDimension().getFluidHeight(),
                DEFAULT_TILE_SIZE,
                session.overlay(null) != null,
                session.tiles().hydrologyEnabled(),
                VIEWS,
                FEATURES
        );
    }

    private static String viewOf(Query query) {
        String view = query.text("view");
        if (VIEWS.stream().noneMatch(known -> known.id().equals(view))) {
            throw new RequestError(STATUS_BAD_REQUEST, "Unknown view: " + view);
        }
        return view;
    }

    private static String previewOf(Query query) {
        if (!query.has("preview")) {
            return null;
        }
        if (!VIEW_REGIONS.equals(viewOf(query))) {
            throw new RequestError(STATUS_BAD_REQUEST, "Only the region view previews a region");
        }
        return query.text("preview");
    }

    private static StudioHover.Hover hover(Engine engine, Query query) {
        String view = viewOf(query);
        String preview = previewOf(query);
        if (preview != null && engine.getData().getRegionLoader().load(preview) == null) {
            throw new RequestError(STATUS_BAD_REQUEST, "This world has no region " + preview);
        }
        return StudioHover.sample(engine, query.number("x"), query.number("z"), preview, !VIEW_REGIONS.equals(view) || preview != null);
    }

    private static StudioPicks.Inspection picks(Engine engine, Query query) {
        String view = viewOf(query);
        String preview = previewOf(query);
        if (!VIEW_BIOMES.equals(view) && !VIEW_REGIONS.equals(view)) {
            throw new RequestError(STATUS_BAD_REQUEST, "Only the biome and region views pick by noise");
        }
        if (preview != null && engine.getData().getRegionLoader().load(preview) == null) {
            throw new RequestError(STATUS_BAD_REQUEST, "This world has no region " + preview);
        }
        try {
            StudioPicks.Area area = new StudioPicks.Area(query.number("minX"), query.number("minZ"), query.number("maxX"), query.number("maxZ"));
            return StudioPicks.measure(engine, VIEW_REGIONS.equals(view), preview, area);
        } catch (IllegalArgumentException badArea) {
            throw new RequestError(STATUS_BAD_REQUEST, badArea.getMessage());
        }
    }

    private byte[] tile(StudioWorld.Session session, Query query) {
        Engine engine = session.engine();
        String view = viewOf(query);
        String preview = previewOf(query);
        int size = query.whole("size", DEFAULT_TILE_SIZE);
        double blocksPerPixel = query.number("scale");
        if (size < 1 || size > LARGEST_TILE_SIZE) {
            throw new RequestError(STATUS_BAD_REQUEST, "A tile is 1 to " + LARGEST_TILE_SIZE + " pixels");
        }
        if (!(blocksPerPixel >= SMALLEST_BLOCKS_PER_PIXEL && blocksPerPixel <= LARGEST_BLOCKS_PER_PIXEL)) {
            throw new RequestError(STATUS_BAD_REQUEST, "The scale is " + SMALLEST_BLOCKS_PER_PIXEL + " to " + LARGEST_BLOCKS_PER_PIXEL + " blocks per pixel");
        }
        double tileBlocks = size * blocksPerPixel;
        double startX = query.whole("x", 0) * tileBlocks;
        double startZ = query.whole("z", 0) * tileBlocks;
        AtomicBoolean dropped = query.has("request") ? droppedFlagOf(query.text("request")) : new AtomicBoolean();
        BooleanSupplier cancelled = () -> dropped.get() || closed || engine.isClosing() || engine.isClosed();
        StudioTile tile = VIEW_RIVERS.equals(view)
                ? session.tiles().rivers(startX, startZ, blocksPerPixel, size, cancelled)
                : session.tiles().biomesOrRegions(view, preview, startX, startZ, blocksPerPixel, size, query.flag("heights"), cancelled);
        return withBlocksAskedFor(session, tile, query, startX, startZ, cancelled).encode(gson);
    }

    // A tile with blocks generates every chunk its columns fall in, which can keep the server busy for a minute.
    private static StudioTile withBlocksAskedFor(StudioWorld.Session session, StudioTile tile, Query query, double startX, double startZ,
                                                 BooleanSupplier cancelled) {
        if (!query.has("blocks")) {
            return tile;
        }
        String sourceId = query.text("blocks");
        BlockSource source = BlockSource.byId(sourceId)
                .orElseThrow(() -> new RequestError(STATUS_BAD_REQUEST, "Blocks come from no source called " + sourceId));
        try {
            BlockTiles.Sampled sampled = session.blocks().sample(tile.size(), tile.blocksPerPixel(), startX, startZ, source, query.flag("shape"), cancelled);
            return tile.withBlocks(sampled.blocks(), sampled.groundHeights());
        } catch (IllegalArgumentException refused) {
            throw new RequestError(STATUS_BAD_REQUEST, refused.getMessage());
        }
    }

    private static PregenStatus pregenStatus(HttpExchange exchange) {
        requireMethod(exchange, "GET");
        PregeneratorJob job = PregeneratorJob.getInstance();
        if (job == null) {
            return new PregenStatus(false, null);
        }
        return new PregenStatus(true, job.renderSnapshot());
    }

    private static byte[] pregenMap(HttpExchange exchange) {
        requireMethod(exchange, "GET");
        PregeneratorJob job = PregeneratorJob.getInstance();
        if (job == null) {
            throw new RequestError(STATUS_NOT_FOUND, "No pregeneration is running");
        }
        return job.renderMapState().png();
    }

    private static MessageBody pregenPause(HttpExchange exchange) {
        requireMethod(exchange, "POST");
        if (!PregeneratorJob.pauseResume()) {
            throw new RequestError(STATUS_NOT_FOUND, "No pregeneration to pause or resume");
        }
        return new MessageBody(PregeneratorJob.isPaused() ? "Paused" : "Running");
    }

    private static byte[] imageMapPreview(Engine engine, Query query) {
        try {
            return answering(() -> ImageMapPreviews.preview(engine, query.text("key"), query.whole("size", DEFAULT_IMAGE_MAP_PREVIEW_PIXELS)));
        } catch (IllegalArgumentException refused) {
            throw new RequestError(STATUS_BAD_REQUEST, refused.getMessage());
        }
    }

    private static List<PalettePatterns.Entry> patternEntries(Engine engine, Query query) {
        requirePalettesView(query);
        return PalettePatterns.entries(engine);
    }

    private byte[] pattern(Engine engine, Query query) {
        requirePalettesView(query);
        int columns = query.whole("size", DEFAULT_TILE_SIZE);
        int blocksPerColumn = query.whole("scale", 1);
        if (columns < 1 || columns > LARGEST_TILE_SIZE) {
            throw new RequestError(STATUS_BAD_REQUEST, "A pattern is 1 to " + LARGEST_TILE_SIZE + " columns across");
        }
        if (blocksPerColumn < 1 || blocksPerColumn > LARGEST_PATTERN_BLOCKS_PER_COLUMN) {
            throw new RequestError(STATUS_BAD_REQUEST, "The scale is 1 to " + LARGEST_PATTERN_BLOCKS_PER_COLUMN + " whole blocks per column");
        }
        String key = query.text("key");
        int tileBlocks = columns * blocksPerColumn;
        PalettePatterns.Pattern pattern = PalettePatterns.pattern(engine, key, query.whole("depth", 0),
                        query.whole("x", 0) * tileBlocks, query.whole("z", 0) * tileBlocks, columns, blocksPerColumn)
                .orElseThrow(() -> new RequestError(STATUS_NOT_FOUND, "No palette " + key));
        return PatternEncoding.encode(pattern, blocksPerColumn, gson);
    }

    private static void requirePalettesView(Query query) {
        if (!PALETTES_VIEW.id().equals(query.text("view"))) {
            throw new RequestError(STATUS_NOT_FOUND, "No pattern view " + query.text("view"));
        }
    }

    private byte[] caveTile(Engine engine, Query query) {
        int level = (int) query.number("level");
        if (level < 0 || level > WorldCaveTile.COARSEST_LEVEL) {
            throw new RequestError(STATUS_BAD_REQUEST, "level must be 0 to " + WorldCaveTile.COARSEST_LEVEL);
        }
        return WorldCaveTile.of(engine, (int) query.number("x"), (int) query.number("z"), level).encode(gson);
    }

    private byte[] noiseTile(Engine engine, Query query) {
        int size = query.whole("size", DEFAULT_TILE_SIZE);
        double blocksPerPixel = query.number("scale");
        if (size < 1 || size > LARGEST_TILE_SIZE) {
            throw new RequestError(STATUS_BAD_REQUEST, "A tile is 1 to " + LARGEST_TILE_SIZE + " pixels");
        }
        if (!(blocksPerPixel >= SMALLEST_NOISE_BLOCKS_PER_PIXEL && blocksPerPixel <= LARGEST_BLOCKS_PER_PIXEL)) {
            throw new RequestError(STATUS_BAD_REQUEST, "The scale is " + SMALLEST_NOISE_BLOCKS_PER_PIXEL + " to " + LARGEST_BLOCKS_PER_PIXEL + " blocks per pixel");
        }
        NoiseSources sources = NoiseSources.of(engine);
        String source = query.text("source");
        NoiseProvider noise = noiseSampler(sources, source, query.longNumber("seed"));
        return NoiseTile.sample(noise, query.whole("x", 0), query.whole("z", 0), blocksPerPixel, size, sources.isSmooth(source),
                () -> closed || engine.isClosing() || engine.isClosed()).encode();
    }

    // A source that cannot be sampled fails every tile alike, so it is told once to the studio rather than logged per tile.
    private static NoiseProvider noiseSampler(NoiseSources sources, String source, long seed) {
        try {
            return sources.sampler(source, seed);
        } catch (NoSuchElementException unknown) {
            throw new RequestError(STATUS_NOT_FOUND, unknown.getMessage());
        } catch (IllegalStateException unsampleable) {
            throw new RequestError(STATUS_UNPROCESSABLE, unsampleable.getMessage());
        }
    }

    // The client's own asset paths name one file of one Minecraft version, so a studio may keep what it fetched for as
    // long as it runs; a plugin's resource pack can change with any reload, so its files are asked for again.
    private static void sendAsset(HttpExchange exchange, String endpoint) throws IOException {
        requireMethod(exchange, "GET");
        StudioAssets.Asset asset;
        try {
            asset = StudioAssets.read(endpoint).orElseThrow(() -> new RequestError(STATUS_NOT_FOUND, "No asset " + endpoint));
        } catch (StudioAssets.NotReadyException notReady) {
            exchange.getResponseHeaders().set("Retry-After", ASSET_RETRY_SECONDS);
            throw new RequestError(STATUS_UNAVAILABLE, notReady.getMessage());
        }
        exchange.getResponseHeaders().set("Cache-Control", asset.fixed() ? "max-age=" + ASSET_CACHE_SECONDS + ", immutable" : "no-cache");
        sendBytes(exchange, endpoint.endsWith(".png") ? "image/png" : "application/json", asset.content());
    }

    private List<SceneEntry> sceneEntries(Engine engine, Query query) {
        return answering(() -> sceneView(query).entries(engine));
    }

    private SceneForm sceneForm(Engine engine, Query query) {
        SceneView view = sceneView(query);
        if (!view.hasForm()) {
            throw new RequestError(STATUS_NOT_FOUND, "The entries of " + view.id() + " have no settings form");
        }
        return answering(() -> view.form(engine, query.text("key"), query.prefixed(OVERRIDE_PREFIX)));
    }

    private SceneBakeTiming sceneBake(Engine engine, Query query) {
        SceneView view = sceneView(query);
        if (!view.isBaked()) {
            throw new RequestError(STATUS_NOT_FOUND, "The entries of " + view.id() + " are not baked");
        }
        return answering(() -> view.timeBake(engine, query.text("key")));
    }

    private SceneBlocks scene(Engine engine, Query query) {
        SceneView view = sceneView(query);
        SceneRequest request = new SceneRequest(query.text("key"), query.whole("variant", 0), sizeOf(view, query), query.prefixed(OVERRIDE_PREFIX));
        return answering(() -> view.scene(engine, request));
    }

    // A view with sizes is asked at one of them, the one it opens with when the studio names none.
    private static int sizeOf(SceneView view, Query query) {
        SceneSizes sizes = view.sizes();
        if (sizes == null) {
            return 0;
        }
        int size = query.whole("size", sizes.opening());
        if (!sizes.blocksAcross().contains(size)) {
            throw new RequestError(STATUS_BAD_REQUEST, "View " + view.id() + " builds scenes " + sizes.blocksAcross() + " blocks across, not " + size);
        }
        return size;
    }

    private SceneView sceneView(Query query) {
        return answering(() -> scenes.view(query.text("view")));
    }

    // An entry the pack does not have is the studio's to be told about, not a failure of the bridge.
    private static <T> T answering(SceneTask<T> task) {
        try {
            return task.run();
        } catch (NoSuchElementException unknown) {
            throw new RequestError(STATUS_NOT_FOUND, unknown.getMessage());
        } catch (IOException failed) {
            throw new IllegalStateException(failed);
        }
    }

    @FunctionalInterface
    private interface SceneTask<T> {
        T run() throws IOException;
    }

    private StudioEditors.EditorState sceneFile(Engine engine, Query query) {
        return editing(() -> editorsOf(engine).read(query.text("view"), query.text("key")));
    }

    private StudioEditors.EditorState sceneEdit(HttpExchange exchange, Query query) throws IOException {
        Engine engine = post(exchange).engine();
        String body = readBody(exchange);
        return editing(() -> {
            GraphEditRequest request = GraphEditRequest.parse(body);
            return editorsOf(engine).edit(query.text("view"), query.text("key"), request.revision(), request.edit());
        });
    }

    private StudioEditors.EditorState sceneWrite(HttpExchange exchange, Query query) throws IOException {
        Engine engine = post(exchange).engine();
        String body = readBody(exchange);
        return editing(() -> {
            GraphEditRequest.FileWrite write = GraphEditRequest.FileWrite.parse(body);
            return editorsOf(engine).write(query.text("view"), query.text("key"), write.revision(), write.text());
        });
    }

    private MessageBody sceneCreate(HttpExchange exchange, Query query) {
        Engine engine = post(exchange).engine();
        return editing(() -> {
            editorsOf(engine).create(query.text("view"), query.text("key"));
            return new MessageBody("Created " + query.text("key"));
        });
    }

    private UsesBody sceneUses(Engine engine, Query query) {
        return editing(() -> new UsesBody(editorsOf(engine).usesOf(query.text("view"), query.text("key"))));
    }

    private TrashedBody sceneDelete(HttpExchange exchange, Query query) {
        Engine engine = post(exchange).engine();
        return editing(() -> new TrashedBody(editorsOf(engine).delete(query.text("view"), query.text("key"))));
    }

    // What a setting naming a block (reference) or a pack resource (resource) may be typed as.
    private static List<String> suggestions(Engine engine, Query query) {
        return answering(() -> query.has("reference")
                ? StudioSuggestions.ofReference(engine.getData(), query.text("reference"))
                : StudioSuggestions.ofResource(engine.getData(), query.text("resource")));
    }

    private StudioEditors editorsOf(Engine engine) {
        return new StudioEditors(scenes, engine, SceneFiles.systemTrash());
    }

    // A refused edit is the user's to fix, so it answers with why rather than as a failure of the bridge.
    private static <T> T editing(SceneTask<T> task) {
        try {
            return answering(task);
        } catch (StudioEditors.StaleEditException stale) {
            throw new RequestError(STATUS_CONFLICT, stale.getMessage());
        } catch (StudioEditors.EditsLockedException locked) {
            throw new RequestError(STATUS_FORBIDDEN, locked.getMessage());
        } catch (IllegalArgumentException refused) {
            throw new RequestError(STATUS_UNPROCESSABLE, refused.getMessage());
        }
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(LARGEST_BODY_BYTES + 1);
        if (body.length > LARGEST_BODY_BYTES) {
            throw new RequestError(STATUS_BAD_REQUEST, "The body is over " + LARGEST_BODY_BYTES + " bytes");
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private void cancelTile(HttpExchange exchange, Query query) throws IOException {
        requireMethod(exchange, "POST");
        droppedFlagOf(query.text("request")).set(true);
        sendJson(exchange, STATUS_OK, new MessageBody(null));
    }

    private AtomicBoolean droppedFlagOf(String requestId) {
        return droppedTiles.get(requestId, id -> new AtomicBoolean());
    }

    private List<GuiMarker> entities(StudioWorld.Session session, Opener opener) {
        GuiOverlay overlay = session.overlay(opener.playerId());
        if (overlay == null) {
            return List.of();
        }
        CompletableFuture<List<GuiMarker>> found = new CompletableFuture<>();
        overlay.requestEntities(found::complete);
        try {
            return found.get(ENTITY_WAIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException slow) {
            throw new RequestError(STATUS_UNAVAILABLE, "The server did not list its entities in time");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException("Bridge closing");
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        }
    }

    private void teleport(HttpExchange exchange, Query query, Opener opener) throws IOException {
        GuiOverlay overlay = post(exchange).overlay(opener.playerId());
        if (overlay == null) {
            throw new RequestError(STATUS_NOT_FOUND, "This server cannot do that from the studio");
        }
        overlay.teleport(query.number("x"), query.number("z"));
        sendJson(exchange, STATUS_OK, new MessageBody(null));
    }

    private List<StudioPack> packs(HttpExchange exchange) {
        requireMethod(exchange, "GET");
        StudioPackSwitch packSwitch = StudioBridges.packSwitch();
        return packSwitch == null ? List.of() : packSwitch.packs();
    }

    /**
     * Replaces the studio world with one of another pack and answers with the new world's bridge, then closes this one.
     * The old world closes while the new one opens; this bridge stays up until the answer is out.
     */
    private void openPack(HttpExchange exchange, Query query, Opener opener) throws IOException {
        requireMethod(exchange, "POST");
        StudioPackSwitch packSwitch = StudioBridges.packSwitch();
        if (packSwitch == null) {
            throw new RequestError(STATUS_NOT_FOUND, "This server cannot switch packs from the studio");
        }
        packSwitchesRunning.incrementAndGet();
        boolean replaced = false;
        try {
            StudioBridge opened = awaitPackOpen(packSwitch.open(query.text("pack"), opener.playerId()));
            replaced = opened != this;
            sendJson(exchange, STATUS_OK, new OpenedBridge(opened.worldName(), opened.port(), opened.token(opener.playerId())));
        } finally {
            packSwitchesRunning.decrementAndGet();
            if (replaced || worldClosed) {
                closeAfterGrace();
            }
        }
    }

    private void closeAfterGrace() {
        CompletableFuture.runAsync(() -> StudioBridges.close(worldName()),
                CompletableFuture.delayedExecutor(REPLACED_BRIDGE_GRACE_SECONDS, TimeUnit.SECONDS));
    }

    private static StudioBridge awaitPackOpen(CompletableFuture<StudioBridge> opening) {
        try {
            return opening.get(PACK_OPEN_TIMEOUT_MINUTES, TimeUnit.MINUTES);
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw new RequestError(STATUS_CONFLICT, "Could not open the pack: " + cause.getMessage());
        } catch (TimeoutException slow) {
            throw new RequestError(STATUS_UNAVAILABLE, "The pack is still opening; pick it from the world list once it is ready");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RequestError(STATUS_UNAVAILABLE, "The bridge stopped while the pack opened");
        }
    }

    private void streamEvents(HttpExchange exchange) throws IOException {
        requireMethod(exchange, "GET");
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "text/event-stream; charset=utf-8");
        headers.set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(STATUS_OK, 0);
        OutputStream body = exchange.getResponseBody();
        body.flush();
        events.listen(body);
    }

    /** Who the request's token was made for; null when it carries none of this bridge's tokens. */
    private Opener openerOf(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null) {
            return null;
        }
        byte[] given = header.getBytes(StandardCharsets.UTF_8);
        Opener found = null;
        for (Map.Entry<String, Opener> entry : openersByToken.entrySet()) {
            if (MessageDigest.isEqual(given, ("Bearer " + entry.getKey()).getBytes(StandardCharsets.UTF_8))) {
                found = entry.getValue();
            }
        }
        return found;
    }

    private static void allowAnyOrigin(Headers headers) {
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Headers", "Authorization");
        headers.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
    }

    private void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        send(exchange, status, gson.toJson(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(HttpExchange exchange, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        send(exchange, STATUS_OK, body);
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static int workerCount() {
        return Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
    }

    private static ThreadFactory daemonThreads(String name) {
        AtomicInteger count = new AtomicInteger();
        return task -> {
            Thread thread = new Thread(task, name + " " + count.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    static final class RequestError extends RuntimeException {
        final int status;

        RequestError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** A request's query parameters; a missing or malformed one is a bad request. */
    record Query(Map<String, String> values) {
        static Query of(URI uri) {
            Map<String, String> values = new HashMap<>();
            String raw = uri.getRawQuery();
            if (raw != null) {
                for (String pair : raw.split("&")) {
                    int equals = pair.indexOf('=');
                    String name = equals < 0 ? pair : pair.substring(0, equals);
                    String value = equals < 0 ? "" : pair.substring(equals + 1);
                    values.put(decode(name), decode(value));
                }
            }
            return new Query(values);
        }

        private static String decode(String text) {
            return URLDecoder.decode(text, StandardCharsets.UTF_8);
        }

        String text(String name) {
            String value = values.get(name);
            if (value == null) {
                throw new RequestError(STATUS_BAD_REQUEST, "Missing " + name);
            }
            return value;
        }

        double number(String name) {
            try {
                double value = Double.parseDouble(text(name));
                if (!Double.isFinite(value)) {
                    throw new NumberFormatException();
                }
                return value;
            } catch (NumberFormatException malformed) {
                throw new RequestError(STATUS_BAD_REQUEST, name + " must be a number");
            }
        }

        int whole(String name, int fallback) {
            if (!values.containsKey(name)) {
                return fallback;
            }
            try {
                return Integer.parseInt(values.get(name));
            } catch (NumberFormatException malformed) {
                throw new RequestError(STATUS_BAD_REQUEST, name + " must be a whole number");
            }
        }

        /** The parameters that start with {@code prefix}, by the rest of their names. */
        Map<String, String> prefixed(String prefix) {
            Map<String, String> found = new HashMap<>();
            values.forEach((name, value) -> {
                if (name.startsWith(prefix)) {
                    found.put(name.substring(prefix.length()), value);
                }
            });
            return found;
        }

        long longNumber(String name) {
            try {
                return Long.parseLong(text(name));
            } catch (NumberFormatException malformed) {
                throw new RequestError(STATUS_BAD_REQUEST, name + " must be a whole number");
            }
        }

        boolean has(String name) {
            return values.containsKey(name);
        }

        boolean flag(String name) {
            String value = values.get(name);
            return "1".equals(value) || "true".equals(value);
        }
    }

    private record ErrorBody(String error) {
    }

    /** @param playerId the player a studio's teleports move, or null for the console */
    private record Opener(UUID playerId) {
    }

    private record OpenedBridge(String world, int port, String token) {
    }

    private record MessageBody(String message) {
    }

    /** @param snapshot null while no pregeneration runs */
    private record PregenStatus(boolean active, PregenRenderSnapshot snapshot) {
    }

    /** A view the studio lists beside the scene and pattern views. */
    private record ModuleViewInfo(String id, String label, String description) {
    }

    /** The pack files that still name an entry. */
    private record UsesBody(List<String> files) {
    }

    /** Where a deleted entry's file went. */
    private record TrashedBody(String to) {
    }

    /** @param seed as text, as JavaScript numbers cannot hold every long */
    /** @param features what this bridge serves beyond the views, such as tiles with blocks */
    private record WorldInfo(int protocol, String world, String dimension, String dimensionName, int packVersion, String seed, int minY, int height,
                             int fluidHeight, int tileSize, boolean hasPlayers, boolean hydrology, List<ViewInfo> views,
                             List<String> features) {
    }

    private record ViewInfo(String id, String label, String description, String group, String groupLabel) {
    }
}