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

import art.arcane.iris.generation.cave.CaveTunnel;
import art.arcane.iris.generation.cave.CaveTunnelCoverage;
import art.arcane.iris.generation.cave.CaveValue;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;

import java.util.stream.IntStream;

/**
 * Tunnels: the lines along which two of three fields are both zero. Each field is zero on winding sheets through the
 * rock and two sheets meet in a line, which never ends on its own, so tunnels are long. Every line runs inside two
 * sheets and sooner or later crosses the third, and there all three lines meet: that is a junction, and it is what
 * joins the tunnels into one network.
 *
 * <p>A tunnel is every block within its radius of a line. The distance is worked out in blocks from how steeply the
 * fields change in the cell, so a tunnel keeps the width the pack asks for wherever the noise is steep or shallow.
 * An oval tunnel measures the distance with the vertical axis stretched by its width over its height, which keeps its
 * width and gives it its height. The fields are read at warped places, which makes a tunnel's path bend without ever
 * breaking it.
 */
final class TunnelShape extends LatticeShape {
    private static final int SHEETS = TunnelCell.SHEETS;
    private static final int NOT_READ = -1;
    private static final int[] NO_FIELDS = new int[0];
    /** Without a warp, a path shifts by this share of the horizontal spacing, and changes direction this many times per spacing. */
    private static final double DEFAULT_WARP_SHARE_OF_SPACING = 0.06D;
    private static final double DEFAULT_WARPS_PER_SPACING = 3D;
    private static final double SMALLEST_DEFAULT_WARP_SPACING_BLOCKS = 16D;
    /** Without a coverage style, the areas with tunnels are this many horizontal spacings across. */
    private static final double DEFAULT_PRESENCE_SPACINGS = 3D;
    /**
     * Field value over which tunnels widen from nothing to full size at the edge of an area that has them, at a
     * softness of 1. A softness of 0 still keeps the least edge, so the share never divides by zero.
     */
    private static final double SOFTEST_PRESENCE_EDGE = 0.5D;
    private static final double LEAST_PRESENCE_EDGE = 0.005D;
    /** Where the share of an area's tunnels is worked out at the lattice points, a block divides by nothing and subtracts nothing. */
    private static final double PRESENCE_WORKED_OUT_AT_POINTS = 0D;
    private static final double EDGE_WORKED_OUT_AT_POINTS = 1D;
    /** End tapers here unless the recipe explicitly asks for a narrower passage. */
    private static final double NARROWEST_RADIUS_BLOCKS = 1D;
    /**
     * Where a field is nearly flat, a small value says little about how far its sheet is, and the tunnel would swell
     * into a blob. A field counts as changing at least this share of its typical slope.
     */
    private static final double LEAST_SLOPE_SHARE = 0.45D;

    private final TunnelProgram program;
    private final Field3[] sheets = new Field3[SHEETS];
    private final Field3 warpX;
    private final Field3 warpY;
    private final Field3 warpZ;
    private final double warpBlocks;
    private final ValueField verticalWarp;
    private final Field3 width;
    private final double narrowRadius;
    private final double wideRadius;
    private final TunnelHeight heightKind;
    private final boolean oval;
    private final double lowRadius;
    private final double tallRadius;
    private final ValueField height;
    private final Field3 presence;
    private final FieldStats presenceStats;
    private final ValueField presenceShare;
    private final ValueField presenceSoftness;
    private final boolean presenceWorkedOutAtPoints;
    private final double presenceThreshold;
    private final double presenceEdge;
    private final int widthField;
    private final int heightField;
    private final int presenceField;
    private final int[] gateFields;
    private final int[] bodyFields = {0, 1, 2};
    private final int[] detailFields;
    private final int fieldCount;
    private final double leastSteepness;
    private final double narrowestRadius;
    private final double narrowestHeightRadius;

