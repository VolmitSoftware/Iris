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
 */package art.arcane.iris.world.loot;

import art.arcane.iris.generation.runtime.BiomeEnvironment;
import art.arcane.volmlib.util.collection.KList;

import java.util.function.Predicate;

/**
 * Which pack block-drop rules fire for a broken block: the biome's rules first, then the region's and the
 * dimension's unless a matching biome rule skips its parents.
 */
public final class BlockDropRules {
    private BlockDropRules() {
    }

    public static KList<IrisBlockDrops> matching(BiomeEnvironment environment, Predicate<IrisBlockDrops> appliesToBrokenBlock) {
        KList<IrisBlockDrops> matching = new KList<>();
        addMatching(matching, environment.biome().getBlockDrops(), appliesToBrokenBlock);
        if (matching.stream().anyMatch(IrisBlockDrops::isSkipParents)) {
            return matching;
        }
        addMatching(matching, environment.region().getBlockDrops(), appliesToBrokenBlock);
        addMatching(matching, environment.dimension().getBlockDrops(), appliesToBrokenBlock);
        return matching;
    }

    public static boolean replaceVanillaDrops(KList<IrisBlockDrops> rules) {
        return rules.stream().anyMatch(IrisBlockDrops::isReplaceVanillaDrops);
    }

    private static void addMatching(KList<IrisBlockDrops> matching, KList<IrisBlockDrops> candidates, Predicate<IrisBlockDrops> appliesToBrokenBlock) {
        for (IrisBlockDrops candidate : candidates) {
            if (appliesToBrokenBlock.test(candidate)) {
                matching.add(candidate);
            }
        }
    }
}
