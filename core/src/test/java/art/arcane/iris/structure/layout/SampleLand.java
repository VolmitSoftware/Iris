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

package art.arcane.iris.structure.layout;

import java.util.function.IntBinaryOperator;

/** Land from a formula, with water up to a level wherever the ground is under it. */
record SampleLand(IntBinaryOperator height, int waterLevel) implements LayoutTerrain {
    static final int DRY_LEVEL = -1_000;

    static SampleLand flat() {
        return new SampleLand((x, z) -> 70, DRY_LEVEL);
    }

    static SampleLand slope(double perBlock) {
        return new SampleLand((x, z) -> 70 + (int) Math.round(x * perBlock), DRY_LEVEL);
    }

    static SampleLand hills(long seed) {
        return new SampleLand((x, z) -> 70 + (int) Math.round(4 * Math.sin((x + seed * 7) / 11D) + 3 * Math.cos((z - seed * 5) / 9D)), DRY_LEVEL);
    }

    /** Mountainsides with steep flanks and hollows. */
    static SampleLand mountains(long seed) {
        return new SampleLand((x, z) -> 110 + (int) Math.round(20 * Math.sin((x + seed * 23) / 26D) + 16 * Math.cos((z - seed * 31) / 21D)), DRY_LEVEL);
    }

    /** Broad hills and hollows. */
    static SampleLand foothills(long seed) {
        return new SampleLand((x, z) -> 110 + (int) Math.round(14 * Math.sin((x + seed * 23) / 38D) + 11 * Math.cos((z - seed * 31) / 31D)), DRY_LEVEL);
    }

    /** Level land that falls away on one side. */
    static SampleLand flank(int fromX, double perBlock) {
        return new SampleLand((x, z) -> 110 - (int) Math.round(perBlock * Math.max(0, x - fromX)), DRY_LEVEL);
    }

    /** Wide hills, as steep as a road just climbs. */
    static SampleLand rolling(long seed) {
        return new SampleLand((x, z) -> 80 + (int) Math.round(7 * Math.sin((x + seed * 13) / 19D) + 6 * Math.cos((z - seed * 11) / 17D)), DRY_LEVEL);
    }

    /** Steep land that falls away from one level place. */
    static SampleLand terrace(int atX, int atZ, int radius) {
        return new SampleLand((x, z) -> 70 - (int) Math.round(1.5 * Math.max(0, Math.hypot(x - atX, z - atZ) - radius)), DRY_LEVEL);
    }

    /** A river along z between two x, ten blocks deep. */
    static SampleLand river(int fromX, int toX) {
        return new SampleLand((x, z) -> x >= fromX && x <= toX ? 56 : 70, 66);
    }

    /** Flat land that a gorge without water cuts into from the south, as steep as one just climbs. */
    static SampleLand gorge(int middleX, int headZ, int halfWidth) {
        return new SampleLand((x, z) -> 90 - (int) Math.clamp(Math.round(halfWidth - Math.hypot(x - middleX, Math.min(0, z - headZ - halfWidth))), 0, 26), DRY_LEVEL);
    }

    /** Flat land with a round hollow in it that has sheer sides. */
    static SampleLand sinkhole(int middleX, int middleZ, int radius) {
        return new SampleLand((x, z) -> Math.hypot(x - middleX, z - middleZ) < radius ? 66 : 90, DRY_LEVEL);
    }

    /** Flat land with streams that wind around each other and meet. */
    static SampleLand streams(long seed) {
        return new SampleLand((x, z) -> Math.abs(Math.sin((x + 31 * seed) / 37D + Math.cos(z / 23D)) + Math.sin((z - 17 * seed) / 31D + Math.sin(x / 19D))) < 0.16 ? 56 : 68, 66);
    }

    /** The same land with single columns standing up or sinking in here and there. */
    SampleLand uneven(long seed) {
        LayoutNoise bumps = new LayoutNoise(seed);
        return new SampleLand((x, z) -> {
            double grain = bumps.grain(x, z);
            return height.applyAsInt(x, z) + (grain < 0.04 ? 1 : grain > 0.96 ? -1 : 0);
        }, waterLevel);
    }

    /** Flat land by a lake with a ragged shore, and narrow creeks that end short of the middle. */
    static SampleLand creeks(int middleX, int middleZ, long seed) {
        return new SampleLand((x, z) -> {
            double awayX = x - middleX;
            double awayZ = z - middleZ;
            double away = Math.hypot(awayX, awayZ);
            double around = Math.atan2(awayZ, awayX) + 0.25 * Math.sin(away / 13 + seed);
            double aside = away * Math.sin(Math.abs(Math.IEEEremainder(around - seed, 2 * Math.PI / 5)));
            boolean creek = away > 34 + 9 * (seed % 4) && aside < 2.5;
            boolean lake = awayZ > 62 + 9 * Math.sin((x + 5 * seed) / 8D);
            return creek || lake ? 60 : 70;
        }, 66);
    }

    /** Flat land with three round ponds around the middle. */
    static SampleLand ponds(int middleX, int middleZ) {
        return new SampleLand((x, z) -> Math.hypot(x - middleX + 53, z - middleZ + 99) < 18 || Math.hypot(x - middleX - 32, z - middleZ + 72) < 17
                || Math.hypot(x - middleX + 79, z - middleZ - 64) < 20 ? 60 : 70, 66);
    }

    @Override
    public int ground(int x, int z) {
        return height.applyAsInt(x, z);
    }

    @Override
    public int waterSurface(int x, int z) {
        return ground(x, z) < waterLevel ? waterLevel : DRY;
    }

    @Override
    public int minY() {
        return -63;
    }

    @Override
    public int maxY() {
        return 319;
    }
}
