/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.modded;

import art.arcane.iris.generation.cache.PreservationRegistry;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolChannel;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolWorld;
import art.arcane.iris.platform.protocol.EngineResolver;
import art.arcane.iris.platform.protocol.IrisCursorRequestService;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.platform.protocol.IrisSession;
import art.arcane.iris.platform.protocol.IrisSessionRegistry;
import art.arcane.iris.platform.protocol.IrisVisionRequestService;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.protocol.IrisProtocol;
import art.arcane.iris.modded.service.ModdedPackUpdateService;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class ModdedProtocolSessions {
    static final long SERVER_CAPABILITIES = IrisProtocol.CAPABILITY_PREGEN
            | IrisProtocol.CAPABILITY_VISION
            | IrisProtocol.CAPABILITY_CURSOR
            | IrisProtocol.CAPABILITY_STUDIO;
    private static final int DIMENSION_SYNC_INTERVAL_TICKS = 5;

    private final ConcurrentHashMap<String, Engine> sessionEngines = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> sessionLevels = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> sessionIds = new ConcurrentHashMap<>();

    private volatile NativeProtocolChannel channel;
    private NativeProtocolServer serverContext;
    private volatile IrisSessionRegistry registry;
    private volatile IrisProtocolServer protocolServer;
    private volatile ModdedProtocolTransport transport;
    private volatile IrisCursorRequestService cursorRequests;
    private volatile IrisVisionRequestService visionRequests;
    private int dimensionSyncTicks;

    private final ModdedReplacementEntry replacementEntry;

    ModdedProtocolSessions(ModdedReplacementEntry replacementEntry) {
        this.replacementEntry = replacementEntry;
    }

    void bindChannel(NativeProtocolChannel boundChannel) {
        channel = Objects.requireNonNull(boundChannel, "protocol channel");
    }

    void start(NativeProtocolServer server, PreservationRegistry preservation) {
        NativeProtocolChannel boundChannel = channel;
        if (server == null || boundChannel == null) {
            return;
        }
        sessionEngines.clear();
        sessionLevels.clear();
        sessionIds.clear();
        dimensionSyncTicks = 0;
        IrisSessionRegistry sessionRegistry = new IrisSessionRegistry();
        ModdedProtocolTransport serverTransport = new ModdedProtocolTransport(server.delivery(boundChannel));
        IrisProtocolServer protocol = new IrisProtocolServer(sessionRegistry, SERVER_CAPABILITIES, brand(), true);
        EngineResolver engineResolver = (String sessionId) -> {
            Engine engine = sessionEngines.get(sessionId);
            return engine == null || engine.isClosed() ? null : engine;
        };
        protocol.setEngineResolver(engineResolver);
        IrisCursorRequestService cursorService = IrisCursorRequestService.create(engineResolver, sessionRegistry, preservation);
        protocol.setCursorInfoHandler(cursorService);
        IrisVisionRequestService visionService = IrisVisionRequestService.create(engineResolver, sessionRegistry, preservation);
        protocol.setVisionTileHandler(visionService);
        registry = sessionRegistry;
        transport = serverTransport;
        protocolServer = protocol;
        cursorRequests = cursorService;
        visionRequests = visionService;
        IrisServices.register(IrisProtocolServer.class, protocol);
        serverContext = server;
        server.forEachPlayer(player -> sessionRegistry.register(new IrisSession(sessionId(player), serverTransport)));
    }

    void stop() {
        IrisServices.remove(IrisProtocolServer.class);
        IrisSessionRegistry current = registry;
        IrisCursorRequestService cursor = cursorRequests;
        IrisVisionRequestService vision = visionRequests;
        if (current != null) {
            for (IrisSession session : current.all()) {
                current.unregister(session.id());
                if (cursor != null) {
                    cursor.clearSession(session.id());
                }
                if (vision != null) {
                    vision.clearSession(session.id());
                }
            }
        }
        sessionEngines.clear();
        sessionLevels.clear();
        sessionIds.clear();
        dimensionSyncTicks = 0;
        serverContext = null;
        registry = null;
        protocolServer = null;
        transport = null;
        cursorRequests = null;
        visionRequests = null;
    }

    void onPlayerJoin(NativeProtocolPlayer player) {
        if (player == null || refusedByPrimaryWorld(player)) {
            return;
        }
        replacementEntry.onPlayerJoin(ModdedEngineBootstrap.currentServer(), player);
        String sessionId = sessionId(player);
        ModdedStartup.warnStartupFailuresTo(player);
        ModdedPackUpdateService packUpdates = ModdedEngineBootstrap.services().service(ModdedPackUpdateService.class);
        if (packUpdates != null) {
            packUpdates.notifyPlayer(player);
        }
        IrisSessionRegistry current = registry;
        ModdedProtocolTransport currentTransport = transport;
        if (current == null || currentTransport == null) {
            return;
        }
        current.register(new IrisSession(sessionId, currentTransport));
    }

    private boolean refusedByPrimaryWorld(NativeProtocolPlayer player) {
        ModdedPrimaryWorldRouter router = ModdedEngineBootstrap.services().service(ModdedPrimaryWorldRouter.class);
        return router != null && router.refuseIfUnavailable(player);
    }

    void onPlayerDisconnect(NativeProtocolPlayer player) {
        if (player == null) {
            return;
        }
        UUID id = player.id();
        String sessionId = sessionIds.remove(id);
        if (sessionId == null) {
            sessionId = id.toString();
        }
        ModdedPrimaryWorldRouter router = ModdedEngineBootstrap.services().service(ModdedPrimaryWorldRouter.class);
        if (router != null) {
            router.forget(id);
        }
        NativeProtocolServer server = serverContext;
        if (server != null) {
            server.forget(id);
        }
        sessionEngines.remove(sessionId);
        sessionLevels.remove(sessionId);
        IrisSessionRegistry current = registry;
        if (current != null) {
            current.unregister(sessionId);
        }
        IrisCursorRequestService cursor = cursorRequests;
        if (cursor != null) {
            cursor.clearSession(sessionId);
        }
        IrisVisionRequestService vision = visionRequests;
        if (vision != null) {
            vision.clearSession(sessionId);
        }
    }

    /**
     * UUID.toString allocates a 36-char string every call; the dimension sync tick runs over every player four
     * times a second, so the id is interned per player on first use and dropped on disconnect.
     */
    private String sessionId(NativeProtocolPlayer player) {
        return sessionIds.computeIfAbsent(player.id(), UUID::toString);
    }

    void onInbound(NativeProtocolPlayer player, byte[] frame) {
        IrisProtocolServer current = protocolServer;
        if (player == null || frame == null || current == null) {
            return;
        }
        String sessionId = sessionId(player);
        ModdedScheduler scheduler = ModdedEngineBootstrap.schedulerOrNull();
        if (scheduler == null) {
            current.onClientFrame(sessionId, frame);
            return;
        }
        scheduler.global(() -> current.onClientFrame(sessionId, frame));
    }

    void tickDimensionSync() {
        NativeProtocolServer server = serverContext;
        IrisSessionRegistry current = registry;
        IrisProtocolServer protocol = protocolServer;
        if (server == null || current == null || protocol == null) {
            return;
        }
        dimensionSyncTicks++;
        if (dimensionSyncTicks < DIMENSION_SYNC_INTERVAL_TICKS) {
            return;
        }
        dimensionSyncTicks = 0;
        server.forEachPlayer(player -> syncPlayerDimension(current, protocol, player));
    }

    private void syncPlayerDimension(IrisSessionRegistry current, IrisProtocolServer protocol, NativeProtocolPlayer player) {
        String sessionId = sessionId(player);
        IrisSession session = current.get(sessionId);
        if (session == null || !session.isReady()) {
            return;
        }
        NativeProtocolWorld level = player.world();
        String levelId = level.id();
        Engine cached = sessionEngines.get(sessionId);
        if (levelId.equals(sessionLevels.get(sessionId)) && (cached == null || !cached.isClosed())) {
            return;
        }
        if (syncDimension(protocol, sessionId, level, levelId)) {
            sessionLevels.put(sessionId, levelId);
        }
    }

    private boolean syncDimension(IrisProtocolServer protocol, String sessionId, NativeProtocolWorld level, String levelId) {
        IrisModdedChunkGenerator generator = level.generator(IrisModdedChunkGenerator.class);
        // engineIfBound only, never commandEngine: the sync tick runs on the server thread and constructing an
        // engine there stalls the tick for the whole pack load. An unbound generator simply retries next tick.
        Engine engine = generator != null ? resolveEngine(level, generator) : null;
        if (generator != null && engine == null) {
            return false;
        }
        long seed = level.seed();
        if (engine != null) {
            sessionEngines.put(sessionId, engine);
            protocol.sendDimensionStatus(sessionId, engine.getDimension().getLoadKey(), engine.getData().getDataFolder().getName(),
                    seed, engine.getMinHeight(), engine.getMaxHeight(), true);
            return true;
        }
        sessionEngines.remove(sessionId);
        protocol.sendDimensionStatus(sessionId, levelId, "", seed, level.minHeight(), level.maxHeight(), false);
        return true;
    }

    private static Engine resolveEngine(NativeProtocolWorld level, IrisModdedChunkGenerator generator) {
        try {
            Engine engine = generator.engineIfBound();
            return engine == null || engine.isClosed() ? null : engine;
        } catch (Exception failure) {
            ModdedIrisLog.error("Iris dimension status engine lookup failed for {}", level.id(), failure);
            return null;
        }
    }

    private static String brand() {
        return "Iris " + ModdedEngineBootstrap.loader().modVersion() + " (" + ModdedEngineBootstrap.loader().platformName() + ")";
    }
}
