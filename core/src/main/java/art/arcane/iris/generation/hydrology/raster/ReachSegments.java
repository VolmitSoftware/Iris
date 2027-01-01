package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.BankTiles;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.hydrology.water.Reach;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

import java.util.Arrays;

final class ReachSegments {
    private static final int RUN = 16;
    // A 16 by 16 tile amortizes device dispatch only for dense banks.
    private static final int MIN_TILE_SEGMENTS = System.getProperty("os.name", "").startsWith("Mac") ? 1024 : 384;
    /** A stretch is 32 segments; reach points lie about a block apart. */
    private static final int STRETCH_SHIFT = 5;
    private static final int COVER_SHIFT = ChannelTiles.SHIFT;
    private static final float COVER_MARGIN = 1f;
    /** Far above the rounding of a measured distance. */
    private static final double ROUNDING = 1E-6D;

    private final int initial;
    private Reach[] reaches;
    private int[] segments;
    private float[] startX;
    private float[] startZ;
    private float[] minX;
    private float[] minZ;
    private float[] maxX;
    private float[] maxZ;
    /** Segment deltas and squared lengths, kept in double precision for projection parity. */
    private double[] deltaX;
    private double[] deltaZ;
    private double[] lengthSquared;
    private float[] startWidth;
    private float[] widthDelta;
    /** The larger of the two half-widths. */
    private float[] widths;
    private float[] startWet;
    private float[] wetDelta;
    private float[] radius;
    /** The square of a distance at which a segment covers a column with water wherever its nearest point lies. */
    private double[] surelyWet;
    private int[] bands;
    private boolean[] contours;
    private boolean[] valleys;
    private int[] reachNumbers;
    private int[] stretchNumbers;
    private int reachCount;
    private int stretchCount;
    private int size;
    private int[] runEnds;
    private float[] runBoxes;
    private float[] runRadius;
    private float[] runWidths;
    private int[] runBands;
    /** Runs of one group compete for the same entry of the cursor: a stretch of a valley, else the whole reach. */
    private int[] runGroups;
    private int runs;
    /** The segment of each group that was nearest to the last column. */
    private int[] groupNearest;
    /** The segment of each reach that was nearest to the last wet column. */
    private int[] waterNearest;
    /** The distance from the line of each reach past which it covers no column with water. */
    private double[] waterReach;
    /** A little more than the length of the longest segment of each reach. */
    private double[] longest;
    private boolean sealed;
    private boolean covered;
    private int coverX;
    private int coverZ;
    private int coverWidth;
    private int coverDepth;
    private int[] coverStarts;
    private int[] coverEntries;
    private int[] channelChoices;
    private ChannelTiles.Tile[] shared;
    private ChannelTiles channels;
    private ReachGeometry.Lookup brinks;
    private WaterLevels.Water river;
    private int channelWords = 1;
    // A projected mask accounts for every kind of contender. Older devices
    // may supply only coarse distance bounds, which still need scanBanks.
    private int[] projected;
    private final boolean spreading;
    private boolean contoured;

    ReachSegments(int capacity) {
        this(capacity, false);
    }

    /** Segments whose water may spread past the half-width: with {@code spreading} a contour tier offers water up to its widest spread. */
    ReachSegments(int capacity, boolean spreading) {
        this.spreading = spreading;
        this.initial = Math.max(1, capacity);
    }

    // Collect only the reach and segment number while filtering. The geometry tables
    // are much larger and need one slot per selected segment when the first query arrives.
    private void prepareGeometry() {
        runEnds = new int[8];
        runBoxes = new float[32];
        runRadius = new float[8];
        runWidths = new float[8];
        runBands = new int[8];
        runGroups = new int[8];
        startX = new float[size];
        startZ = new float[size];
        minX = new float[size];
        minZ = new float[size];
        maxX = new float[size];
        maxZ = new float[size];
        deltaX = new double[size];
        deltaZ = new double[size];
        lengthSquared = new double[size];
        startWidth = new float[size];
        widthDelta = new float[size];
        widths = new float[size];
        startWet = new float[size];
        wetDelta = new float[size];
        radius = new float[size];
        surelyWet = new double[size];
        bands = new int[size];
        contours = new boolean[size];
        valleys = new boolean[size];
        reachNumbers = new int[size];
        stretchNumbers = new int[size];
        for (int index = 0; index < size; index++) {
            project(index, reaches[index], segments[index]);
        }
    }

    void addAll(Reach reach) {
        for (int segment = 0; segment + 1 < reach.xs().length; segment++) {
            add(reach, segment);
        }
    }

    boolean hasOnlyLevel(int head, int seaLevel) {
        for (int index = 0; index < size; index++) {
            int[] grade = reaches[index].grade();
            int stepHeight = reaches[index].tier().stepHeight();
            int start = grade[segments[index]];
            int end = grade[segments[index] + 1];
            if (WaterHeads.snap(start, seaLevel, stepHeight) != head || WaterHeads.snap(end, seaLevel, stepHeight) != head) {
                return false;
            }
        }
        return true;
    }

