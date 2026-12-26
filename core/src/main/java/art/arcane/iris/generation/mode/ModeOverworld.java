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

package art.arcane.iris.generation.mode;

import art.arcane.iris.generation.stage.IrisBiomeActuator;
import art.arcane.iris.generation.stage.IrisDecorantActuator;
import art.arcane.iris.generation.stage.IrisTerrainNormalActuator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMode;
import art.arcane.iris.generation.runtime.EngineStage;
import art.arcane.iris.generation.runtime.IrisEngineMode;
import art.arcane.iris.generation.stage.IrisCarveModifier;
import art.arcane.iris.generation.stage.IrisCustomModifier;
import art.arcane.iris.generation.stage.IrisDepositModifier;
import art.arcane.iris.generation.stage.IrisFloatingChildBiomeModifier;
import art.arcane.iris.generation.stage.IrisPerfectionModifier;
import art.arcane.iris.generation.stage.IrisPostModifier;
import art.arcane.iris.generation.context.ChunkContext;

import static art.arcane.iris.generation.runtime.EngineStage.counted;
import static art.arcane.iris.generation.runtime.GenerationMeter.Stage.BIOMES;
import static art.arcane.iris.generation.runtime.GenerationMeter.Stage.CAVE_WALLS;
import static art.arcane.iris.generation.runtime.GenerationMeter.Stage.DECORATORS;
import static art.arcane.iris.generation.runtime.GenerationMeter.Stage.DEPOSITS;
import static art.arcane.iris.generation.runtime.GenerationMeter.Stage.LAYERS;
import static art.arcane.iris.generation.runtime.GenerationMeter.Stage.PLACEMENT;

public class ModeOverworld extends IrisEngineMode implements EngineMode {
    public ModeOverworld(Engine engine) {
        super(engine);
        IrisTerrainNormalActuator terrain = new IrisTerrainNormalActuator(getEngine());
        IrisBiomeActuator biome = new IrisBiomeActuator(getEngine());
        IrisDecorantActuator decorant = new IrisDecorantActuator(getEngine());
        IrisCarveModifier cave = new IrisCarveModifier(getEngine());
        IrisPostModifier post = new IrisPostModifier(getEngine());
        IrisDepositModifier deposit = new IrisDepositModifier(getEngine());
        IrisPerfectionModifier perfection = new IrisPerfectionModifier(getEngine());
        IrisCustomModifier custom = new IrisCustomModifier(getEngine());
        IrisFloatingChildBiomeModifier floatingChildBiomes = new IrisFloatingChildBiomeModifier(getEngine());
        EngineStage sBiome = counted(BIOMES, (x, z, k, p, m, c) -> biome.actuate(x, z, p, m, c));
        EngineStage sGenMatter = (x, z, k, p, m, c) -> generateTerrainMatterForChunk(x >> 4, z >> 4, m, c);
        EngineStage sTerrain = counted(LAYERS, (x, z, k, p, m, c) -> terrain.actuate(x, z, k, m, c));
        EngineStage sDecorant = counted(DECORATORS, (x, z, k, p, m, c) -> decorant.actuate(x, z, k, m, c));
        EngineStage sCave = counted(CAVE_WALLS, (x, z, k, p, m, c) -> cave.modify(x >> 4, z >> 4, k, m, c));
        EngineStage sDeposit = counted(DEPOSITS, (x, z, k, p, m, c) -> deposit.modify(x, z, k, m, c));
        EngineStage sPost = counted(LAYERS, (x, z, k, p, m, c) -> post.modify(x, z, k, m, c));
        EngineStage sInsertMatter = counted(PLACEMENT, (x, z, K, p, m, c) -> getMantle().insertMatter(x >> 4, z >> 4, K, m, c));
        EngineStage sFloatingTerrainSolid = counted(LAYERS, (x, z, k, p, m, c) -> floatingChildBiomes.modify(x, z, k, m, c));
        EngineStage sFloatingDecorate = counted(DECORATORS, (x, z, k, p, m, c) -> floatingChildBiomes.decorateColumns(x, z, k, m, c));
        EngineStage sPerfection = counted(DECORATORS, (x, z, k, p, m, c) -> perfection.modify(x, z, k, m, c));
        EngineStage sCustom = (x, z, k, p, m, c) -> custom.modify(x, z, k, m, c);

        // Matter runs on the calling thread so its window fans out across the burst pool (a pool
        // thread would run every chunk of the window inline) while biome and terrain run alongside.
        registerTerrainStage(burstAround(
                sGenMatter,
                sBiome,
                sTerrain
        ));
        registerTerrainStage(sCave);
        registerTerrainStage(sPost);
        registerTerrainStage(sFloatingTerrainSolid);
        registerStage(outsideLand(counted(CAVE_WALLS, (x, z, k, p, m, c) -> cave.decorateNaturalCaves(x, z, k, c))));
        // Never burst these three: all of them write the same block hunk (and sDecorant reads
        // the surface sInsertMatter writes), so parallel order is scheduler-dependent. The
        // production path already runs them inline in this order; sequential registration
        // makes studio (the only multicore path) match production and the goldenhash baseline.
        registerStage((x, z, k, p, m, c) -> generateContentMatter(x >> 4, z >> 4, m || getEngine().isStudio(), c));
        registerStage(counted(LAYERS, (x, z, k, p, m, c) -> post.leaveShapedGround(x, z, k, c)));
        registerStage(sDeposit);
        registerStage(sInsertMatter);
        registerStage(sDecorant);
        registerStage(outsideLand(sFloatingDecorate));
        // Matter puts the bare rock of planned rooms back, and plants must be judged on the painted floor.
        registerStage(outsideLand(counted(CAVE_WALLS, (x, z, k, p, m, c) -> cave.preserveSubterrain(x, z, k))));
        registerStage(sPerfection);
        if (getEngine().getDimensionStackContext() == null) {
            registerStage(sCustom);
        }
    }

    /** A chunk that is all land of another dimension has no caves, rooms and islands of Iris. */
    private static EngineStage outsideLand(EngineStage stage) {
        return (x, z, blocks, biomes, multicore, context) -> {
            if (!context.isAllLand()) {
                stage.generate(x, z, blocks, biomes, multicore, context);
            }
        };
    }

    @Override
    public void generateLandMatter(int x, int z, boolean multicore, ChunkContext context) {
        generateTerrainMatterForChunk(x >> 4, z >> 4, multicore, context);
    }

    void generateTerrainMatterForChunk(int x, int z, boolean multicore, ChunkContext context) {
        boolean studioParallel = getEngine().isStudio()
                && !(context.isNaturalTerrain() && context.getComplex().getTerrainTransform() != null);
        generateTerrainMatter(x, z, multicore || studioParallel, context);
    }
}
