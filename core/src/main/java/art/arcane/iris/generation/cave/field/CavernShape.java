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

import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.CavePillars;
import art.arcane.iris.generation.cave.field.ChunkPillars.Cut;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;

import java.util.stream.IntStream;

/**
 * Caverns: the rooms where one slow field rises above a threshold. Pillars stand where a second field peaks: there the
 * room has to be more open to be carved, so a pillar widens towards floor and ceiling, where the room is least open.
 * The pillar field varies only across X and Z unless the pack lets pillars change with height; then it is read in 3D
 * on the lattice, and a pillar whose field fades out mid-room narrows and breaks off, leaving stubs that flare into
 * floor and ceiling.
 *
 * <p>Where the pack lists forms, the pillars have silhouettes of their own instead, each sized to the floor and ceiling
 * where it stands; see {@link PillarStands}.
 *
 * <p>Terraces level the floors: a block of a step is open only where the room is open all the way down to near the
 * bottom of that step, so the slope inside a step is filled in up to the next one and ceilings stay as they are.
 *
 * <p>A value that varies moves the threshold it sets point by point: the lattice then carries the room field less its
 * threshold, and the pillar thresholds, so blocks interpolate them like any field. A plain number keeps them constant.
 */
final class CavernShape extends LatticeShape {
    private static final int ROOMS = 0;
    private static final int NOT_READ = -1;
    private static final int[] NO_FIELDS = new int[0];
    /** A room is the part of a feature above the threshold, which is narrower than the feature itself. */
    private static final double FEATURE_BLOCKS_PER_ROOM_BLOCK = 1.6D;
    /** Closing a cavern takes a little more than its most open spot, so nothing is left at the very edge of its limits. */
    private static final double CLOSING_MARGIN = 1.1D;
    /** Pillars are two features apart: one peak, one trough. */
    private static final double PILLAR_FEATURES_PER_SPACING = 0.5D;
    private static final double LARGEST_PILLAR_AREA_SHARE = 0.3D;
    private static final double NO_PILLAR = 0D;
    private static final double FULL_PILLAR = 1D;
    /** Pillar strength from which a column carries on through rock another cave opened; the thinner foot around it does not. */
    private static final double BEARING_STRENGTH = 0.25D;
    /** Share of a step's height the natural floor climbs before the step is full; the rest of the step is level ground. */
    private static final double RISER_SHARE = 0.25D;
    /** Where the threshold is worked out at the lattice points, a block subtracts nothing more. */
    private static final double THRESHOLD_WORKED_OUT_AT_POINTS = 0D;

    private final Field3 rooms;
    private final TunnelProgram program;
    private final FieldStats roomStats;
    private final ValueField coverage;
    private final double threshold;
    private final double mostOpen;
    private final int stepHeight;
    private final int stepOffset;
    /** Pillars with silhouettes of their own; null where the pillar noise places them. */
    private final PillarStands stands;
    private final boolean pillarsArePainted;
    private final Field3 pillars;
    private final boolean pillarsChangeWithHeight;
    private final FieldStats pillarStats;
    private final ValueField pillarSpacing;
    private final ValueField pillarThickness;
    private final ValueField pillarFlare;
    private final boolean pillarSizeVaries;
    private final double pillarMiddle;
    private final double pillarFoot;
    private final int mostOpenField;
    private final int pillarField;
    private final int pillarMiddleField;
    private final int pillarFootField;
    private final int[] gateFields;
    private final int[] detailFields;
    private final int fieldCount;