    void addNear(Reach reach, float minX, float minZ, float maxX, float maxZ, float outward) {
        float[] xs = reach.xs();
        float[] zs = reach.zs();
        float[] halfWidth = reach.halfWidth();
        for (int segment = 0; segment + 1 < xs.length; segment++) {
            float widest = Math.max(halfWidth[segment], halfWidth[segment + 1]);
            float grown = widest + Math.max(reach.tier().bankReach(widest), outward);
            if (Math.min(xs[segment], xs[segment + 1]) - grown <= maxX && Math.max(xs[segment], xs[segment + 1]) + grown >= minX
                    && Math.min(zs[segment], zs[segment + 1]) - grown <= maxZ && Math.max(zs[segment], zs[segment + 1]) + grown >= minZ) {
                add(reach, segment);
            }
        }
    }

    boolean isEmpty() {
        return size == 0;
    }

    void coverChannels(int minX, int minZ, int maxX, int maxZ) {
        covered = true;
        channelChoices = null;
        coverX = minX;
        coverZ = minZ;
        coverWidth = ((maxX - minX) >> COVER_SHIFT) + 1;
        coverDepth = ((maxZ - minZ) >> COVER_SHIFT) + 1;
        sealed = false;
    }

    BankTiles.Request beginBanks(int x, int z) {
        if (!contoured || size < 96 || size > 2048) return null;
        BankTiles tiles = GridCompute.bankTiles();
        if (tiles == null) return null;
        if (!sealed) seal();
        float[] data = new float[9 * size];
        packSegments(data, 0, x, z, false);
        return tiles.submit(runEnds, runs, data);
    }

    int[] finishBanks(BankTiles.Request request) {
        projected = request.finish();
        return projected;
    }

    int[] chunkBanks(int x, int z, int side) {
        if (size < MIN_TILE_SEGMENTS && !GridCompute.canProjectRivers((long) side * side * size)) return null;
        return bankMasks(x, z, side, 1, null, 0, side * side);
    }

    /**
     * A run has at most 16 adjacent segments competing for the same reach and stretch. A device
     * can rule out segments by distance bounds for the entire survey before the first query.
     * All exact projections, tie breaks, shoreline ownership and blending stay on the CPU.
     */
    int[] bankMasks(int x, int z, int width, int spacing, int[] distances, int radiusSquared, int samples) {
        boolean projection = contoured && GridCompute.canProjectRivers((long) samples * size);
        if (!contoured || !projection && !GridCompute.canSurveyBanks((long) samples * size)) {
            return null;
        }
        if (!sealed) {
            seal();
        }
        long words = 2L * samples + (projection ? 2L : 8L) * runs + 9L * size;
        if (!GridCompute.fitsSurvey(words, (long) samples * runs)) {
            return null;
        }
        float[] data = new float[(int) words];
        int at = 0;
        int cells = distances == null ? samples : distances.length;
        for (int i = 0; i < cells; i++) {
            if (distances == null || distances[i] > 0 && distances[i] <= radiusSquared) {
                data[at++] = (i % width) * spacing;
                data[at++] = (i / width) * spacing;
            }
        }
        int first = 0;
        for (int run = 0; run < runs; run++) {
            data[at++] = first;
            data[at++] = runEnds[run];
            if (projection) {
                first = runEnds[run];
                continue;
            }
            data[at++] = runRadius[run];
            data[at++] = runBands[run];
            for (int side = 0; side < 4; side++) {
                data[at++] = (float) ((double) runBoxes[4 * run + side] - ((side & 1) == 0 ? x : z));
            }
            first = runEnds[run];
        }
        if (projection) {
            packSegments(data, at, x, z, false);
            projected = GridCompute.projectRivers(false, samples, runs, data, samples * runs);
            return projected;
        }
        for (int i = 0; i < size; i++) {
            // Read the original endpoints for the device. Adding a rounded delta can lose a bit.
            Reach reach = reaches[i];
            int end = segments[i] + 1;
            float endWidth = reach.halfWidth()[end];
            // Subtract in double first so an odd origin far from the world centre stays exact.
            data[at++] = (float) ((double) startX[i] - x);
            data[at++] = (float) ((double) startZ[i] - z);
            data[at++] = (float) ((double) reach.xs()[end] - x);
            data[at++] = (float) ((double) reach.zs()[end] - z);
            data[at++] = Math.min(startWet[i], wetReach(reach, endWidth));
            data[at++] = radius[i];
            data[at++] = Math.min(startWidth[i], endWidth);
            data[at++] = widths[i];
            data[at++] = bands[i];
        }
        return GridCompute.surveyBanks(data, samples, runs, ChunkWaterRaster.MAX_SHORE_DISTANCE);
    }

    void nearest(double x, double z, Scope scope, ReachCursor cursor) {
        nearest(x, z, scope, cursor, null, 0);
    }

