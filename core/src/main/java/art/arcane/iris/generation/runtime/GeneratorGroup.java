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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The height generators that share one interpolator, so their bounds are interpolated once for all of them.
 */
record GeneratorGroup(IrisInterpolator interpolator, IrisGenerator[] generators) {
    private static final Comparator<IrisInterpolator> INTERPOLATOR_ORDER = Comparator
            .comparing((IrisInterpolator interpolator) -> interpolator.getFunction().name())
            .thenComparingDouble(IrisInterpolator::getHorizontalScale);
    private static final Comparator<IrisGenerator> GENERATOR_ORDER = Comparator.comparing(
            IrisGenerator::getLoadKey,
            Comparator.nullsFirst(Comparator.naturalOrder())
    );

    /** Groups the generators by interpolator in a fixed order, so the terrain sum adds them up the same way every run. */
    static GeneratorGroup[] freeze(Map<IrisInterpolator, Set<IrisGenerator>> generators) {
        GeneratorGroup[] groups = new GeneratorGroup[generators.size()];
        int groupIndex = 0;
        for (Map.Entry<IrisInterpolator, Set<IrisGenerator>> entry : generators.entrySet()) {
            IrisGenerator[] groupGenerators = entry.getValue().toArray(new IrisGenerator[0]);
            Arrays.sort(groupGenerators, GENERATOR_ORDER);
            groups[groupIndex] = new GeneratorGroup(entry.getKey(), groupGenerators);
            groupIndex++;
        }
        Arrays.sort(groups, Comparator.comparing(GeneratorGroup::interpolator, INTERPOLATOR_ORDER));
        return groups;
    }

    /** The groups that give at least one of the base biomes a nonzero height range. */
    static GeneratorGroup[] contributing(GeneratorGroup[] groups, Collection<IrisBiome> baseBiomes) {
        List<GeneratorGroup> contributing = new ArrayList<>(groups.length);
        for (GeneratorGroup group : groups) {
            if (group.contributesHeight(baseBiomes)) {
                contributing.add(group);
            }
        }
        return contributing.toArray(new GeneratorGroup[0]);
    }

    private boolean contributesHeight(Collection<IrisBiome> baseBiomes) {
        for (IrisBiome biome : baseBiomes) {
            GeneratorBounds bounds = GeneratorBounds.of(generators, biome);
            if (bounds.min() != 0D || bounds.max() != 0D) {
                return true;
            }
        }
        return false;
    }
}
