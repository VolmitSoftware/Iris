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

package art.arcane.iris.studio.map;

import art.arcane.iris.studio.map.components.TileType;

/**
 * The views of the map Studio offers, in the order and groups of its list.
 */
enum MapView {
    BIOMES("Biomes", "The biome at each spot, in the biome's colour", Group.WORLD, TileType.BIOME),
    REGIONS("Regions", "The region each spot belongs to; pick one to see the biomes it places", Group.WORLD, TileType.REGION),
    HEIGHT("Height", "Terrain height, from deep water to snowy peaks", Group.WORLD, TileType.HEIGHT),
    RIVERS("Rivers", "Streams, rivers, falls, ponds, lakes, sea inlets, grottos, sinking rivers and cave pools from the hydrology",
            Group.WORLD, TileType.RIVER),
    LAND_BIOMES("Land biomes", "The land biome each spot would get, also where the sea is", Group.BIOME_STREAMS, TileType.BIOME_LAND),
    SEA_BIOMES("Sea biomes", "The sea biome each spot would get, also where the land is", Group.BIOME_STREAMS, TileType.BIOME_SEA),
    CAVE_BIOMES("Cave land", "The cave biome under each spot", Group.BIOME_STREAMS, TileType.CAVE_LAND),
    OBJECT_LOAD("Object Load", "Configuration estimate of object density and chance, not measured performance",
            Group.DIAGNOSTICS, TileType.OBJECT_LOAD),
    DECORATOR_LOAD("Decorator Load", "Configuration estimate of decorator chance and stacks, not measured performance",
            Group.DIAGNOSTICS, TileType.DECORATOR_LOAD),
    LAYER_LOAD("Layer Load", "Configuration estimate of biome layer count, not measured performance",
            Group.DIAGNOSTICS, TileType.LAYER_LOAD);

    private final String label;
    private final String description;
    private final Group group;
    private final TileType renderType;

    MapView(String label, String description, Group group, TileType renderType) {
        this.label = label;
        this.description = description;
        this.group = group;
        this.renderType = renderType;
    }

    String label() {
        return label;
    }

    String description() {
        return description;
    }

    Group group() {
        return group;
    }

    TileType renderType() {
        return renderType;
    }

    enum Group {
        WORLD("World"),
        BIOME_STREAMS("Biome layers"),
        DIAGNOSTICS("Diagnostics");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }
}
