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

package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CavePillarShape;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.SplittableRandom;

/** Pillars measured at a set of blocks, so that Studio can check it draws the same ones. */
public final class PillarSamples {
    public static final Class<?> STAND = PillarStand.class;
    public static final Class<?> PLACING = PillarStands.class;
    private static final int PILLARS_PER_SHAPE = 3;
    private static final int BLOCKS_PER_PILLAR = 60;

    private PillarSamples() {
    }

    public static JsonArray export() {
        JsonArray pillars = new JsonArray();
        for (CavePillarShape shape : CavePillarShape.values()) {
            SplittableRandom random = new SplittableRandom(shape.name().hashCode());
            for (int index = 0; index < PILLARS_PER_SHAPE; index++) {
                pillars.add(pillar(shape, random));
            }
        }
        return pillars;
    }

    private static JsonObject pillar(CavePillarShape shape, SplittableRandom random) {
        double x = random.nextInt(-400, 400);
        double z = random.nextInt(-400, 400);
        double floor = random.nextInt(4, 60);
        double height = random.nextDouble(6D, 48D);
        PillarStand.Choice choice = new PillarStand.Choice(span(random, 2D, 14D), span(random, 0.4D, 3D), span(random, 0.4D, 3D),
                span(random, 0D, 0.4D), span(random, 0D, 0.8D));
        long seed = random.nextLong();
        PillarStand stand = PillarStand.grown(shape, x, z, floor, height, choice, seed);
        JsonObject pillar = new JsonObject();
        pillar.addProperty("shape", shape.name());
        pillar.addProperty("seed", Long.toUnsignedString(seed, 16));
        pillar.addProperty("x", x);
        pillar.addProperty("z", z);
        pillar.addProperty("floor", floor);
        pillar.addProperty("height", height);
        pillar.add("choice", new Gson().toJsonTree(choice));
        pillar.addProperty("reach", stand.reach());
        int wide = (int) Math.ceil(choice.thickness().most() * 1.5D);
        JsonArray blocks = new JsonArray();
        for (int index = 0; index < BLOCKS_PER_PILLAR; index++) {
            double blockX = x + random.nextInt(-wide, wide + 1);
            double blockY = floor + random.nextInt(-3, (int) height + 3);
            double blockZ = z + random.nextInt(-wide, wide + 1);
            double unevenness = random.nextDouble(-1D, 1D);
            JsonArray block = new JsonArray();
            for (double value : new double[]{blockX, blockY, blockZ, unevenness, stand.outside(blockX, blockY, blockZ, unevenness)}) {
                block.add(value);
            }
            block.add(stand.bears(blockX, blockY, blockZ));
            blocks.add(block);
        }
        pillar.add("blocks", blocks);
        return pillar;
    }

    private static PillarStand.Span span(SplittableRandom random, double from, double to) {
        double least = random.nextDouble(from, to);
        return new PillarStand.Span(least, random.nextDouble(least, to));
    }
}