    /** How tall a tunnel is against how wide. */
    private enum TunnelHeight {
        /** As tall as it is wide. */
        ROUND,
        /** Between its low and tall height, as far as it is between its narrow and wide width. */
        FOLLOWS_WIDTH,
        /** The height its own noise picks. */
        OWN_NOISE
    }

    TunnelShape(CaveNoise noise, CaveTunnel tunnel) {
        double spacing = tunnel.spacing().horizontal();
        double verticalSpacing = tunnel.spacing().vertical();
        double valueChangeBlocks = spacing * CaveTunnel.VALUE_CHANGE_SPACINGS;
        for (int sheet = 0; sheet < SHEETS; sheet++) {
            sheets[sheet] = noise.smooth(spacing, verticalSpacing);
        }
        this.verticalWarp = ValueField.inBlocks(tunnel.verticalWarp(), noise, "tunnel.verticalWarp", valueChangeBlocks);
        IrisGeneratorStyle warp = tunnel.warp().orElse(null);
        if (warp == null) {
            double warpSpacing = Math.max(SMALLEST_DEFAULT_WARP_SPACING_BLOCKS, spacing / DEFAULT_WARPS_PER_SPACING);
            this.warpX = noise.smooth(warpSpacing, warpSpacing);
            this.warpY = noise.smooth(warpSpacing, warpSpacing);
            this.warpZ = noise.smooth(warpSpacing, warpSpacing);
            this.warpBlocks = spacing * DEFAULT_WARP_SHARE_OF_SPACING;
        } else {
            this.warpX = noise.inBlocks(warp);
            this.warpY = noise.inBlocks(warp);
            this.warpZ = noise.inBlocks(warp);
            this.warpBlocks = warp.isFlat() ? 0D : warp.getMultiplier() / 2D;
        }
        CaveValue widthValue = tunnel.width();
        double widthChangeBlocks = spacing * CaveTunnel.WIDTH_CHANGE_SPACINGS;
        this.width = widthValue.style().map(noise::inBlocks).orElseGet(() -> noise.smooth(widthChangeBlocks, widthChangeBlocks));
        this.narrowRadius = widthValue.lowest() / 2D;
        this.wideRadius = widthValue.highest() / 2D;
        CaveValue heightValue = tunnel.height().orElse(null);
        this.heightKind = heightKindOf(heightValue);
        this.oval = heightKind != TunnelHeight.ROUND;
        this.lowRadius = heightValue == null ? 0D : heightValue.lowest() / 2D;
        this.tallRadius = heightValue == null ? 0D : heightValue.highest() / 2D;
        this.height = heightKind == TunnelHeight.OWN_NOISE
                ? ValueField.inBlocks(heightValue, noise, "tunnel.height", widthChangeBlocks)
                : null;
        this.narrowestRadius = Math.min(narrowRadius, NARROWEST_RADIUS_BLOCKS);
        this.narrowestHeightRadius = Math.min(lowRadius, NARROWEST_RADIUS_BLOCKS);
        double leastSlope = CaveNoise.typicalSlope(spacing) * LEAST_SLOPE_SHARE;
        this.leastSteepness = leastSlope * leastSlope;
        CaveTunnelCoverage coverage = tunnel.coverage();
        this.presenceShare = ValueField.inBlocks(coverage.share(), noise, "tunnel.coverage.share", valueChangeBlocks);
        this.presenceSoftness = ValueField.inBlocks(coverage.softness(), noise, "tunnel.coverage.softness", valueChangeBlocks);
        this.presenceWorkedOutAtPoints = presenceShare.varies() || presenceSoftness.varies();
        boolean heightReadsTheWidthNoise = heightKind == TunnelHeight.FOLLOWS_WIDTH && heightValue.varies();
        boolean readsWidth = widthValue.varies() || heightReadsTheWidthNoise;
        this.widthField = readsWidth ? SHEETS : NOT_READ;
        int nextField = readsWidth ? SHEETS + 1 : SHEETS;
        this.heightField = height == null ? NOT_READ : nextField++;
        this.detailFields = IntStream.of(widthField, heightField).filter(field -> field != NOT_READ).toArray();
        if (presenceShare.lowest() >= 1D) {
            this.presence = null;
            this.presenceStats = null;
            this.presenceThreshold = Double.NEGATIVE_INFINITY;
            this.presenceEdge = EDGE_WORKED_OUT_AT_POINTS;
            this.presenceField = NOT_READ;
            this.gateFields = NO_FIELDS;
            this.fieldCount = nextField;
            this.program = compile();
            return;
        }
        double presenceSpacing = spacing * DEFAULT_PRESENCE_SPACINGS;
        IrisGeneratorStyle presenceStyle = coverage.style().orElse(null);
        this.presence = presenceStyle == null ? noise.smooth(presenceSpacing, presenceSpacing) : noise.inBlocks(presenceStyle);
        double presenceFeatureBlocks = presenceStyle == null ? presenceSpacing : CaveNoise.featureBlocks(presence, presenceStyle);
        this.presenceStats = FieldStats.measure(presence, presenceFeatureBlocks);
        this.presenceThreshold = presenceWorkedOutAtPoints ? PRESENCE_WORKED_OUT_AT_POINTS : presenceStats.valueAboveShare(presenceShare.min());
        this.presenceEdge = presenceWorkedOutAtPoints ? EDGE_WORKED_OUT_AT_POINTS : presenceEdgeOf(presenceSoftness.min());
        this.presenceField = nextField++;
        this.gateFields = new int[]{presenceField};
        this.fieldCount = nextField;
        this.program = compile();
    }

