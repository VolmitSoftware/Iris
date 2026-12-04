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

import java.util.function.Consumer;

/**
 * The generation-history router attached to one {@link IrisEngine}. Once a router has been attached the engine
 * keeps requiring history routing even after the router detaches, so generation never silently falls back to
 * unrouted output for a world that has recorded history.
 */
final class GenerationHistoryAttachment {
    private volatile GenerationHistoryRuntimeRouter router;
    private volatile boolean routingRequired;

    GenerationHistoryRuntimeRouter router() {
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
}
