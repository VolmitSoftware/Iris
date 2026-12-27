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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.iris.structure.placement.IrisStructureWater;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWaterRules;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.structure.StructureCarveEnvelope;
import art.arcane.volmlib.util.structure.StructureCarveShape;
import art.arcane.volmlib.util.structure.StructureCarvingFootprint;
import art.arcane.volmlib.util.structure.StructureTerrainMode;

/** The room a structure clears around its pieces. No column depends on another, so it may be cleared in parts. */
sealed interface StructureCarve {
    MatterCavern OPEN = new MatterCavern(true, "", (byte) 3);

    /** Clears what lies in the columns inside the bounds. */
    void write(MantleWriter writer, LayoutBounds part);

    /** The columns it clears something in. */
    LayoutBounds columns();

    default long heapBytes() {
        return 0L;
    }

    /** Null when the structure leaves the terrain around it alone. */
    static StructureCarve of(Engine engine, String structure, KList<PlacedStructurePiece> pieces, IrisStructureTerrain terrain, long seed) {
        StructureTerrainMode mode = terrain.resolvedMode();
        return switch (mode) {
            case PRESERVE, SOURCE -> null;
            case BORE -> box(engine, pieces, terrain);
            case FORCE_CARVE -> terrain.resolvedShape() == StructureCarveShape.BOX ? box(engine, pieces, terrain) : shell(engine, pieces, terrain, seed);
            default -> throw new IllegalStateException("Terrain mode " + mode + " is not implemented for structure '" + structure + "'");
        };
    }

    private static StructureCarve box(Engine engine, KList<PlacedStructurePiece> pieces, IrisStructureTerrain terrain) {
        int minY = Math.max(lowest(engine), pieces.stream().mapToInt(PlacedStructurePiece::getMinY).min().orElseThrow() - Math.max(0, terrain.getFloorPadding()));
        int maxY = Math.min(highest(engine), pieces.stream().mapToInt(PlacedStructurePiece::getMaxY).max().orElseThrow() + Math.max(0, terrain.getCeilingPadding()));
        return new Box(engine, columns(pieces).grown(Math.max(0, terrain.getHorizontalPadding())), minY, maxY);
    }

    private static StructureCarve shell(Engine engine, KList<PlacedStructurePiece> pieces, IrisStructureTerrain terrain, long seed) {
        int margin = Math.max(0, terrain.getHorizontalPadding());
        StructureCarvingFootprint footprint = StructurePieceColumns.from(pieces, margin, Integer.MAX_VALUE);
        if (footprint == null) {
            throw new IllegalStateException("Structure force-carve footprint is empty or exceeds addressable memory");
        }
        if (IrisSettings.get().getGeneral().isDebug()) {
            IrisLogging.info("Overbore carving structure cavern: shape=" + terrain.resolvedShape() + " pieces=" + pieces.size()
                    + " footprint=" + footprint.width() + "x" + footprint.depth() + " margin=" + margin);
        }
        CNG blob = null;
        CNG roll = null;
        if (terrain.resolvedShape() == StructureCarveShape.ERODED && terrain.resolvedErosionStrength() > 0D) {
            LayoutBounds columns = columns(pieces);
            RNG noise = new RNG(seed + Cache.key(columns.minX(), columns.minZ()));
            blob = CNG.signature(noise);
            roll = CNG.signature(noise.nextParallelRNG(0x2A17));
        }
        return new Shell(engine, terrain, footprint, margin, blob, roll);
    }

    private static LayoutBounds columns(KList<PlacedStructurePiece> pieces) {
        return pieces.stream().map(piece -> new LayoutBounds(piece.getMinX(), piece.getMinZ(), piece.getMaxX(), piece.getMaxZ()))
                .reduce(LayoutBounds::union).orElseThrow();
    }

    private static int lowest(Engine engine) {
        return engine.getMinHeight() + 1;
    }

    private static int highest(Engine engine) {
        return engine.getMinHeight() + engine.getHeight() - 1;
    }