    void nearest(double x, double z, Scope scope, ReachCursor cursor, int[] masks, int row) {
        if (!sealed) {
            seal();
        }
        if (scope == Scope.WATERS) {
            waters(x, z, cursor);
            return;
        }
        int channelHint = cursor.channel.index;
        int bankHint = cursor.bank.index;
        int edgeHint = cursor.edge.index;
        cursor.reset(reachCount, stretchCount);
        if (bankHint == channelHint) {
            bankHint = -1;
        }
        if (edgeHint == channelHint || edgeHint == bankHint) {
            edgeHint = -1;
        }
        boolean unbounded = scope == Scope.NEAREST;
        hint(channelHint, x, z, unbounded, cursor);
        hint(bankHint, x, z, unbounded, cursor);
        hint(edgeHint, x, z, unbounded, cursor);
        int cell = scope == Scope.CHANNEL ? coveredCell(x, z) : -1;
        if (cell >= 0) {
            for (int entry = coverStarts[cell]; entry < coverStarts[cell + 1]; entry++) {
                int index = coverEntries[entry];
                if (index != channelHint && index != bankHint && index != edgeHint && !beyondSegment(index, x, z, scope, cursor)) {
                    evaluate(index, x, z, false, cursor);
                }
            }
        } else if (contoured && scope == Scope.SHORE) {
            if (masks != null && masks == projected) {
                // All competing categories are reduced per stretch on the GPU.
                int first = 0;
                for (int run = 0; run < runs; run++) {
                    int candidates = masks[row * runs + run];
                    for (; candidates != 0; candidates &= candidates - 1) {
                        evaluate(first + Integer.numberOfTrailingZeros(candidates), x, z, false, cursor);
                    }
                    first = runEnds[run];
                }
            } else {
                scanBanks(x, z, cursor, masks, row * runs, channelHint, bankHint, edgeHint);
            }
        } else {
            int first = 0;
            for (int run = 0; run < runs; run++) {
                int end = runEnds[run];
                if (beyondRun(run, x, z, limit(runRadius[run], runBands[run], scope, cursor))) {
                    first = end;
                    continue;
                }
                for (int index = first; index < end; index++) {
                    if (!beyondSegment(index, x, z, scope, cursor) && index != channelHint && index != bankHint && index != edgeHint) {
                        evaluate(index, x, z, unbounded, cursor);
                    }
                }
                first = end;
            }
        }
        cursor.resolveChannel();
    }

    private void packSegments(float[] data, int at, int x, int z, boolean halo) {
        for (int i = 0; i < size; i++) {
            data[at++] = (float) ((double) startX[i] - x);
            data[at++] = (float) ((double) startZ[i] - z);
            data[at++] = (float) deltaX[i];
            data[at++] = (float) deltaZ[i];
            data[at++] = startWet[i];
            data[at++] = wetDelta[i];
            data[at++] = startWidth[i];
            data[at++] = widthDelta[i];
            data[at++] = halo ? reachNumbers[i] : bands[i];
        }
    }

    /** Returns whether a device surveyed the halo. Only changing water levels need all 88 by 88 columns. */
    boolean prepareChannels() {
        if (!sealed) {
            seal();
        }
        if (coverEntries == null || size > 1023) return false;
        if (GridCompute.canProjectChannels(16L * coverEntries.length)) {
            int offset = coverStarts.length + coverEntries.length;
            int count = 16 * coverWidth * coverDepth;
            if (GridCompute.fitsSurvey(offset + 9L * size, count)) {
                float[] data = new float[offset + 9 * size];
                for (int i = 0; i < coverStarts.length; i++) data[i] = coverStarts.length + coverStarts[i];
                int at = coverStarts.length;
                for (int entry : coverEntries) data[at++] = entry;
                packSegments(data, at, coverX, coverZ, true);
                channelChoices = GridCompute.projectRivers(true, coverWidth, offset, data, count);
                if (channelChoices != null) {
                    channelWords = GridCompute.CHANNEL_WORDS;
                    return true;
                }
            }
        }
        if (!GridCompute.canSurveyChannels(coverEntries.length)) {
            return false;
        }
        int[] data = new int[8 * size];
        for (int i = 0; i < size; i++) {
            int at = 8 * i;
            data[at] = Float.floatToRawIntBits(startX[i]);
            data[at + 1] = Float.floatToRawIntBits(startZ[i]);
            data[at + 2] = Float.floatToRawIntBits(reaches[i].xs()[segments[i] + 1]);
            data[at + 3] = Float.floatToRawIntBits(reaches[i].zs()[segments[i] + 1]);
            data[at + 4] = Float.floatToRawIntBits(startWet[i]);
            data[at + 5] = Float.floatToRawIntBits(wetDelta[i]);
            data[at + 6] = reachNumbers[i];
            data[at + 7] = segments[i];
        }
        channelWords = 1;
        channelChoices = GridCompute.surveyChannels(coverX, coverZ, coverWidth, coverDepth, coverStarts, coverEntries, data);
        return channelChoices != null;
    }