    CavernShape(CaveNoise noise, CaveCavern cavern, PillarStands.Heights heights) {
        double valueChangeBlocks = cavern.size().middle() * CaveCavern.VALUE_CHANGE_SIZES;
        ValueField size = ValueField.inBlocks(cavern.size(), noise, "cavern.size", valueChangeBlocks);
        ValueField height = ValueField.inColumns(cavern.height(), noise, "cavern.height", valueChangeBlocks);
        ValueField roughness = ValueField.inBlocks(cavern.roughness(), noise, "cavern.roughness", valueChangeBlocks);
        this.coverage = ValueField.inBlocks(cavern.coverage(), noise, "cavern.coverage", valueChangeBlocks);
        this.rooms = roomField(noise, cavern, size, height, roughness);
        this.roomStats = FieldStats.measure(rooms, size.middle() * FEATURE_BLOCKS_PER_ROOM_BLOCK);
        this.threshold = coverage.varies() ? THRESHOLD_WORKED_OUT_AT_POINTS : roomStats.valueAboveShare(coverage.min());
        this.mostOpen = Math.max(0D, roomStats.highest() - threshold);
        this.program = coverage.varies() ? null : TunnelProgram.room(this, rooms, threshold);
        this.stepHeight = Math.max(0, cavern.terraces());
        this.stepOffset = stepHeight == 0 ? 0 : (int) Math.floorMod(noise.seedOf("cavern.terraces"), (long) stepHeight);
        int nextField = ROOMS + 1;
        this.mostOpenField = coverage.varies() ? nextField++ : NOT_READ;
        this.gateFields = mostOpenField == NOT_READ ? new int[]{ROOMS} : new int[]{ROOMS, mostOpenField};
        CavePillars settings = cavern.pillars().orElse(null);
        this.pillarsArePainted = settings != null && !settings.biome().isEmpty();
        this.stands = settings == null || settings.forms().isEmpty() ? null
                : new PillarStands(noise, settings, valueChangeBlocks, (x, y, z) -> roomAt(x, y, z, heights), heights);
        if (settings == null || stands != null) {
            this.pillars = null;
            this.pillarsChangeWithHeight = false;
            this.pillarStats = null;
            this.pillarSpacing = null;
            this.pillarThickness = null;
            this.pillarFlare = null;
            this.pillarSizeVaries = false;
            this.pillarMiddle = Double.POSITIVE_INFINITY;
            this.pillarFoot = Double.POSITIVE_INFINITY;
            this.pillarField = NOT_READ;
            this.pillarMiddleField = NOT_READ;
            this.pillarFootField = NOT_READ;
            this.detailFields = NO_FIELDS;
            this.fieldCount = nextField;
            return;
        }
        this.pillarSpacing = ValueField.inColumns(settings.spacing(), noise, "cavern.pillars.spacing", valueChangeBlocks);
        this.pillarThickness = ValueField.inColumns(settings.thickness(), noise, "cavern.pillars.thickness", valueChangeBlocks);
        this.pillarFlare = ValueField.inColumns(settings.flare(), noise, "cavern.pillars.flare", valueChangeBlocks);
        this.pillarSizeVaries = pillarSpacing.varies() || pillarThickness.varies() || pillarFlare.varies();
        this.pillarsChangeWithHeight = settings.vertical().isPresent();
        ValueField vertical = settings.vertical()
                .map(value -> ValueField.inColumns(value, noise, "cavern.pillars.vertical", valueChangeBlocks))
                .orElseGet(() -> ValueField.constant(0D));
        this.pillars = pillarField(noise, settings, pillarSpacing, vertical);
        this.pillarStats = FieldStats.measure(pillars, pillarSpacing.middle() * PILLAR_FEATURES_PER_SPACING);
        this.pillarMiddle = pillarSizeVaries ? Double.NaN : pillarMiddleAt(0D, 0D);
        this.pillarFoot = pillarSizeVaries ? Double.NaN : pillarFootAt(0D, 0D);
        this.pillarField = pillarsChangeWithHeight ? nextField++ : NOT_READ;
        boolean thresholdsAtPoints = pillarsChangeWithHeight && pillarSizeVaries;
        this.pillarMiddleField = thresholdsAtPoints ? nextField++ : NOT_READ;
        this.pillarFootField = thresholdsAtPoints ? nextField++ : NOT_READ;
        this.detailFields = IntStream.of(pillarField, pillarMiddleField, pillarFootField).filter(field -> field != NOT_READ).toArray();
        this.fieldCount = nextField;
    }

    @Override
    protected TunnelProgram tunnelProgram() {
        return program;
    }

