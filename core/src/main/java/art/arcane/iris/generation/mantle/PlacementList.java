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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.ObjectHost;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import java.util.ArrayList;
import java.util.List;

/** The two lists a biome or region places from, in the order a chunk works through them. */
enum PlacementList {
    OBJECTS("") {
        @Override
        List<IrisObjectPlacement> surface(ObjectHost host) {
            return host.getSurfaceObjects();
        }

        @Override
        List<IrisObjectPlacement> carving(ObjectHost host) {
            return host.getCarvingObjects();
        }

        @Override
        List<CaveObjectHosts.Host> caves(IrisBiome surfaceBiome, List<CaveObjectHosts.Host> caveHosts) {
            return caveHosts;
        }
    },
    RECIPES("recipe-") {
        @Override
        List<IrisObjectPlacement> surface(ObjectHost host) {
            return host.getSurfaceRecipes();
        }

        @Override
        List<IrisObjectPlacement> carving(ObjectHost host) {
            return host.getCarvingRecipes();
        }

        @Override
        List<CaveObjectHosts.Host> caves(IrisBiome surfaceBiome, List<CaveObjectHosts.Host> caveHosts) {
            List<CaveObjectHosts.Host> hosts = new ArrayList<>(List.of(CaveObjectHosts.Host.anywhere(surfaceBiome)));
            for (CaveObjectHosts.Host host : caveHosts) {
                if (!host.biome().getLoadKey().equals(surfaceBiome.getLoadKey())) {
                    hosts.add(host);
                }
            }
            return hosts;
        }
    };

    private final String scopePrefix;

    PlacementList(String scopePrefix) {
        this.scopePrefix = scopePrefix;
    }

    abstract List<IrisObjectPlacement> surface(ObjectHost host);

    abstract List<IrisObjectPlacement> carving(ObjectHost host);

    /** The biomes whose list is placed in the caves of a chunk. The recipes of the surface biome go into any cave below it. */
    abstract List<CaveObjectHosts.Host> caves(IrisBiome surfaceBiome, List<CaveObjectHosts.Host> caveHosts);

    /** Names a part of the chunk's work in logs and failure reports. */
    String scope(String part) {
        return scopePrefix + part;
    }
}