    void shareChannels(ChannelTiles channels, ReachGeometry.Lookup brinks, WaterLevels.Water river) {
        this.channels = channels;
        this.brinks = brinks;
        this.river = river;
        shared = new ChannelTiles.Tile[coverWidth * coverDepth];
    }

    boolean readChannel(int x, int z, WaterLevels.Column column) {
        if (shared == null) {
            return false;
        }
        int cell = coveredCell(x, z);
        if (cell < 0) {
            return false;
        }
        ChannelTiles.Tile tile = shared[cell];
        if (tile == null) {
            tile = channelTile(cell, x, z);
            shared[cell] = tile;
        }
        return tile != ChannelTiles.LOCAL && tile.read(x, z, column);
    }

    // Only share identical sets of contenders. A confluence or a gap in the segment
    // numbers needs the full local search, as does a course adjusted at a window seam.
    private ChannelTiles.Tile channelTile(int cell, int x, int z) {
        int start = coverStarts[cell];
        int end = coverStarts[cell + 1];
        if (start == end) {
            return ChannelTiles.LOCAL;
        }
        int first = coverEntries[start];
        Reach reach = reaches[first];
        if (!brinks.unlinked(reach)) {
            return ChannelTiles.LOCAL;
        }
        for (int entry = start + 1; entry < end; entry++) {
            int part = coverEntries[entry];
            if (reaches[part] != reach || segments[part] != segments[first] + (entry - start)) {
                return ChannelTiles.LOCAL;
            }
        }
        return channels.tile(x, z, reach, segments[first], end - start, river);
    }

    /** Only the water halo can skip the cursor entirely for dry cells. */
    boolean dry(int x, int z) {
        int cell = coveredCell(x, z);
        return cell >= 0 && (coverStarts[cell] == coverStarts[cell + 1]
                || channelChoices != null && channelChoices[channelWords * ((z - coverZ) * (coverWidth << COVER_SHIFT) + x - coverX)] == 0);
    }

    /** Zero means dry. A negative word requests a full scalar search. */
    private boolean fromSurvey(double x, double z, ReachCursor cursor) {
        if (x != (int) x || z != (int) z) {
            return false;
        }
        int start = channelWords * (((int) z - coverZ) * (coverWidth << COVER_SHIFT) + (int) x - coverX);
        for (int word = 0; word < channelWords; word++) {
            int choices = channelChoices[start + word];
            if (choices < 0) return false;
            if (choices == 0) break;
            for (; choices != 0; choices >>>= 10) {
                int index = (choices & 1023) - 1;
                if (index < 0 || index >= size) return false;
                double t = along(index, x, z);
                double distance = distance(index, t, x, z);
                if (distance <= wet(index, t)) {
                    cursor.waters.offer(reachNumbers[index], reaches[index], segments[index], index, t, distance, x, z);
                } else if (channelWords == 1) {
                    return false;
                }
            }
        }
        return true;
    }

    private void waters(double x, double z, ReachCursor cursor) {
        int cell = coveredCell(x, z);
        if (cell < 0) {
            nearest(x, z, Scope.CHANNEL, cursor);
            return;
        }
        cursor.waters.reset(reachCount);
        if (channelChoices != null) {
            if (fromSurvey(x, z, cursor)) {
                cursor.resolveChannel();
                return;
            }
            cursor.waters.reset(reachCount);
        }
        // Consecutive entries for one reach compete only with each other. Keep their best
        // projection in registers and offer once, in the same reach and segment order.
        int entry = coverStarts[cell];
        int end = coverStarts[cell + 1];
        while (entry < end) {
            int number = reachNumbers[coverEntries[entry]];
            double held = waterDistance(waterNearest[number], x, z) + ROUNDING;
            // A segment that starts past the limit by more than its own length cannot come back inside it.
            double far = squared(Math.min(held, waterReach[number]) + longest[number]);
            int best = -1;
            double nearest = Double.POSITIVE_INFINITY;
            double along = 0D;
            do {
                int index = coverEntries[entry++];
                if (squared(x - startX[index]) + squared(z - startZ[index]) > far
                        || beyond(x, z, minX[index], minZ[index], maxX[index], maxZ[index], Math.min(radius[index], held))) {
                    continue;
                }
                double t = along(index, x, z);
                double distance = distance(index, t, x, z);
                if (distance <= held && distance <= wet(index, t)
                        && (distance < nearest || distance == nearest && best >= 0 && segments[index] < segments[best])) {
                    best = index;
                    nearest = distance;
                    along = t;
                    held = nearest + ROUNDING;
                    far = squared(held + longest[number]);
                }
            } while (entry < end && reachNumbers[coverEntries[entry]] == number);
            if (best >= 0) {
                cursor.waters.offer(number, reaches[best], segments[best], best, along, nearest, x, z);
                waterNearest[number] = cursor.waters.held(number).index;
            }
        }
        cursor.resolveChannel();
    }

    /** How far a segment lies from a column that it surely covers with water, else infinite. */
    private double waterDistance(int index, double x, double z) {
        if (index < 0) {
            return Double.POSITIVE_INFINITY;
        }
        double t = along(index, x, z);
        double distance = distance(index, t, x, z);
        return distance <= wet(index, t) - ROUNDING ? distance : Double.POSITIVE_INFINITY;
    }

