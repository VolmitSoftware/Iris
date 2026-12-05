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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;

import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The generation-history router attached to one {@link IrisEngine}. Once a router has been attached the engine
 * keeps requiring history routing even after the router detaches, so generation never silently falls back to
 * unrouted output for a world that has recorded history. Reads that must see the generation recorded for a
 * coordinate run inside {@link #read}, which opens and closes the coordinate's history scope around them.
 */
final class GenerationHistoryAttachment {
    private volatile GenerationHistoryRuntimeRouter router;
    private volatile boolean routingRequired;

    GenerationHistoryRuntimeRouter router() {
        return router;
    }

    GenerationHistoryRoute route() {
        return router;
    }

    boolean isRoutingRequired() {
        return routingRequired;
    }

    boolean isRouted() {
        return router != null || routingRequired;
    }

    void attach(GenerationHistoryRuntimeRouter attached, Consumer<GenerationHistory> retainHistory) {
        synchronized (this) {
            if (router != null) {
                throw new IllegalStateException("Iris engine already has a generation-history runtime router.");
            }
            retainHistory.accept(attached.history());
            router = attached;
            routingRequired = true;
        }
    }

    void detach(GenerationHistoryRuntimeRouter detached) {
        synchronized (this) {
            if (router == detached) {
                router = null;
            }
        }
    }

    void closeAttached() {
        GenerationHistoryRuntimeRouter attached;
        synchronized (this) {
            attached = router;
            if (attached == null) {
                return;
            }
        }
        attached.close();
        detach(attached);
    }

    GenerationHistoryRuntimeRouter.CoordinateScope openCoordinateScope(int blockX, int blockZ) throws IOException {
        GenerationHistoryRuntimeRouter attached = router;
        if (attached != null) {
            return attached.openCoordinateScope(blockX, blockZ);
        }
        if (!routingRequired) {
            return null;
        }
        attached = router;
        if (attached == null) {
            throw new IllegalStateException("Iris generation-history runtime router is detached.");
        }
        return attached.openCoordinateScope(blockX, blockZ);
    }

    GenerationHistoryRuntimeRouter.CoordinateScope openReadScope(int blockX, int blockZ, String operation) {
        try {
            GenerationHistoryRuntimeRouter attached = router;
            return attached == null
                    ? openCoordinateScope(blockX, blockZ)
                    : attached.openReadScope(blockX, blockZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to " + operation + " through Iris generation history at "
                    + blockX + "," + blockZ + ".", failure);
        }
    }

    <T> T read(int blockX, int blockZ, String operation, Supplier<T> read) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openReadScope(blockX, blockZ, operation)) {
            return read.get();
        }
    }

    void run(int blockX, int blockZ, String operation, Runnable read) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openReadScope(blockX, blockZ, operation)) {
            read.run();
        }
    }
}