    private TunnelProgram compile() {
        if (verticalWarp.varies() || presenceWorkedOutAtPoints) {
            return null;
        }
        Field3[] fields = {sheets[0], sheets[1], sheets[2], warpX, warpY, warpZ,
                presence, widthField == NOT_READ ? null : width, height == null ? null : height.field()};
        double[] settings = {warpBlocks, verticalWarp.min(), leastSteepness, presenceThreshold, presenceEdge,
                narrowRadius, wideRadius, narrowestRadius, lowRadius, tallRadius, narrowestHeightRadius,
                oval ? 1 : 0, height == null ? 0 : height.min(), height == null ? 0 : height.max()};
        return TunnelProgram.compile(this, fields, settings);
    }

    @Override
    protected TunnelProgram tunnelProgram() {
        return program;
    }

    private static TunnelHeight heightKindOf(CaveValue height) {
        if (height == null) {
            return TunnelHeight.ROUND;
        }
        return height.varies() && height.style().isPresent() ? TunnelHeight.OWN_NOISE : TunnelHeight.FOLLOWS_WIDTH;
    }

    private static double presenceEdgeOf(double softness) {
        return Math.max(LEAST_PRESENCE_EDGE, softness * SOFTEST_PRESENCE_EDGE);
    }

    @Override
    protected int fieldCount() {
        return fieldCount;
    }

    /** Outside the areas with tunnels a cell is ruled out before its sheets and warps are read, and off the tunnels before its width is. */
    @Override
    protected int[] fieldsOf(Stage stage) {
        return switch (stage) {
            case GATE -> gateFields;
            case BODY -> bodyFields;
            case DETAIL -> detailFields;
        };
    }

    @Override
    protected void readFields(Stage stage, int x, int y, int z, double[] values) {
        switch (stage) {
            case GATE -> values[presenceField] = presenceAt(x, y, z);
            case BODY -> readSheets(x, y, z, values);
            case DETAIL -> {
                if (widthField != NOT_READ) {
                    values[widthField] = width.at(x, y, z);
                }
                if (heightField != NOT_READ) {
                    values[heightField] = height.at(x, y, z);
                }
            }
        }
    }

