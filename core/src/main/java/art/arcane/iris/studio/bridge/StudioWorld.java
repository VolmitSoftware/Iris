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

package art.arcane.iris.studio.bridge;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.studio.map.blocks.BlockTiles;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.studio.view.GuiOverlay;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The world a bridge shows. Its engine is asked for again whenever the one in use closes, as a hotload or a restart of
 * the world does, so a bridge outlives them.
 */
final class StudioWorld {
    private final String name;
    private Supplier<Engine> engines;
    private Session session;

    /** @param engines the world's engine now; null while it has none */
    StudioWorld(String name, Supplier<Engine> engines) {
        this.name = Objects.requireNonNull(name, "name");
        this.engines = Objects.requireNonNull(engines, "engines");
    }

    String name() {
        return name;
    }

    /**
     * Asks {@code newer} for the engine from now on when the one asked so far has no running engine, as one handed
     * a single engine has none once a hotload replaced it.
     */
    synchronized void useEnginesWhenStale(Supplier<Engine> newer) {
        if (!isRunning(engines.get())) {
            engines = Objects.requireNonNull(newer, "engines");
            session = null;
        }
    }

    /** The world's engine and what the bridge draws it with; null while the world has no running engine. */
    synchronized Session session() {
        if (session != null && isRunning(session.engine())) {
            return session;
        }
        Engine engine = engines.get();
        session = isRunning(engine) ? new Session(engine, new StudioTiles(engine, new MapTileRenderer(engine)), new BlockTiles(engine)) : null;
        return session;
    }

    private static boolean isRunning(Engine engine) {
        return engine != null && !engine.isClosed() && !engine.isClosing() && engine.getComplex() != null;
    }

    /** One engine of the world, with the overlay each opener moves and watches through, made when first asked for. */
    static final class Session {
        private static final UUID CONSOLE = new UUID(0L, 0L);

        private final Engine engine;
        private final StudioTiles tiles;
        private final BlockTiles blocks;
        private final Map<UUID, OverlayHolder> overlays = new ConcurrentHashMap<>();

        /** @param blocks the blocks of the map's tiles, from chunks generated for the studio */
        Session(Engine engine, StudioTiles tiles, BlockTiles blocks) {
            this.engine = engine;
            this.tiles = tiles;
            this.blocks = blocks;
        }

        Engine engine() {
            return engine;
        }

        StudioTiles tiles() {
            return tiles;
        }

        BlockTiles blocks() {
            return blocks;
        }

        /**
         * The server's players and teleports as {@code openerId} sees them; null on a platform without them.
         *
         * @param openerId the player the overlay's teleports move, or null for the console
         */
        GuiOverlay overlay(UUID openerId) {
            UUID key = openerId == null ? CONSOLE : openerId;
            return overlays.computeIfAbsent(key, ignored -> new OverlayHolder(GuiHost.get().overlayFor(engine, openerId))).overlay();
        }

        private record OverlayHolder(GuiOverlay overlay) {
        }
    }
}
