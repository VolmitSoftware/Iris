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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;

import java.io.IOException;

/** Opens generation-history routes for modded queries and chunk stages, failing loudly when a router is missing. */
final class ModdedHistoryRoutes {
    private ModdedHistoryRoutes() {
    }

    /** Only a transient studio engine may generate outside generation history; any other engine in that mode is refused. */
    static boolean allowsBypass(ModdedGenerationMode generationMode, Engine current) {
        if (generationMode != ModdedGenerationMode.TRANSIENT_STUDIO) {
            return false;
        }
        if (current instanceof IrisEngine irisEngine && irisEngine.isStudio()) {
            return true;
        }
        throw new IllegalStateException("Only an explicitly transient Iris Studio engine may bypass "
                + "generation-history routing.");
    }

    static GenerationHistoryRuntimeRouter requireRouter(Engine current, String operation) {
        if (!(current instanceof IrisEngine irisEngine)) {
            throw new IllegalStateException("Iris " + operation + " requires an IrisEngine runtime.");
        }
        return irisEngine.getGenerationHistoryRuntimeRouter().orElseThrow(() ->
                new IllegalStateException("Iris " + operation
                        + " requires an attached generation-history runtime router."));
    }

    static GenerationHistoryRuntimeRouter.RuntimeRoute openRoute(Engine current, int chunkX, int chunkZ, String operation) {
        GenerationHistoryRuntimeRouter router = requireRouter(current, operation);
        try {
            return router.openRoute(chunkX, chunkZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Iris " + operation + " could not route chunk "
                    + chunkX + "," + chunkZ + " through generation history.", failure);
        }
    }

    static GenerationHistoryRuntimeRouter.CoordinateScope openCoordinateScope(
            Engine current,
            int blockX,
            int blockZ,
            String operation
    ) {
        GenerationHistoryRuntimeRouter router = requireRouter(current, operation);
        try {
            return router.openCoordinateScope(blockX, blockZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Iris " + operation + " could not route block "
                    + blockX + "," + blockZ + " through generation history.", failure);
        }
    }
}
