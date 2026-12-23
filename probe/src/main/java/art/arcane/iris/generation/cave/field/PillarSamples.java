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
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.SplittableRandom;

/** Pillars measured at a set of blocks, so that Studio can check it draws the same ones. */
public final class PillarSamples {
    public static final Class<?> STAND = PillarStand.class;
    /** The classes that decide where pillars stand and what they paint, for their constants. */
    public static final List<Class<?>> PLACING = List.of(PillarStands.class, ChunkPillars.class);
    public static final Class<?> ROOMS = CavernShape.class;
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
        PillarStand.Size size = new PillarStand.Size(random.nextInt(-400, 400), random.nextInt(-400, 400), random.nextInt(4, 60),
                random.nextDouble(6D, 48D), random.nextDouble(1D, 7D), random.nextDouble(0.4D, 3D), random.nextDouble(0.4D, 3D),
                random.nextDouble(0D, 0.4D), random.nextDouble(0D, 0.8D));
        long seed = random.nextLong();
        PillarStand stand = new PillarStand(shape, size, seed);
        JsonObject pillar = new JsonObject();
        pillar.addProperty("shape", shape.name());
        pillar.addProperty("seed", Long.toUnsignedString(seed, 16));
        for (RecordComponent part : PillarStand.Size.class.getRecordComponents()) {
            try {
                pillar.addProperty(part.getName(), (double) part.getAccessor().invoke(size));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }
        pillar.addProperty("reach", stand.reach());
        JsonArray blocks = new JsonArray();
        for (int index = 0; index < BLOCKS_PER_PILLAR; index++) {
            double x = size.x() + random.nextInt((int) -size.radius() * 3, (int) (size.radius() * 3) + 2);
            double y = size.floor() + random.nextInt(-3, (int) size.height() + 3);
            double z = size.z() + random.nextInt((int) -size.radius() * 3, (int) (size.radius() * 3) + 2);
            double unevenness = random.nextDouble(-1D, 1D);
            JsonArray block = new JsonArray();
            for (double value : new double[]{x, y, z, unevenness, stand.outside(x, y, z, unevenness)}) {
                block.add(value);
            }
            block.add(stand.bears(x, y, z));
            blocks.add(block);
        }
        pillar.add("blocks", blocks);
        return pillar;
    }
}