    @Override
    protected boolean gateAllows(Pass pass) {
        return presence == null || pass.cell(presenceField).highest() > presenceThreshold;
    }

    /**
     * The presence field, or where share or softness vary, how far into an area with tunnels the point lies in
     * edges: the threshold and edge are only known point by point then.
     */
    private double presenceAt(int x, int y, int z) {
        double value = presence.at(x, y, z);
        if (!presenceWorkedOutAtPoints) {
            return value;
        }
        double threshold = presenceStats.valueAboveShare(presenceShare.at(x, y, z));
        return (value - threshold) / presenceEdgeOf(presenceSoftness.at(x, y, z));
    }

    private void readSheets(int x, int y, int z, double[] values) {
        if (warpBlocks == 0D) {
            for (int sheet = 0; sheet < SHEETS; sheet++) {
                values[sheet] = sheets[sheet].at(x, y, z);
            }
            return;
        }
        double warpedX = x + (warpX.at(x, y, z) * warpBlocks);
        double warpedY = y + (warpY.at(x, y, z) * warpBlocks * verticalWarp.at(x, y, z));
        double warpedZ = z + (warpZ.at(x, y, z) * warpBlocks);
        for (int sheet = 0; sheet < SHEETS; sheet++) {
            values[sheet] = sheets[sheet].at(warpedX, warpedY, warpedZ);
        }
    }

    /** A tunnel lies within its radius of two sheets at once, so a block too far from two of the three is rock. */
    @Override
    protected long blocksWithin(Pass pass) {
        return pass.tunnel().load(pass.cell(0), pass.cell(1), pass.cell(2), wideRadius, oval ? tallRadius : wideRadius, leastSteepness);
    }

    @Override
    protected void carveCell(Pass pass, long blocks, CaveLimits limits, CarveSink sink) {
        TunnelCell tunnel = pass.tunnel();
        double[] widths = widthField == NOT_READ ? null : pass.cell(widthField).atBlocks();
        double[] heights = heightField == NOT_READ ? null : pass.cell(heightField).atBlocks();
        double[] presences = isDeepInArea(pass) ? null : pass.cell(presenceField).atBlocks();
        boolean free = pass.isFree(limits);
        for (long left = blocks; left != 0L; left &= left - 1L) {
            int block = Long.numberOfTrailingZeros(left);
            int column = pass.columnOf(block);
            int y = pass.heightOf(block);
            double openness = free ? 1D : openness(limits, column, y);
            if (openness <= 0D) {
                continue;
            }
            double widthShare = widths == null ? 0D : ValueField.shareAt(widths[block]);
            double sizeShare = presences == null ? 1D : clampToShare((presences[block] - presenceThreshold) / presenceEdge);
            double radius = ((narrowRadius + ((wideRadius - narrowRadius) * widthShare)) * sizeShare) * openness;
            if (radius < narrowestRadius) {
                continue;
            }
            double heightRadius = radius;
            if (oval) {
                double fullHeightRadius = heights == null ? lowRadius + ((tallRadius - lowRadius) * widthShare) : heights[block] / 2D;
                heightRadius = (fullHeightRadius * sizeShare) * openness;
                if (heightRadius < narrowestHeightRadius) {
                    continue;
                }
            }
            if (tunnel.isInside(block, radius, heightRadius)) {
                sink.carve(column >> 4, y, column & 15);
            }
        }
    }

    private static double openness(CaveLimits limits, int column, int y) {
        double openness = limits.openness(column, y);
        return openness <= 0D ? 0D : openness * limits.shareLeftByWater(column, y);
    }

    /** Whether tunnels have their full size all over the loaded cell, however near the edge of an area with tunnels it lies. */
    private boolean isDeepInArea(Pass pass) {
        return presence == null || (pass.cell(presenceField).lowest() - presenceThreshold) / presenceEdge >= 1D;
    }

    private static double clampToShare(double value) {
        return Math.max(0D, Math.min(1D, value));
    }
}