    // Compare the room before local limits, terrace continuity or pillars change the result.
    boolean matchesRoom(int x, int y, int z, TunnelProgram.Masks masks) {
        ChunkLattice lattice = ChunkLattice.covering(x, z, y, y + TunnelProgram.BLOCKS - 1);
        double[] values = new double[lattice.pointCount()];
        for (int dy = 0; dy <= lattice.cellsY(); dy++) {
            for (int dx = 0; dx <= 4; dx++) {
                for (int dz = 0; dz <= 4; dz++) {
                    values[lattice.pointIndex(dx, dy, dz)] = rooms.at(x + 4 * dx, y + 4 * dy, z + 4 * dz);
                }
            }
        }
        LatticeCell cell = new LatticeCell();
        for (int dy = 0; dy < lattice.cellsY(); dy++) {
            for (int dx = 0; dx < 4; dx++) {
                for (int dz = 0; dz < 4; dz++) {
                    int index = masks.index((x >> 2) + dx, dy, (z >> 2) + dz);
                    if (!masks.decided(index)) continue;
                    cell.load(values, lattice, dx, dy, dz);
                    if (roomBlocks(cell) != masks.mask(index)) return false;
                }
            }
        }
        return true;
    }

    private static Field3 roomField(CaveNoise noise, CaveCavern cavern, ValueField size, ValueField height, ValueField roughness) {
        IrisGeneratorStyle style = cavern.style().orElse(null);
        return VaryingScale.of(noise, size, height, "cavern.rooms", (fieldNoise, roomSize, roomHeight) -> {
            double span = roomSize * FEATURE_BLOCKS_PER_ROOM_BLOCK;
            double featureHeight = roomHeight * FEATURE_BLOCKS_PER_ROOM_BLOCK;
            return style == null ? fieldNoise.detailed(span, featureHeight, roughness) : fieldNoise.scaledTo(style, span, featureHeight);
        });
    }

    private static Field3 pillarField(CaveNoise noise, CavePillars settings, ValueField spacing, ValueField vertical) {
        IrisGeneratorStyle style = settings.style().orElse(null);
        boolean straight = settings.vertical().isEmpty();
        return VaryingScale.of(noise, spacing, vertical, "cavern.pillars", (fieldNoise, pillarSpacing, verticalBlocks) -> {
            double featureBlocks = pillarSpacing * PILLAR_FEATURES_PER_SPACING;
            if (straight) {
                return style == null ? fieldNoise.columns(featureBlocks) : fieldNoise.columnsScaledTo(style, featureBlocks);
            }
            return style == null ? fieldNoise.smooth(featureBlocks, verticalBlocks) : fieldNoise.scaledTo(style, featureBlocks, verticalBlocks);
        });
    }

    /** How open the room is at a block, read there instead of between the lattice points; above 0 inside a room. */
    private double roomAt(double x, int y, double z, PillarStands.Heights heights) {
        double open = naturalRoomAt(x, y, z, heights);
        double ground = groundUnder(y);
        return open <= 0D || ground >= y ? open : Math.min(open, naturalRoomAt(x, ground, z, heights));
    }

    private double naturalRoomAt(double x, double y, double z, PillarStands.Heights heights) {
        double pointThreshold = coverage.varies() ? roomStats.valueAboveShare(coverage.at(x, y, z)) : threshold;
        double pointMostOpen = Math.max(0D, roomStats.highest() - pointThreshold);
        return rooms.at(x, y, z) - pointThreshold - ((1D - heights.openness(x, (int) Math.floor(y), z)) * pointMostOpen * CLOSING_MARGIN);
    }

    /** The pillar field value above which a column is the middle of a pillar. */
    private double pillarMiddleAt(double x, double z) {
        return pillarStats.valueAboveShare(middleAreaShareAt(x, z));
    }

    /** The pillar field value above which a column is on the foot a pillar widens into towards floor and ceiling. */
    private double pillarFootAt(double x, double z) {
        return pillarStats.valueAboveShare(Math.min(1D, middleAreaShareAt(x, z) * pillarFlare.at(x, z)));
    }

    private double middleAreaShareAt(double x, double z) {
        double radius = pillarThickness.at(x, z) / 2D;
        double spacing = pillarSpacing.at(x, z);
        return Math.min(LARGEST_PILLAR_AREA_SHARE, (Math.PI * radius * radius) / (spacing * spacing));
    }