    /** The share of a segment that lies before its point nearest to a column. */
    private double along(int index, double x, double z) {
        double ax = startX[index];
        double az = startZ[index];
        double dot = (x - ax) * deltaX[index] + (z - az) * deltaZ[index];
        // Most columns lie past one of the ends, where the share is known without the division.
        if (dot <= 0D) {
            return 0D;
        }
        double length = lengthSquared[index];
        return dot >= length ? 1D : dot / length;
    }

    private double distance(int index, double t, double x, double z) {
        return Math.sqrt(squaredDistance(index, t, x, z));
    }

    private double squaredDistance(int index, double t, double x, double z) {
        double ax = startX[index];
        double az = startZ[index];
        double offsetX = x - (ax + t * deltaX[index]);
        double offsetZ = z - (az + t * deltaZ[index]);
        return offsetX * offsetX + offsetZ * offsetZ;
    }

    private double wet(int index, double t) {
        return startWet[index] + t * wetDelta[index];
    }

    /**
     * Offers every segment that can still change what the cursor holds. A valley takes in hundreds of segments, but a column needs only the
     * nearest of each stretch, and that is close to the one the last column needed. The cursor already holds the three hints.
     */
    private void scanBanks(double x, double z, ReachCursor cursor, int[] masks, int offset, int channelHint, int bankHint, int edgeHint) {
        int group = -1;
        int last = -1;
        int first = 0;
        double shore = Math.min(ChunkWaterRaster.MAX_SHORE_DISTANCE, cursor.edge.distance);
        for (int run = 0; run < runs; run++) {
            int end = runEnds[run];
            if (masks != null && masks[offset + run] == 0) {
                first = end;
                continue;
            }
            // Check the same box against both limits. The second can tighten once
            // the last nearby segment has been offered to the cursor.
            int box = 4 * run;
            double squared = boxDistanceSquared(x, z, runBoxes[box], runBoxes[box + 1], runBoxes[box + 2], runBoxes[box + 3]);
            if (squared <= squared(runRadius[run] + Math.max(runBands[run], shore))) {
                if (group != runGroups[run]) {
                    group = runGroups[run];
                    last = groupNearest[group];
                    if (last >= 0 && last != channelHint && last != bankHint && last != edgeHint && !beyondSegment(last, x, z, Scope.SHORE, cursor)) {
                        evaluate(last, x, z, false, cursor);
                    }
                }
                double useful = useful(run, first, cursor);
                if (squared <= squared(useful)) {
                    int candidates = (1 << (end - first)) - 1;
                    if (masks != null) {
                        candidates &= masks[offset + run];
                    }
                    candidates = without(candidates, channelHint - first);
                    candidates = without(candidates, bankHint - first);
                    candidates = without(candidates, edgeHint - first);
                    candidates = without(candidates, last - first);
                    scan(first, candidates, run, useful, x, z, cursor);
                    ReachCursor.Choice nearest = groupChoice(first, cursor);
                    if (nearest != null) {
                        groupNearest[group] = nearest.index;
                    }
                }
                shore = Math.min(ChunkWaterRaster.MAX_SHORE_DISTANCE, cursor.edge.distance);
            }
            first = end;
        }
    }

    /**
     * Drops a segment that needs no second look. The cursor keeps what it holds when the same place is offered again, and a segment past
     * its limit stays past it, because limits only tighten while a column is searched.
     */
    private static int without(int candidates, int seen) {
        return seen >= 0 && seen < RUN ? candidates & ~(1 << seen) : candidates;
    }

    private void scan(int first, int candidates, int run, double useful, double x, double z, ReachCursor cursor) {
        double furthest = squared(useful);
        for (; candidates != 0; candidates &= candidates - 1) {
            int index = first + Integer.numberOfTrailingZeros(candidates);
            // Reuse the projection for all contenders. Do the division in the same order
            // as the final hit, including at endpoints where two segments meet.
            double t = along(index, x, z);
            double squared = squaredDistance(index, t, x, z);
            if (squared <= furthest && matters(index, run, first, squared, x, z, cursor)) {
                offer(index, x, z, t, Math.sqrt(squared), false, cursor);
                furthest = squared(useful(run, first, cursor));
            }
        }
    }

    /** The distance past which no segment of the run can change the cursor. It is never below the limits that {@link #matters} sets for one segment. */
    private double useful(int run, int first, ReachCursor cursor) {
        double reach = runWidths[run] + runBands[run];
        return Math.max(Math.max(heldWater(run, first, cursor), cursor.edge.distance + runWidths[run]),
                Math.min(reach, Math.max(heldBank(first, cursor), cursor.bank.distance))) + ROUNDING;
    }

