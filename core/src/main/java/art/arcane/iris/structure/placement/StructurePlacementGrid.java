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

package art.arcane.iris.structure.placement;

import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class StructurePlacementGrid {
    private static final long DENSITY_SIGNATURE = 0x6A09E667F3BCC909L;
    private static final long PRIORITY_SIGNATURE = 0xBB67AE8584CAA73BL;
    private static final long SPOT_SIGNATURE = 0x510E527FADE682D1L;
    /** How many chunks a cell of a spread grid has for a layout, which takes the first that suits it. */
    private static final int SPOTS = 18;
    /** How many of them are for the structure the cell draws, and then for each one it takes instead. */
    private static final int OWN_SPOTS = 10;
    private static final int SPOTS_INSTEAD = 4;
    /** How far the other spots of a cell lie from its first at most: this many chunks, or this part of a wide cell. */
    private static final int SPOT_REACH = 10;
    private static final int SPOT_REACH_PART = 4;
    /** Steps that leave the spots of a cell well spread, however many of them are taken. */
    private static final double SPOT_STEP_X = 0.7548776662466927D;
    private static final double SPOT_STEP_Z = 0.5698402909980532D;

    // Spots depend only on the grid settings. The arrays are shared, so never hand them out.
    private static final AtomicReferenceArray<Spread> RECENT = new AtomicReferenceArray<>(4096);

    private record Spread(int cellX, int cellZ, int spacing, int separation, int salt, long seed, List<int[]> coordinates) {
    }

    private static List<int[]> candidates(int x, int z, int spacing, int separation, int salt, long seed) {
        int slot = (int) mix(seed, x, z, salt) & (RECENT.length() - 1);
        Spread found = RECENT.get(slot);
        if (found != null && found.cellX == x && found.cellZ == z && found.spacing == spacing
                && found.separation == separation && found.salt == salt && found.seed == seed) {
            return found.coordinates;
        }
        List<int[]> coordinates = cellSpots(x, z, spacing, separation, salt, SPOTS, seed);
        RECENT.set(slot, new Spread(x, z, spacing, separation, salt, seed, coordinates));
        return coordinates;
    }

    private StructurePlacementGrid() {
    }

    /** Whether the placement may start in the chunk. A layout on a spread grid does so in one of the {@link #spots} of its cell at most. */
    public static boolean startsInChunk(IrisStructurePlacement placement, int cx, int cz, long seed) {
        return switch (placement.getDistribution()) {
            case RANDOM_SPREAD -> isSpot(placement, cx, cz, seed);
            case DENSITY -> densityStart(placement, cx, cz, seed);
            case CONCENTRIC_RINGS -> concentricRingsStart(cx, cz, placement, seed);
        };
    }

    /** Visits every chunk {@link #startsInChunk} accepts inside the bounds, one spread cell or ring entry at a time where it can. */
    public static void forEachStart(IrisStructurePlacement placement, int minX, int minZ, int maxX, int maxZ, long seed,
                                    StartVisitor visitor) {
        forEachStart(placement, spotCount(placement), minX, minZ, maxX, maxZ, seed, visitor);
    }

    /** The same with nothing but the {@link #firstSpot} of each cell. */
    static void forEachFirstSpot(IrisStructurePlacement placement, int minX, int minZ, int maxX, int maxZ, long seed, StartVisitor visitor) {
        forEachStart(placement, 1, minX, minZ, maxX, maxZ, seed, visitor);
    }

    private static void forEachStart(IrisStructurePlacement placement, int spots, int minX, int minZ, int maxX, int maxZ, long seed,
                                     StartVisitor visitor) {
        switch (placement.getDistribution()) {
            case RANDOM_SPREAD -> {
                int spacing = Math.max(1, placement.getSpacing());
                int salt = placementSalt(placement);
                int reach = spots == 1 ? 0 : spotReach(spacing);
                for (int cellX = Math.floorDiv(minX, spacing); cellX <= Math.floorDiv(maxX, spacing); cellX++) {
                    for (int cellZ = Math.floorDiv(minZ, spacing); cellZ <= Math.floorDiv(maxZ, spacing); cellZ++) {
                        int[] first = randomSpreadCellChunk(cellX, cellZ, spacing, placement.getSeparation(), salt, seed);
                        if (first[0] < minX - reach || first[0] > maxX + reach || first[1] < minZ - reach || first[1] > maxZ + reach) {
                            continue;
                        }
                        if (spots == 1) {
                            visitWithin(first, minX, minZ, maxX, maxZ, visitor);
                            continue;
                        }
                        for (int[] spot : candidates(cellX, cellZ, spacing, placement.getSeparation(), salt, seed)) {
                            visitWithin(spot, minX, minZ, maxX, maxZ, visitor);
                        }
                    }
                }
            }
            case CONCENTRIC_RINGS -> {
                for (int index = 0; index < Math.max(1, placement.getRingCount()); index++) {
                    visitWithin(concentricRingChunk(placement, index, seed), minX, minZ, maxX, maxZ, visitor);
                }
            }
            case DENSITY -> {
                for (int chunkX = minX; chunkX <= maxX; chunkX++) {
                    for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                        if (densityStart(placement, chunkX, chunkZ, seed)) {
                            visitor.visit(chunkX, chunkZ);
                        }
                    }
                }
            }
        }
    }

    private static void visitWithin(int[] chunk, int minX, int minZ, int maxX, int maxZ, StartVisitor visitor) {
        if (chunk != null && chunk[0] >= minX && chunk[0] <= maxX && chunk[1] >= minZ && chunk[1] <= maxZ) {
            visitor.visit(chunk[0], chunk[1]);
        }
    }

    public static RNG placementRng(IrisStructurePlacement placement, int cx, int cz, long seed) {
        return new RNG(placementSeed(placement, cx, cz, seed));
    }

    /** How many chunks a cell of the placement's grid has for its one start. Only a layout can be refused by the land. */
    static int spotCount(IrisStructurePlacement placement) {
        return placement.getDistribution() == StructureDistribution.RANDOM_SPREAD && placement.hasIrisStructures() ? SPOTS : 1;
    }

    /** The chunks the cell around a chunk may start its structure in, the one it takes when nothing is in the way first. */
    static List<int[]> spots(IrisStructurePlacement placement, int cx, int cz, long seed) {
        if (placement.getDistribution() != StructureDistribution.RANDOM_SPREAD) {
            return List.of(new int[]{cx, cz});
        }
        int spacing = Math.max(1, placement.getSpacing());
        return cellSpots(Math.floorDiv(cx, spacing), Math.floorDiv(cz, spacing), spacing, placement.getSeparation(),
                placementSalt(placement), spotCount(placement), seed);
    }

    /** The first of the {@link #spots}. */
    static int[] firstSpot(IrisStructurePlacement placement, int cx, int cz, long seed) {
        if (placement.getDistribution() != StructureDistribution.RANDOM_SPREAD) {
            return new int[]{cx, cz};
        }
        int spacing = Math.max(1, placement.getSpacing());
        return randomSpreadCellChunk(Math.floorDiv(cx, spacing), Math.floorDiv(cz, spacing), spacing, placement.getSeparation(), placementSalt(placement), seed);
    }

    /** Which structure a chunk of the {@link #spots} is for: 0 for the one the cell draws, 1 for the first it takes instead, and so on. */
    static int turn(IrisStructurePlacement placement, int cx, int cz, long seed) {
        int[] first = firstSpot(placement, cx, cz, seed);
        if (first[0] == cx && first[1] == cz) {
            return 0;
        }
        if (spotCount(placement) == 1) return 0;
        int spacing = Math.max(1, placement.getSpacing());
        List<int[]> spots = candidates(Math.floorDiv(cx, spacing), Math.floorDiv(cz, spacing), spacing,
                placement.getSeparation(), placementSalt(placement), seed);
        for (int index = OWN_SPOTS; index < spots.size(); index++) {
            if (spots.get(index)[0] == cx && spots.get(index)[1] == cz) {
                return 1 + (index - OWN_SPOTS) / SPOTS_INSTEAD;
            }
        }
        return 0;
    }

    private static boolean isSpot(IrisStructurePlacement placement, int cx, int cz, long seed) {
        int spacing = Math.max(1, placement.getSpacing());
        int cellX = Math.floorDiv(cx, spacing);
        int cellZ = Math.floorDiv(cz, spacing);
        int range = Math.max(1, spacing - Math.max(0, Math.min(placement.getSeparation(), spacing - 1)));
        RNG random = new RNG(mix(seed, cellX, cellZ, placementSalt(placement)));
        int firstX = cellX * spacing + random.nextInt(range);
        int firstZ = cellZ * spacing + random.nextInt(range);
        if (firstX == cx && firstZ == cz) {
            return true;
        }
        int reach = spotReach(spacing);
        if (Math.abs(firstX - cx) > reach || Math.abs(firstZ - cz) > reach) {
            return false;
        }
        int count = spotCount(placement);
        if (count == 1) return false;
        return otherSpots(cellX, cellZ, spacing, placement.getSeparation(), placementSalt(placement), count,
                seed, firstX, firstZ, null, cx, cz);
    }

    /** The first {@code count} chunks a cell of a spread grid may start its structure in, without those that come twice. */
    static List<int[]> cellSpots(int cellX, int cellZ, int spacing, int separation, int salt, int count, long seed) {
        int[] first = randomSpreadCellChunk(cellX, cellZ, spacing, separation, salt, seed);
        if (count == 1) {
            return List.of(first);
        }
        List<int[]> spots = new ArrayList<>(count);
        spots.add(first);
        otherSpots(cellX, cellZ, spacing, separation, salt, count, seed, first[0], first[1], spots, 0, 0);
        return spots;
    }

    /**
     * Generates the alternative spread coordinates. With a null list this is a membership query and
     * returns as soon as the requested chunk is found, avoiding a temporary list for every chunk.
     */
    private static boolean otherSpots(int cellX, int cellZ, int spacing, int separation, int salt, int count,
                                      long seed, int firstX, int firstZ, List<int[]> spots, int cx, int cz) {
        int cell = Math.max(1, spacing);
        int range = Math.max(1, cell - Math.max(0, Math.min(separation, cell - 1)));
        int reach = spotReach(cell);
        int west = Math.min(reach, firstX - cellX * cell);
        int east = Math.min(reach, cellX * cell + range - 1 - firstX);
        int north = Math.min(reach, firstZ - cellZ * cell);
        int south = Math.min(reach, cellZ * cell + range - 1 - firstZ);
        long start = mix(seed ^ SPOT_SIGNATURE, cellX, cellZ, salt);
        double startX = unitDouble(start);
        double startZ = unitDouble(mix(start, cellX, cellZ, salt));
        for (int index = 1; index < count; index++) {
            double aside = fraction(startX + index * SPOT_STEP_X) * (west + east) - west;
            double ahead = fraction(startZ + index * SPOT_STEP_Z) * (north + south) - north;
            // Closer together around the first, where the land is most likely still the same.
            double pull = Math.max(Math.abs(aside), Math.abs(ahead)) / Math.max(1, Math.max(Math.max(west, east), Math.max(north, south)));
            int x = firstX + (int) Math.round(aside * pull);
            int z = firstZ + (int) Math.round(ahead * pull);
            if (spots == null) {
                if (x == cx && z == cz) return true;
            } else if (!contains(spots, x, z)) {
                spots.add(new int[]{x, z});
            }
        }
        return false;
    }

    private static boolean contains(List<int[]> spots, int x, int z) {
        for (int index = 0; index < spots.size(); index++) {
            int[] spot = spots.get(index);
            if (spot[0] == x && spot[1] == z) {
                return true;
            }
        }
        return false;
    }

    private static int spotReach(int spacing) {
        return Math.max(SPOT_REACH, spacing / SPOT_REACH_PART);
    }

    private static double fraction(double value) {
        return value - Math.floor(value);
    }

    /** The {chunkX, chunkZ} a cell of a spread grid prefers for its start. */
    public static int[] randomSpreadCellChunk(int cellX, int cellZ, int spacing, int separation, int salt, long seed) {
        int sp = Math.max(1, spacing);
        int sep = Math.max(0, Math.min(separation, sp - 1));
        RNG r = new RNG(mix(seed, cellX, cellZ, salt));
        int range = Math.max(1, sp - sep);
        int startCx = cellX * sp + r.nextInt(range);
        int startCz = cellZ * sp + r.nextInt(range);
        return new int[]{startCx, startCz};
    }

    public static int[] concentricRingChunk(IrisStructurePlacement placement, int placementIndex, long seed) {
        int count = Math.max(1, placement.getRingCount());
        if (placementIndex < 0 || placementIndex >= count) {
            return null;
        }
        int distance = Math.max(1, placement.getRingDistance());
        int spread = Math.max(1, placement.getRingSpread());
        int ring = Math.floorDiv(placementIndex, spread) + 1;
        int firstIndex = (ring - 1) * spread;
        int slots = Math.min(spread, count - firstIndex);
        int slot = placementIndex - firstIndex;
        double slotAngle = (2.0 * Math.PI) / slots;
        double offset = unitDouble(mix(seed, ring, count, placementSalt(placement))) * slotAngle;
        double angle = offset + (slot * slotAngle);
        long configuredRadius = (long) ring * distance;
        if (configuredRadius > Integer.MAX_VALUE) {
            return null;
        }
        int radius = (int) configuredRadius;
        return new int[]{
                (int) Math.round(Math.cos(angle) * radius),
                (int) Math.round(Math.sin(angle) * radius)
        };
    }

    private static boolean concentricRingsStart(int cx, int cz, IrisStructurePlacement placement, long seed) {
        if (cx == 0 && cz == 0) {
            return false;
        }
        int distance = Math.max(1, placement.getRingDistance());
        int count = Math.max(1, placement.getRingCount());
        int spread = Math.max(1, placement.getRingSpread());
        double dist = Math.sqrt((double) cx * cx + (double) cz * cz);
        int estimatedRing = (int) Math.round(dist / distance);
        int ringCount = Math.ceilDiv(count, spread);
        int firstRing = Math.max(1, estimatedRing - 1);
        int lastRing = Math.min(ringCount, estimatedRing + 1);
        for (int ring = firstRing; ring <= lastRing; ring++) {
            int firstIndex = (ring - 1) * spread;
            int slots = Math.min(spread, count - firstIndex);
            if (slots <= 0) {
                continue;
            }
            double slotAngle = (2.0 * Math.PI) / slots;
            double offset = unitDouble(mix(seed, ring, count, placementSalt(placement))) * slotAngle;
            double slotPosition = (Math.atan2(cz, cx) - offset) / slotAngle;
            int nearestSlot = Math.floorMod((int) Math.round(slotPosition), slots);
            for (int delta = -1; delta <= 1; delta++) {
                int slot = Math.floorMod(nearestSlot + delta, slots);
                int[] candidate = concentricRingChunk(placement, firstIndex + slot, seed);
                if (candidate != null && candidate[0] == cx && candidate[1] == cz) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean densityStart(IrisStructurePlacement placement, int cx, int cz, long seed) {
        double density = placement.getDensity();
        if (density <= 0.0) {
            return false;
        }
        if (density >= 1.0) {
            return true;
        }
        RNG rng = new RNG(placementSeed(placement, cx, cz, seed) ^ DENSITY_SIGNATURE);
        return rng.chance(density);
    }

    public static long placementIdentity(IrisStructurePlacement placement) {
        long signature = 1469598103934665603L;
        signature = appendLong(signature, placement.getDistribution().ordinal());
        signature = appendLong(signature, placement.getSalt());
        String placementId = placement.getPlacementId();
        if (placementId != null && !placementId.isBlank()) {
            signature = appendLong(signature, 1L);
            signature = appendSignature(signature, placementId.trim());
        } else {
            signature = appendLong(signature, 0L);
            signature = appendLong(signature, placement.getSpacing());
            signature = appendLong(signature, placement.getSeparation());
            signature = appendLong(signature, Double.doubleToLongBits(placement.getDensity()));
            signature = appendLong(signature, placement.getRingCount());
            signature = appendLong(signature, placement.getRingDistance());
            signature = appendLong(signature, placement.getRingSpread());
            signature = appendLong(signature, placement.getMinHeight());
            signature = appendLong(signature, placement.getMaxHeight());
            signature = appendLong(signature, placement.isUnderground() ? 1L : 0L);
            signature = appendLong(signature, placement.isUnderwater() ? 1L : 0L);
            signature = appendSources(signature, placement);
            if (placement.isAllowWater()) {
                signature = appendLong(signature, 1L);
            }
        }
        return signature;
    }

    /** Which of two structures that want the same ground gets it: the one with the higher priority, compared unsigned. */
    static long placementPriority(IrisStructurePlacement placement, int cx, int cz, long seed) {
        return placementSeed(placement, cx, cz, seed ^ PRIORITY_SIGNATURE);
    }

    private static long placementSeed(IrisStructurePlacement placement, int cx, int cz, long seed) {
        long signature = placementIdentity(placement);
        int identitySalt = (int) (signature ^ (signature >>> 32));
        return mix(seed ^ signature, cx, cz, placementSalt(placement) ^ identitySalt);
    }

    private static long appendSignature(long signature, String value) {
        long result = appendLong(signature, value.length());
        for (int index = 0; index < value.length(); index++) {
            result = (result ^ value.charAt(index)) * 1099511628211L;
        }
        return result;
    }

    private static long appendLong(long signature, long value) {
        long result = signature;
        long remaining = value;
        for (int index = 0; index < Long.BYTES; index++) {
            result = (result ^ (remaining & 0xffL)) * 1099511628211L;
            remaining >>>= Byte.SIZE;
        }
        return result;
    }

    private static long appendSources(long signature, IrisStructurePlacement placement) {
        long result = signature;
        if (placement.hasIrisStructures()) {
            result = appendLong(result, 1L);
            result = appendLong(result, placement.getStructures().size());
            for (String key : placement.getStructures()) {
                result = appendSignature(result, key == null ? "" : key);
            }
            return result;
        }
        result = appendLong(result, 2L);
        if (placement.getNativeStructures() == null) {
            return appendLong(result, 0L);
        }
        result = appendLong(result, placement.getNativeStructures().size());
        for (IrisNativeStructure source : placement.getNativeStructures()) {
            if (source == null) {
                result = appendSignature(result, "");
                result = appendLong(result, 0L);
                continue;
            }
            result = appendSignature(result,
                    source.getStructure() == null ? "" : source.getStructure());
            result = appendLong(result, source.getWeight());
        }
        return result;
    }

    static int placementSalt(IrisStructurePlacement placement) {
        String placementId = placement.getPlacementId();
        long identity;
        if (placementId != null && !placementId.isBlank()) {
            identity = appendSignature(1469598103934665603L, placementId.trim());
        } else {
            identity = 1469598103934665603L;
            identity = appendLong(identity, placement.getDistribution().ordinal());
            identity = appendLong(identity, placement.getSpacing());
            identity = appendLong(identity, placement.getSeparation());
            identity = appendLong(identity, Double.doubleToLongBits(placement.getDensity()));
            identity = appendLong(identity, placement.getRingCount());
            identity = appendLong(identity, placement.getRingDistance());
            identity = appendLong(identity, placement.getRingSpread());
            identity = appendLong(identity, placement.getMinHeight());
            identity = appendLong(identity, placement.getMaxHeight());
            identity = appendLong(identity, placement.isUnderground() ? 1L : 0L);
            identity = appendLong(identity, placement.isUnderwater() ? 1L : 0L);
            identity = appendSources(identity, placement);
        }
        return placement.getSalt() ^ (int) (identity ^ (identity >>> 32));
    }

    private static double unitDouble(long value) {
        return (value >>> 11) * 0x1.0p-53;
    }

    public static long mix(long seed, int a, int b, int salt) {
        long h = seed;
        h = h * 6364136223846793005L + (a * 341873128712L);
        h = h * 6364136223846793005L + (b * 132897987541L);
        h = h * 6364136223846793005L + salt;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        return h;
    }

    @FunctionalInterface
    public interface StartVisitor {
        void visit(int chunkX, int chunkZ);
    }
}