    @Override
    protected void prepare(Pass pass) {
        if (stands != null) {
            pass.pillars().begin(stands, pass.lattice().originX(), pass.lattice().originZ());
        }
    }

    @Override
    protected int readsBelow() {
        return stepHeight;
    }

    @Override
    protected double groundUnder(int y) {
        if (stepHeight == 0) {
            return y;
        }
        int intoStep = Math.floorMod(y - stepOffset, stepHeight);
        return (y - intoStep) + (intoStep * RISER_SHARE);
    }

    @Override
    protected int fieldCount() {
        return fieldCount;
    }

    /** A cell no room reaches is ruled out before its pillars are read. */
    @Override
    protected int[] fieldsOf(Stage stage) {
        return switch (stage) {
            case GATE -> gateFields;
            case BODY -> NO_FIELDS;
            case DETAIL -> detailFields;
        };
    }

    @Override
    protected void readFields(Stage stage, int x, int y, int z, double[] values) {
        if (stage == Stage.GATE) {
            readRoom(x, y, z, values);
        } else {
            readPillars(x, y, z, values);
        }
    }

    private void readRoom(int x, int y, int z, double[] values) {
        double room = rooms.at(x, y, z);
        if (mostOpenField == NOT_READ) {
            values[ROOMS] = room;
            return;
        }
        double pointThreshold = roomStats.valueAboveShare(coverage.at(x, y, z));
        values[ROOMS] = room - pointThreshold;
        values[mostOpenField] = Math.max(0D, roomStats.highest() - pointThreshold);
    }

    @Override
    protected boolean gateAllows(Pass pass) {
        return pass.cell(ROOMS).highest() > threshold;
    }

    private void readPillars(int x, int y, int z, double[] values) {
        if (pillarField != NOT_READ) {
            values[pillarField] = pillars.at(x, y, z);
        }
        if (pillarMiddleField != NOT_READ) {
            values[pillarMiddleField] = pillarMiddleAt(x, z);
            values[pillarFootField] = pillarFootAt(x, z);
        }
    }

    /** The limits only ever close a room further, so a block at or under the threshold is rock whatever they say. */
    @Override
    protected long blocksWithin(Pass pass) {
        return roomBlocks(pass.cell(ROOMS));
    }

    private long roomBlocks(LatticeCell cell) {
        double[] room = cell.atBlocks();
        long blocks = 0L;
        for (int block = 0; block < LatticeCell.BLOCKS; block++) {
            blocks |= (room[block] > threshold ? 1L : 0L) << block;
        }
        return blocks;
    }

    @Override
    protected void carveCell(Pass pass, long blocks, CaveLimits limits, CarveSink sink) {
        boolean free = pass.isFree(limits);
        boolean hasTerraces = stepHeight > 0;
        double[] room = pass.cell(ROOMS).atBlocks();
        double[] mostOpenAt = mostOpenField == NOT_READ ? null : pass.cell(mostOpenField).atBlocks();
        int groundLoadedFor = Integer.MIN_VALUE;
        boolean hasGround = false;
        for (long left = blocks; left != 0L; left &= left - 1L) {
            int block = Long.numberOfTrailingZeros(left);
            int column = pass.columnOf(block);
            int y = pass.heightOf(block);
            double ownOpenness = free ? 1D : limits.openness(column, y);
            if (ownOpenness <= 0D) {
                continue;
            }
            double openness = free ? 1D : ownOpenness * limits.shareLeftByWater(column, y);
            // A terrace over the water still has to find its ground down here.
            if (openness <= 0D && !hasTerraces) {
                continue;
            }
            double mostOpenHere = mostOpenAt == null ? mostOpen : mostOpenAt[block];
            double open = room[block] - threshold - ((1D - ownOpenness) * mostOpenHere * CLOSING_MARGIN);
            if (hasTerraces && open > 0D) {
                if (y != groundLoadedFor) {
                    groundLoadedFor = y;
                    hasGround = pass.loadGround(this, y, y < limits.lowestY() ? y : groundUnder(y));
                }
                if (!pass.opensDownToGround(column, y)) {
                    continue;
                }
                if (hasGround) {
                    double mostOpenGround = mostOpenAt == null ? mostOpen : pass.ground(mostOpenField, block);
                    open = Math.min(open, pass.ground(ROOMS, block) - threshold
                            - ((1D - pass.groundOpenness(limits, column)) * mostOpenGround * CLOSING_MARGIN));
                }
            }
            // Water caves close the room block by block, so the terraces over the water stay as they are.
            open -= (ownOpenness - openness) * mostOpenHere * CLOSING_MARGIN;
            if (open <= 0D || openness <= 0D || y < limits.lowestY()) {
                continue;
            }
            emitCut(leftByPillars(pass, block, column, y, open, mostOpenHere), sink, column, y);
        }
    }

