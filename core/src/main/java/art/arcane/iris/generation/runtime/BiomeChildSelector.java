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
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.value.IrisRaritySelection;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.noise.CNG;

import java.util.IdentityHashMap;

/**
 * Descends from a biome through its children by the child style noise, at most {@link IrisBiome#CHILD_HOPS} hops,
 * and caches the rarity selection each parent picks its child from.
 */
final class BiomeChildSelector {
    private final PackRuntime packRuntime;
    private final long childStyleSeed;
    private final DataProvider data;
    // Copy-on-write: reads happen per column on every burst thread; the synchronizedMap
    // monitor was taken on every HIT. Writes are once per biome and bounded, so a fresh map
    // per insert is cheap. Identity keying is load-bearing (IrisBiome is mutable/value-hashed).
    private volatile IdentityHashMap<IrisBiome, ChildSelectionPlan> childSelectionPlans = new IdentityHashMap<>();
    private final Object childSelectionPlanLock = new Object();

    BiomeChildSelector(PackRuntime packRuntime, long childStyleSeed, DataProvider data) {
        this.packRuntime = packRuntime;
        this.childStyleSeed = childStyleSeed;
        this.data = data;
    }

    IrisBiome implode(IrisBiome b, double x, double z) {
        if (b.getChildren().isEmpty()) {
            return b;
        }

        return implode(b, x, z, IrisBiome.CHILD_HOPS - 1);
    }

    IrisBiome implode(IrisBiome b, double x, double z, int max) {
        if (max < 0) {
            return b;
        }

        if (b.getChildren().isEmpty()) {
            return b;
        }

        IrisBiome biome = pickChild(b, x, z);
        if (biome == b && hasFixedNoise(b.getChildStyle())) {
            return biome;
        }
        return implode(biome, x, z, max - 1);
    }

    IrisBiome pickChild(IrisBiome parent, double x, double z) {
        CNG childCell = parent.getChildrenGenerator(packRuntime, childStyleSeed, parent.getChildShrinkFactor());
        return resolveChildSelectionPlan(parent).select(childCell, x, z).withInferredType(parent.getInferredType());
    }

    static boolean hasFixedNoise(IrisGeneratorStyle style) {
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getExpression() != null) {
                return false;
            }
        }
        return true;
    }

    private ChildSelectionPlan resolveChildSelectionPlan(IrisBiome biome) {
        ChildSelectionPlan cachedPlan = childSelectionPlans.get(biome);
        if (cachedPlan != null) {
            return cachedPlan;
        }

        synchronized (childSelectionPlanLock) {
            ChildSelectionPlan synchronizedPlan = childSelectionPlans.get(biome);
            if (synchronizedPlan != null) {
                return synchronizedPlan;
            }

            KList<IrisBiome> children = biome.getRealChildren(data);
            KList<IrisBiome> options = new KList<>();
            for (IrisBiome child : children) {
                if (child != null) {
                    options.add(child);
                }
            }
            options.add(biome);

            ChildSelectionPlan createdPlan = ChildSelectionPlan.create(options);
            IdentityHashMap<IrisBiome, ChildSelectionPlan> next = new IdentityHashMap<>(childSelectionPlans);
            next.put(biome, createdPlan);
            childSelectionPlans = next;
            return createdPlan;
        }
    }

    static final class ChildSelectionPlan {
        private final IrisRaritySelection<IrisBiome> selection;

        private ChildSelectionPlan(IrisRaritySelection<IrisBiome> selection) {
            this.selection = selection;
        }

        static ChildSelectionPlan create(KList<IrisBiome> options) {
            return new ChildSelectionPlan(IrisRaritySelection.create(options));
        }

        IrisBiome select(CNG childCell, double x, double z) {
            long maximumIndex = selection.size() - 1L;
            if (maximumIndex <= 0L) {
                return selection.get(0L);
            }
            if (maximumIndex <= Integer.MAX_VALUE) {
                return selection.get(childCell.fit2D(0, (int) maximumIndex, x, z));
            }
            return selection.select(childCell.noiseFast2D(x, z));
        }
    }
}
