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

package art.arcane.iris.world.loot;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;
import java.util.function.Predicate;

/** Containers that name a rerollable loot table and leave the items to the game. */
public final class KeptLoot {
    private static final String WARNING_KIND = "unkept-loot-table";

    private KeptLoot() {
    }

    /**
     * The sources a container gets its loot from. It can name only one, so once any can be rerolled that is its
     * object's own, or one of the others.
     *
     * @param own the object's source, null for none
     */
    public static <T> List<T> of(List<T> sources, T own, Predicate<T> rerollable, RNG rng) {
        if (sources.size() < 2 || sources.stream().noneMatch(rerollable)) {
            return sources;
        }
        return List.of(own != null && sources.contains(own) ? own : sources.get(rng.nextInt(sources.size())));
    }

    /** The game draws a seed of its own for 0. */
    public static long seed(long lootSeed, int x, int y, int z) {
        long seed = LootDraw.containerSeed(lootSeed, x, y, z);
        return seed == 0 ? 1 : seed;
    }

    /** Says once why containers get the items of a table although they should name it. */
    public static void warn(IrisData data, IrisLootTable table, Predicate<String> items) {
        String key = table.getLoadKey();
        IrisLogging.warnOnce(IrisData.onceKey(data, WARNING_KIND, key), () -> {
            String obstacle = MinecraftLootTable.obstacle(table, items);
            return "Containers cannot keep the loot table " + key + " and get its items instead: "
                    + (obstacle == null ? "the server loads new tables when it starts, so restart it" : obstacle) + ".";
        });
    }
}