    private boolean matters(int index, int run, int first, double squared, double x, double z, ReachCursor cursor) {
        double reach = widths[index] + bands[index];
        double wet = Math.max(Math.max(heldWater(run, first, cursor), cursor.edge.distance + widths[index]),
                Math.min(reach, heldBank(first, cursor))) + ROUNDING;
        double dry = Math.max(wet, Math.min(reach, cursor.bank.distance) + ROUNDING);
        return squared <= squared(dry) && (squared <= squared(wet) || squared >= surelyWet[index])
                && !beyond(x, z, minX[index], minZ[index], maxX[index], maxZ[index],
                Math.min(dry, limit(radius[index], bands[index], Scope.SHORE, cursor)));
    }

    /** The distance past which no segment of the run can be the nearest water of its reach. */
    private double heldWater(int run, int first, ReachCursor cursor) {
        ReachCursor.Choice water = cursor.waters.held(reachNumbers[first]);
        return water == null ? runRadius[run] : water.distance;
    }

    /** The distance past which no segment beside the first can be the nearest bank of its reach or stretch. */
    private double heldBank(int first, ReachCursor cursor) {
        if (!contours[first]) {
            return 0D;
        }
        double held = distance(cursor.contourBanks.held(reachNumbers[first]));
        return valleys[first] ? Math.max(held, distance(cursor.valleyStretches.held(stretchNumbers[first]))) : held;
    }

    private static double distance(ReachCursor.Choice held) {
        return held == null ? Double.POSITIVE_INFINITY : held.distance;
    }

    private ReachCursor.Choice groupChoice(int first, ReachCursor cursor) {
        return valleys[first] ? cursor.valleyStretches.held(stretchNumbers[first]) : cursor.contourBanks.held(reachNumbers[first]);
    }

    void nearestOther(double x, double z, long excluded, double reach, ReachCursor.Choice out) {
        if (!sealed) {
            seal();
        }
        out.reset();
        double best = Double.POSITIVE_INFINITY;
        for (int index = 0; index < size; index++) {
            if (reaches[index].id() == excluded || beyond(x, z, minX[index], minZ[index], maxX[index], maxZ[index], radius[index] + reach)) {
                continue;
            }
            double ax = startX[index];
            double az = startZ[index];
            double dx = deltaX[index];
            double dz = deltaZ[index];
            double length = lengthSquared[index];
            double t = length == 0D ? 0D : Math.clamp(((x - ax) * dx + (z - az) * dz) / length, 0D, 1D);
            double distance = Math.hypot(x - (ax + t * dx), z - (az + t * dz));
            double edge = distance - (startWidth[index] + t * widthDelta[index]);
            if (edge < best && edge <= reach) {
                best = edge;
                out.reset();
                out.offer(reaches[index], segments[index], index, t, distance, x, z);
            }
        }
    }

    private int coveredCell(double x, double z) {
        if (!sealed || coverStarts == null) {
            return -1;
        }
        int cellX = ((int) Math.floor(x) - coverX) >> COVER_SHIFT;
        int cellZ = ((int) Math.floor(z) - coverZ) >> COVER_SHIFT;
        if (cellX < 0 || cellZ < 0 || cellX >= coverWidth || cellZ >= coverDepth) {
            return -1;
        }
        return cellZ * coverWidth + cellX;
    }

    private boolean beyondSegment(int index, double x, double z, Scope scope, ReachCursor cursor) {
        return beyond(x, z, minX[index], minZ[index], maxX[index], maxZ[index], limit(radius[index], bands[index], scope, cursor));
    }

    private void hint(int index, double x, double z, boolean unbounded, ReachCursor cursor) {
        if (index >= 0 && index < size) {
            evaluate(index, x, z, unbounded, cursor);
        }
    }

    private double limit(double radius, int band, Scope scope, ReachCursor cursor) {
        if (contoured && scope == Scope.SHORE) {
            // Contour banks of several reaches blend, so none may be skipped for a nearer one.
            return radius + Math.max(band, Math.min(ChunkWaterRaster.MAX_SHORE_DISTANCE, cursor.edge.distance));
        }
        if (scope == Scope.CHANNEL || !cursor.waters.isEmpty()) {
            return radius;
        }
        double limit = Math.max(radius, cursor.bank.reach == null ? radius + band : Math.min(radius + band, cursor.bank.distance));
        return switch (scope) {
            case NEAREST -> cursor.bank.reach == null ? Math.max(limit, cursor.nearest.distance) : limit;
            case SHORE -> Math.max(limit, Math.min(ChunkWaterRaster.MAX_SHORE_DISTANCE, cursor.edge.distance) + radius);
            case WATERS, CHANNEL -> limit;
        };
    }

    private boolean beyondRun(int run, double x, double z, double limit) {
        int box = 4 * run;
        return beyond(x, z, runBoxes[box], runBoxes[box + 1], runBoxes[box + 2], runBoxes[box + 3], limit);
    }

    private static boolean beyond(double x, double z, double minX, double minZ, double maxX, double maxZ, double limit) {
        return limit != Double.POSITIVE_INFINITY && boxDistanceSquared(x, z, minX, minZ, maxX, maxZ) > limit * limit;
    }

