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

package art.arcane.iris.generation.biome;

import art.arcane.iris.structure.object.IrisObjectPlacement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** The lists a floating island places from, in the order a chunk works through them. */
public enum IslandList {
    /** In the air around the island. */
    FLOATING(0x510E527FADE682D1L) {
        @Override
        public List<IrisObjectPlacement> placements(IrisFloatingChildBiomes entry, @Nullable IrisBiome target) {
            return entry.getFloatingObjects() == null ? List.of() : entry.getFloatingObjects();
        }
    },
    TOP(0x0FA710BEL) {
        @Override
        public List<IrisObjectPlacement> placements(IrisFloatingChildBiomes entry, @Nullable IrisBiome target) {
            List<IrisObjectPlacement> placements = new ArrayList<>(entry.resolveTopObjects(target));
            if (entry.getExtraObjects() != null) {
                placements.addAll(entry.getExtraObjects());
            }
            return placements;
        }
    },
    BOTTOM(0x9B05688C2B3E6C1FL) {
        @Override
        public List<IrisObjectPlacement> placements(IrisFloatingChildBiomes entry, @Nullable IrisBiome target) {
            return entry.resolveBottomObjects(target);
        }

        @Override
        public @Nullable IrisFloatingChildBiomes owner(FloatingIslandSample column) {
            return column.bottomEntry();
        }
    };

    private final long seedSalt;

    IslandList(long seedSalt) {
        this.seedSalt = seedSalt;
    }

    public abstract List<IrisObjectPlacement> placements(IrisFloatingChildBiomes entry, @Nullable IrisBiome target);

    /** The entry whose list counts at the column. */
    public @Nullable IrisFloatingChildBiomes owner(FloatingIslandSample column) {
        return column.entry;
    }

    /** Keeps the spots of one list off those of another and of the ground below. */
    public long seedSalt() {
        return seedSalt;
    }
}