    private static StructureWaterRules.Carve water(Engine engine, LayoutBounds part) {
        return StructureWaterRules.carve(IrisStructureWater.mantle(engine.getComplex()), part.minX(), part.minZ(), part.maxX(), part.maxZ());
    }

    /** Heights are world y. */
    record Box(Engine engine, LayoutBounds columns, int minY, int maxY) implements StructureCarve {
        @Override
        public void write(MantleWriter writer, LayoutBounds part) {
            LayoutBounds own = columns.shared(part);
            if (own == null) {
                return;
            }
            StructureWaterRules.Carve water = water(engine, own);
            for (int x = own.minX(); x <= own.maxX(); x++) {
                for (int z = own.minZ(); z <= own.maxZ(); z++) {
                    for (int y = minY - engine.getMinHeight(); y <= maxY - engine.getMinHeight(); y++) {
                        if (!water.keeps(x, y, z)) {
                            writer.setForcedCarve(x, y, z, OPEN);
                        }
                    }
                }
            }
        }
    }

    /**
     * @param blob null when the shell is not eroded
     * @param roll the same
     */
    record Shell(Engine engine, IrisStructureTerrain terrain, StructureCarvingFootprint footprint, int margin, CNG blob, CNG roll) implements StructureCarve {
        @Override
        public LayoutBounds columns() {
            return new LayoutBounds(footprint.minX(), footprint.minZ(), footprint.maxX(), footprint.maxZ());
        }

        @Override
        public long heapBytes() {
            return (long) footprint.width() * footprint.depth() * (Long.BYTES + 2L * Integer.BYTES) + HeapBytes.object(0L);
        }

        @Override
        public void write(MantleWriter writer, LayoutBounds part) {
            LayoutBounds own = columns().shared(part);
            if (own == null) {
                return;
            }
            StructureWaterRules.Carve water = water(engine, own);
            for (int z = own.minZ(); z <= own.maxZ(); z++) {
                for (int x = own.minX(); x <= own.maxX(); x++) {
                    write(writer, water, x, z);
                }
            }
        }

        private void write(MantleWriter writer, StructureWaterRules.Carve water, int x, int z) {
            int index = footprint.indexAt(x, z);
            long away = footprint.distanceSquaredAt(index);
            double reach = (double) margin * margin;
            if (away < 0L || away > reach) {
                return;
            }
            double sideways = reach == 0D ? 0D : away / reach;
            double frequency = terrain.resolvedErosionFrequency();
            double strength = terrain.resolvedErosionStrength();
            int head = Math.max(0, terrain.getCeilingPadding());
            int floorCut = Math.max(0, terrain.getFloorPadding());
            int sourceMinY = footprint.sourceMinYAt(index);
            int sourceMaxY = footprint.sourceMaxYAt(index);
            double upReach = roll == null ? Math.max(1D, head) : StructureCarveEnvelope.erodedUpReach(roll, frequency, strength, x, z, head);
            double downReach = Math.max(1D, floorCut);
            int offset = engine.getMinHeight();
            int maxY = Math.min(highest(engine), sourceMaxY + (roll == null ? head : (int) Math.ceil(upReach)));
            for (int y = Math.max(lowest(engine), sourceMinY - floorCut); y <= maxY; y++) {
                if (water.keeps(x, y - offset, z)) {
                    continue;
                }
                double upwards = StructureCarveEnvelope.normalizedVerticalDistance(y, sourceMinY, sourceMaxY, upReach, downReach);
                double distance = sideways + upwards * upwards;
                if (distance <= 0D || distance <= 1D && (blob == null || StructureCarveEnvelope.shouldCarveOverboreCell(terrain.resolvedShape(), distance,
                        blob.fitDouble(0D, 1D, x * frequency, y * frequency, z * frequency), strength))) {
                    writer.setForcedCarve(x, y - offset, z, OPEN);
                }
            }
        }
    }
}