    private static double squared(double value) {
        return value * value;
    }

    private static double boxDistanceSquared(double x, double z, double minX, double minZ, double maxX, double maxZ) {
        double dx = Math.max(0D, Math.max(minX - x, x - maxX));
        double dz = Math.max(0D, Math.max(minZ - z, z - maxZ));
        return dx * dx + dz * dz;
    }

    private void evaluate(int index, double x, double z, boolean unbounded, ReachCursor cursor) {
        double t = along(index, x, z);
        offer(index, x, z, t, distance(index, t, x, z), unbounded, cursor);
    }

    private void offer(int index, double x, double z, double t, double distance, boolean unbounded, ReachCursor cursor) {
        double width = startWidth[index] + t * widthDelta[index];
        Reach reach = reaches[index];
        int segment = segments[index];
        if (unbounded) {
            cursor.nearest.offer(reach, segment, index, t, distance, x, z);
        }
        if (distance <= wet(index, t)) {
            cursor.waters.offer(reachNumbers[index], reach, segment, index, t, distance, x, z);
        } else if (distance <= width + bands[index]) {
            cursor.bank.offer(reach, segment, index, t, distance, x, z);
        }
        if (contoured && distance <= width + bands[index] && contours[index]) {
            cursor.contourBanks.offer(reachNumbers[index], reach, segment, index, t, distance, x, z);
            if (valleys[index]) {
                cursor.valleyStretches.offer(stretchNumbers[index], reach, segment, index, t, distance, x, z);
            }
        }
        cursor.edge.offer(reach, segment, index, t, distance - width, x, z);
    }

    private void seal() {
        if (size > 0 && (startX == null || startX.length != size)) {
            prepareGeometry();
        }
        shared = null;
        projected = null;
        channelChoices = null;
        runs = 0;
        int groups = 0;
        int start = 0;
        while (start < size) {
            int end = start + 1;
            while (end < size && end - start < RUN && sameStretch(start, end)) {
                end++;
            }
            if (start > 0 && (reaches[start] != reaches[start - 1]
                    || valleys[start] && !sameStretch(start - 1, start))) {
                groups++;
            }
            addRun(start, end, groups);
            start = end;
        }
        groupNearest = new int[groups + 1];
        Arrays.fill(groupNearest, -1);
        number();
        waterNearest = new int[reachCount];
        Arrays.fill(waterNearest, -1);
        if (covered) {
            cover();
            measureWaters();
        }
        sealed = true;
    }

    /** Numbers the reaches and their stretches, so a cursor finds what it holds for them without a search. */
    private void number() {
        if (size == 0) {
            return;
        }
        Object2IntOpenHashMap<Part> numbers = new Object2IntOpenHashMap<>();
        reachCount = 0;
        stretchCount = 0;
        for (int index = 0; index < size; index++) {
            if (index > 0 && sameStretch(index - 1, index)) {
                reachNumbers[index] = reachNumbers[index - 1];
                stretchNumbers[index] = stretchNumbers[index - 1];
                continue;
            }
            long id = reaches[index].id();
            reachNumbers[index] = numbers.computeIfAbsent(new Part(id, -1), key -> reachCount++);
            stretchNumbers[index] = numbers.computeIfAbsent(new Part(id, segments[index] >> STRETCH_SHIFT), key -> stretchCount++);
        }
    }

    private boolean sameStretch(int one, int other) {
        return reaches[one] == reaches[other] && segments[one] >> STRETCH_SHIFT == segments[other] >> STRETCH_SHIFT;
    }

    private void cover() {
        int cells = coverWidth * coverDepth;
        int[] starts = new int[cells + 1];
        if (size == 0) {
            coverStarts = starts;
            coverEntries = new int[0];
            return;
        }
        int[] range = new int[4];
        for (int index = 0; index < size; index++) {
            if (coverRange(index, range)) {
                for (int cellZ = range[1]; cellZ <= range[3]; cellZ++) {
                    for (int cellX = range[0]; cellX <= range[2]; cellX++) {
                        starts[cellZ * coverWidth + cellX + 1]++;
                    }
                }
            }
        }
        for (int cell = 0; cell < cells; cell++) {
            starts[cell + 1] += starts[cell];
        }
        int[] entries = new int[starts[cells]];
        int[] fill = Arrays.copyOf(starts, cells);
        for (int index = 0; index < size; index++) {
            if (coverRange(index, range)) {
                for (int cellZ = range[1]; cellZ <= range[3]; cellZ++) {
                    for (int cellX = range[0]; cellX <= range[2]; cellX++) {
                        entries[fill[cellZ * coverWidth + cellX]++] = index;
                    }
                }
            }
        }
        coverStarts = starts;
        coverEntries = entries;
    }

    private void measureWaters() {
        waterReach = new double[reachCount];
        longest = new double[reachCount];
        for (int index = 0; index < size; index++) {
            int number = reachNumbers[index];
            // The stored delta is rounded, so its sum can end up past the radius.
            waterReach[number] = Math.max(waterReach[number], Math.max(wet(index, 0D), wet(index, 1D)));
            longest[number] = Math.max(longest[number], Math.sqrt(lengthSquared[index]) + ROUNDING);
        }
    }