    private static void emitCut(Cut cut, CarveSink sink, int column, int y) {
        int localX = column >> 4;
        int localZ = column & 15;
        switch (cut) {
            case OPEN -> sink.carve(localX, y, localZ);
            case OPEN_BY_PILLAR -> sink.carveByPillar(localX, y, localZ);
            case PILLAR -> sink.stand(localX, y, localZ, true);
            case PILLAR_FOOT -> sink.stand(localX, y, localZ, false);
        }
    }

    @Override
    protected boolean emitFreeCell(Pass pass, long blocks, CarveSink sink) {
        // Terraces track open columns across layers. Noise pillars also need the
        // exact opening strength. Only independent silhouettes can use the mask directly.
        if (stepHeight != 0 || pillars != null) return false;
        for (long left = blocks; left != 0; left &= left - 1) {
            int block = Long.numberOfTrailingZeros(left);
            int column = pass.columnOf(block);
            int y = pass.heightOf(block);
            emitCut(stands == null ? Cut.OPEN : pass.pillars().cutAt(column, y), sink, column, y);
        }
        return true;
    }

    private Cut leftByPillars(Pass pass, int block, int column, int y, double open, double mostOpenHere) {
        if (stands != null) {
            return pass.pillars().cutAt(column, y);
        }
        if (pillars == null) {
            return Cut.OPEN;
        }
        double strength = pillarsChangeWithHeight
                ? pointPillarStrength(pass, block)
                : columnPillarStrength(pass, column);
        if (open > strength * mostOpenHere) {
            return pillarsArePainted && strength > NO_PILLAR ? Cut.OPEN_BY_PILLAR : Cut.OPEN;
        }
        return strength >= BEARING_STRENGTH ? Cut.PILLAR : Cut.PILLAR_FOOT;
    }

    private double pointPillarStrength(Pass pass, int block) {
        double value = pass.cell(pillarField).atBlocks()[block];
        if (pillarMiddleField == NOT_READ) {
            return pillarStrength(value, pillarMiddle, pillarFoot);
        }
        return pillarStrength(value, pass.cell(pillarMiddleField).atBlocks()[block], pass.cell(pillarFootField).atBlocks()[block]);
    }

    /** {@link #pillarStrength} of a straight pillar, read once per column of the chunk. */
    private double columnPillarStrength(Pass pass, int column) {
        double[] strengths = pass.columnValues();
        double known = strengths[column];
        if (!Double.isNaN(known)) {
            return known;
        }
        double x = pass.lattice().originX() + (column >> 4);
        double z = pass.lattice().originZ() + (column & 15);
        double value = pillars.at(x, 0D, z);
        double strength = pillarSizeVaries
                ? pillarStrength(value, pillarMiddleAt(x, z), pillarFootAt(x, z))
                : pillarStrength(value, pillarMiddle, pillarFoot);
        strengths[column] = strength;
        return strength;
    }

    /** How strongly a pillar field value is a pillar: 0 outside one, 1 in its middle, in between on the foot it widens into. */
    private static double pillarStrength(double value, double middle, double foot) {
        if (value >= middle) {
            return FULL_PILLAR;
        }
        double footWidth = middle - foot;
        if (footWidth <= 0D) {
            return NO_PILLAR;
        }
        double intoPillar = Math.max(0D, Math.min(1D, (value - foot) / footWidth));
        return intoPillar * intoPillar;
    }
}
