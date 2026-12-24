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

package art.arcane.iris.world.storage.matter;

import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** What other objects have at a block one object shows, the next to show first. */
public record CoveredObjects(List<Block> blocks) {
    public CoveredObjects {
        blocks = List.copyOf(blocks);
    }

    public record Block(String marker, NativeBlockState state, @Nullable Identifier custom,
                        @Nullable TreeBlockMaterial material, @Nullable TileWrapper tile) {
        public Block {
            Objects.requireNonNull(marker, "marker");
            Objects.requireNonNull(state, "state");
        }

        /** The marker every block of the object's placement has. */
        public String owner() {
            return StructurePlacementMarker.withoutLoot(marker);
        }
    }
}