    private boolean coverRange(int index, int[] range) {
        float reach = radius[index] + COVER_MARGIN;
        range[0] = Math.max(0, coverCell(minX[index] - reach, coverX));
        range[1] = Math.max(0, coverCell(minZ[index] - reach, coverZ));
        range[2] = Math.min(coverWidth - 1, coverCell(maxX[index] + reach, coverX));
        range[3] = Math.min(coverDepth - 1, coverCell(maxZ[index] + reach, coverZ));
        return range[0] <= range[2] && range[1] <= range[3];
    }

    private static int coverCell(float block, int origin) {
        return ((int) Math.floor(block) - origin) >> COVER_SHIFT;
    }

    private void addRun(int start, int end, int group) {
        if (runs == runEnds.length) {
            runEnds = Arrays.copyOf(runEnds, 2 * runs);
            runBoxes = Arrays.copyOf(runBoxes, 8 * runs);
            runRadius = Arrays.copyOf(runRadius, 2 * runs);
            runWidths = Arrays.copyOf(runWidths, 2 * runs);
            runBands = Arrays.copyOf(runBands, 2 * runs);
            runGroups = Arrays.copyOf(runGroups, 2 * runs);
        }
        float lowX = Float.POSITIVE_INFINITY;
        float lowZ = Float.POSITIVE_INFINITY;
        float highX = Float.NEGATIVE_INFINITY;
        float highZ = Float.NEGATIVE_INFINITY;
        float widest = 0f;
        float width = 0f;
        int band = 0;
        for (int index = start; index < end; index++) {
            lowX = Math.min(lowX, minX[index]);
            lowZ = Math.min(lowZ, minZ[index]);
            highX = Math.max(highX, maxX[index]);
            highZ = Math.max(highZ, maxZ[index]);
            widest = Math.max(widest, radius[index]);
            width = Math.max(width, widths[index]);
            band = Math.max(band, bands[index]);
        }
        runBoxes[4 * runs] = lowX;
        runBoxes[4 * runs + 1] = lowZ;
        runBoxes[4 * runs + 2] = highX;
        runBoxes[4 * runs + 3] = highZ;
        runEnds[runs] = end;
        runRadius[runs] = widest;
        runWidths[runs] = width;
        runBands[runs] = band;
        runGroups[runs] = group;
        runs++;
    }

    /** Distance within which a column needs this reach to tell whether it is wet; a contour channel also keeps higher channels off its edge. */
    private float wetReach(Reach reach, float halfWidth) {
        if (!spreading || !reach.tier().form().contoured()) {
            return halfWidth;
        }
        return reach.tier().wetHalfWidth(halfWidth) + ContourBanks.LEVEE_WIDTH;
    }

    private void add(Reach reach, int segment) {
        if (size == 0) {
            reaches = new Reach[initial];
            segments = new int[initial];
        } else if (size == reaches.length) {
            reaches = Arrays.copyOf(reaches, 2 * size);
            segments = Arrays.copyOf(segments, 2 * size);
        }
        reaches[size] = reach;
        segments[size] = segment;
        contoured |= spreading && reach.tier().form().contoured();
        size++;
        sealed = false;
    }

    private void project(int index, Reach reach, int segment) {
        startX[index] = reach.xs()[segment];
        startZ[index] = reach.zs()[segment];
        float endX = reach.xs()[segment + 1];
        float endZ = reach.zs()[segment + 1];
        minX[index] = Math.min(startX[index], endX);
        minZ[index] = Math.min(startZ[index], endZ);
        maxX[index] = Math.max(startX[index], endX);
        maxZ[index] = Math.max(startZ[index], endZ);
        deltaX[index] = (double) endX - startX[index];
        deltaZ[index] = (double) endZ - startZ[index];
        lengthSquared[index] = deltaX[index] * deltaX[index] + deltaZ[index] * deltaZ[index];
        startWidth[index] = reach.halfWidth()[segment];
        float endWidth = reach.halfWidth()[segment + 1];
        widthDelta[index] = endWidth - startWidth[index];
        widths[index] = Math.max(startWidth[index], endWidth);
        startWet[index] = wetReach(reach, startWidth[index]);
        float endWet = wetReach(reach, endWidth);
        wetDelta[index] = endWet - startWet[index];
        radius[index] = Math.max(startWet[index], endWet);
        double narrow = Math.max(0D, Math.min(startWet[index], endWet) - ROUNDING);
        surelyWet[index] = narrow * narrow;
        bands[index] = reach.tier().bankReach(widths[index]);
        contours[index] = reach.tier().form().contoured();
        valleys[index] = reach.tier().form().hasValley();
    }

    private record Part(long reach, int stretch) {
    }

    enum Scope {
        /** The waters that cover the column and nothing else. */
        WATERS,
        CHANNEL,
        SHORE,
        NEAREST
    }
}
