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
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeContainerLoot;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.world.loot.KeptLoot;
import art.arcane.iris.world.loot.LootDraw;
import art.arcane.iris.structure.placement.PlacedObject;
import art.arcane.iris.structure.object.IObjectLoot;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.structure.object.IrisObjectLoot;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectVanillaLoot;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class ModdedLootApplier {
    private static final String LOOT_TABLE_KEY_KIND = "missing-loot-table";
    private static final String VANILLA_LOOT_TABLE_KEY_KIND = "missing-vanilla-loot-table";

    private ModdedLootApplier() {
    }

    public static void apply(Engine engine, NativeWorld world, NativeBlockPoint pos, NativeBlockState state, MantleChunk<Matter> mc) {
        NativeContainerLoot access = new NativeContainerLoot(new NativeContainerLoot.Target(world, pos, state));
        if (!access.canonical()) {
            return;
        }
        boolean nativeLoot = access.hasNativeTable();
        if (nativeLoot && KeptLoot.enabled()) {
            return;
        }
        RNG rng = LootDraw.containerRng(engine.getSeedManager().getLoot(), pos.x(), pos.y(), pos.z());
        List<LootSource> sources = resolveSources(engine, access, rng, pos, state, mc, nativeLoot);
        if (sources.isEmpty() || sources.size() == 1 && keep(engine, access, pos, sources.getFirst(), engine.getData())) {
            return;
        }
        fill(access, world, pos, sources, engine.getSeedManager().getLoot(), rng);
    }

    /** Fills a container placed by hand from one table, once for both halves of a double chest. */
    public static void fillPlaced(NativeWorld world, NativeBlockPoint pos, NativeBlockState state, String table, IrisData data, Engine engine) {
        NativeContainerLoot access = new NativeContainerLoot(new NativeContainerLoot.Target(world, pos, state));
        if (!access.canonical()) {
            return;
        }
        long seed = engine == null ? 0L : engine.getSeedManager().getLoot();
        RNG rng = LootDraw.containerRng(seed, pos.x(), pos.y(), pos.z());
        Candidate picked = pickPlacementTable(data, access, IrisObjectPlacement.filledFrom(table), rng);
        if (picked != null && !keep(engine, access, pos, picked.source(), data)) {
            fill(access, world, pos, List.of(picked.source()), seed, rng);
        }
    }

    /** Names the source on an empty container, which the game fills when it is opened; false when Iris has to. */
    private static boolean keep(Engine engine, NativeContainerLoot access, NativeBlockPoint pos, LootSource source, IrisData data) {
        if (!KeptLoot.enabled() || engine == null) {
            return false;
        }
        String key = source.key(engine.getDimension().getLoadKey());
        if (access.table(key) == null) {
            if (source instanceof IrisLootSource irisSource) {
                KeptLoot.warn(data, irisSource.table(), Set.copyOf(IrisPlatforms.get().registries().itemKeys())::contains);
            }
            return false;
        }
        return access.keep(key, KeptLoot.seed(engine.getSeedManager().getLoot(), pos.x(), pos.y(), pos.z()));
    }

    private static void fill(NativeContainerLoot access, NativeWorld world, NativeBlockPoint pos, List<LootSource> sources, long seed, RNG rng) {
        NativeContainerLoot.Session session = access.open();
        if (session == null) {
            IrisLogging.debug("Iris loot: no container at " + pos);
            return;
        }
        for (LootSource source : sources) {
            if (source instanceof IrisLootSource irisSource) {
                IrisLootTable table = irisSource.table();
                if (table != null) {
                    session.add(ModdedItemTranslator.loot(table, seed,
                            ModdedItemTranslator.context(world), pos.x(), pos.y(), pos.z()));
                }
            } else if (source instanceof NativeLootSource nativeSource) {
                session.generate(nativeSource.table(), rng.nextLong());
            }
        }
        session.fill(rng, message -> IrisLogging.debug("Iris loot: " + message));
    }

    private static List<LootSource> resolveSources(Engine engine, NativeContainerLoot access, RNG rng, NativeBlockPoint pos, NativeBlockState state, MantleChunk<Matter> mc, boolean nativeLootDefined) {
        int rx = pos.x();
        int rz = pos.z();
        int ry = pos.y() - engine.getWorld().minHeight();
        List<LootSource> sources = new ArrayList<>();
        boolean objectLootDefined = nativeLootDefined;
        LootSource own = null;

        PlacedObject po = engine.getObjectPlacement(rx, ry, rz, mc);
        if (po != null && po.getPlacement() != null && state.isStorageChest()) {
            objectLootDefined = objectLootDefined
                    || po.getPlacement().getLoot().isNotEmpty()
                    || po.getPlacement().getVanillaLoot().isNotEmpty();
            Candidate picked = pickPlacementTable(engine.getData(), access, po.getPlacement(), rng);
            if (picked != null) {
                own = picked.source();
                sources.add(own);
                if (po.getPlacement().isOverrideGlobalLoot()) {
                    return sources;
                }
            }
        }

        LootResolver.resolveEnvironmentSources(
                sources,
                engine,
                rng,
                rx,
                ry,
                rz,
                objectLootDefined,
                IrisLootSource::new
        );
        return sources.size() > 1 && KeptLoot.enabled() ? List.of(KeptLoot.only(sources, own, rng)) : sources;
    }

    private static Candidate pickPlacementTable(IrisData data, NativeContainerLoot access, IrisObjectPlacement placement, RNG rng) {
        List<Candidate> exact = new ArrayList<>();
        List<Candidate> basic = new ArrayList<>();
        List<Candidate> global = new ArrayList<>();

        for (IrisObjectLoot loot : placement.getLoot()) {
            if (loot == null || loot.getWeight() <= 0) {
                continue;
            }
            IrisLootTable table = data.getLootLoader().load(loot.getName());
            if (table == null) {
                IrisLogging.warnOnce(IrisData.onceKey(data, LOOT_TABLE_KEY_KIND, loot.getName()),
                        "Couldn't find loot table " + loot.getName());
                continue;
            }
            bucket(data, loot, new Candidate(new IrisLootSource(table), loot.getWeight()), access, exact, basic, global);
        }

        for (IrisObjectVanillaLoot loot : placement.getVanillaLoot()) {
            if (loot == null || loot.getWeight() <= 0) {
                continue;
            }
            NativeContainerLoot.Table table = access.table(loot.getName());
            if (table == null) {
                IrisLogging.warnOnce(IrisData.onceKey(data, VANILLA_LOOT_TABLE_KEY_KIND, loot.getName()),
                        "Couldn't find vanilla loot table " + loot.getName());
                continue;
            }
            bucket(data, loot, new Candidate(new NativeLootSource(table, loot.getName()), loot.getWeight()), access, exact, basic, global);
        }

        List<Candidate> pool = !exact.isEmpty() ? exact : !basic.isEmpty() ? basic : global;
        return LootResolver.pickWeighted(pool, Candidate::weight, rng);
    }

    private static void bucket(IrisData data, IObjectLoot loot, Candidate candidate, NativeContainerLoot access, List<Candidate> exact, List<Candidate> basic, List<Candidate> global) {
        if (loot.getFilter().isEmpty()) {
            global.add(candidate);
            return;
        }

        for (NativeBlockState filterState : loot.getFilter(data)) {
            if (access.matches(filterState, loot.isExact())) {
                (loot.isExact() ? exact : basic).add(candidate);
                return;
            }
        }
    }

    private interface LootSource {
        String key(String dimension);
    }

    private record IrisLootSource(IrisLootTable table) implements LootSource {
        @Override
        public String key(String dimension) {
            return table.minecraftKey(dimension);
        }
    }

    private record NativeLootSource(NativeContainerLoot.Table table, String name) implements LootSource {
        @Override
        public String key(String dimension) {
            return name;
        }
    }

    private record Candidate(LootSource source, int weight) {
    }
}
