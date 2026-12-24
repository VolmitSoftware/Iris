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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** One road of a town as a line of samples a block apart, from where it starts to where it ends. */
final class TownRoad {
    private static final int SMOOTHINGS = 3;
    private static final int STEEP_REACH = 3;
    private static final int STEEP_RISE = 3;
    private static final int ALONG_REACH = 4;
    /** How far to the side a road may lead per block and still count as running along the blocks. */
    private static final double ASKEW = 0.3D;

    private final IrisTownRoad settings;
    private final boolean leaves;
    private double[] xs;
    private double[] zs;
    private int[] heights;
    private int end;
    private int used = -1;
    private int fade;
    private final List<Shared> shared = new ArrayList<>();
    private TownRoad start;
    private boolean link;

    /** @param leaves whether it leads out of the town, instead of ending at its last building */
    private TownRoad(IrisTownRoad settings, boolean leaves, double[] xs, double[] zs) {
        this.settings = settings;
        this.leaves = leaves;
        this.xs = xs;
        this.zs = zs;
        this.end = xs.length - 1;
    }

    /** A road along some points with its corners rounded off. */
    static TownRoad along(IrisTownRoad settings, boolean leaves, List<double[]> points) {
        List<double[]> line = points;
        for (int pass = 0; pass < SMOOTHINGS; pass++) {
            line = rounded(line);
        }
        double length = 0;
        for (int index = 1; index < line.size(); index++) {
            length += distance(line.get(index - 1), line.get(index));
        }
        int samples = Math.max(1, (int) Math.round(length));
        double[] xs = new double[samples + 1];
        double[] zs = new double[samples + 1];
        double passed = 0;
        int leg = 1;
        for (int sample = 0; sample <= samples; sample++) {
            double at = length * sample / samples;
            while (leg < line.size() - 1 && passed + distance(line.get(leg - 1), line.get(leg)) < at) {
                passed += distance(line.get(leg - 1), line.get(leg));
                leg++;
            }
            double[] from = line.get(leg - 1);
            double[] to = line.get(leg);
            double along = Math.clamp((at - passed) / Math.max(1e-9, distance(from, to)), 0, 1);
            xs[sample] = from[0] + (to[0] - from[0]) * along;
            zs[sample] = from[1] + (to[1] - from[1]) * along;
        }
        return new TownRoad(settings, leaves, xs, zs);
    }

    private static List<double[]> rounded(List<double[]> line) {
        List<double[]> rounded = new ArrayList<>();
        rounded.add(line.getFirst());
        for (int index = 1; index < line.size(); index++) {
            double[] from = line.get(index - 1);
            double[] to = line.get(index);
            rounded.add(new double[]{from[0] * 0.75 + to[0] * 0.25, from[1] * 0.75 + to[1] * 0.25});
            rounded.add(new double[]{from[0] * 0.25 + to[0] * 0.75, from[1] * 0.25 + to[1] * 0.75});
        }
        rounded.add(line.getLast());
        return rounded;
    }

    private static double distance(double[] from, double[] to) {
        return Math.hypot(to[0] - from[0], to[1] - from[1]);
    }

    IrisTownRoad settings() {
        return settings;
    }

    boolean leaves() {
        return leaves;
    }

    int width() {
        return Math.max(1, settings.getWidth());
    }

    int length() {
        return xs.length;
    }

    double x(int sample) {
        return xs[sample];
    }

    double z(int sample) {
        return zs[sample];
    }

    /** The sample nearest to a position. */
    int nearest(double[] position) {
        int nearest = 0;
        for (int sample = 1; sample < xs.length; sample++) {
            if (Math.hypot(xs[sample] - position[0], zs[sample] - position[1]) < Math.hypot(xs[nearest] - position[0], zs[nearest] - position[1])) {
                nearest = sample;
            }
        }
        return nearest;
    }

    /** The direction it runs in at a sample, one block long. */
    double[] heading(int sample) {
        int from = Math.max(0, sample - 2);
        int to = Math.min(xs.length - 1, sample + 2);
        double length = Math.max(1e-9, Math.hypot(xs[to] - xs[from], zs[to] - zs[from]));
        return new double[]{(xs[to] - xs[from]) / length, (zs[to] - zs[from]) / length};
    }

    /** Whether it runs along the blocks here, so that a house stands square to it. */
    boolean runsAlong(int sample) {
        int from = Math.max(0, sample - ALONG_REACH);
        int to = Math.min(xs.length - 1, sample + ALONG_REACH);
        double alongX = Math.abs(xs[to] - xs[from]);
        double alongZ = Math.abs(zs[to] - zs[from]);
        return Math.min(alongX, alongZ) <= ASKEW * Math.max(alongX, alongZ);
    }

    /** Takes another way from one of its samples on. */
    void turnOff(int sample, TownRoad onto) {
        int length = sample + onto.xs.length;
        double[] ledX = Arrays.copyOf(xs, length);
        double[] ledZ = Arrays.copyOf(zs, length);
        int[] led = Arrays.copyOf(heights, length);
        System.arraycopy(onto.xs, 0, ledX, sample, onto.xs.length);
        System.arraycopy(onto.zs, 0, ledZ, sample, onto.zs.length);
        System.arraycopy(onto.heights, 0, led, sample, onto.heights.length);
        this.xs = ledX;
        this.zs = ledZ;
        this.heights = led;
        this.end = length - 1;
    }

    /** Leaves out everything after a sample. */
    void stop(int sample) {
        this.xs = Arrays.copyOf(xs, sample + 1);
        this.zs = Arrays.copyOf(zs, sample + 1);
        this.heights = Arrays.copyOf(heights, sample + 1);
        this.end = Math.min(end, sample);
        this.used = Math.min(used, sample);
        this.link = false;
    }

    void grade(int[] graded) {
        this.heights = graded;
    }

    int height(int sample) {
        return heights[sample];
    }

    /** Whether it climbs or falls so fast here that it needs steps. */
    boolean isSteep(int sample) {
        return Math.abs(heights[Math.min(heights.length - 1, sample + STEEP_REACH)] - heights[Math.max(0, sample - STEEP_REACH)]) >= STEEP_RISE;
    }

    /** Notes that something stands at the sample, so the road has to lead there. */
    void lead(int sample) {
        used = Math.max(used, sample);
    }

    void release() {
        used = -1;
    }

    /** The last sample something stands at; -1 when the road leads nowhere. */
    int used() {
        return used;
    }

    /** The last sample it has to lead to: that, or its very end when it links two roads that are kept. */
    int needed() {
        return link && (used >= 0 || start.used >= 0) ? xs.length - 1 : used;
    }

    /** Notes the road it branches off from, and whether it is a link that leads on to another one. */
    void branch(TownRoad from, boolean links) {
        this.start = from;
        this.link = links;
    }

    /** Forgets the columns it shares, before all roads are laid again. */
    void unshare() {
        shared.clear();
    }

    /** Notes that a column at one of its samples is also on an older road, which is the one that lays it. */
    void share(int sample, TownRoad older, int olderSample) {
        for (Shared other : shared) {
            if (other.road() == older && other.olderSample() >= olderSample) {
                return;
            }
        }
        shared.add(new Shared(sample, older, olderSample));
    }

    /**
     * Ends the road where nothing needs it any more, its last blocks fading into the ground. A lane nothing stands at is
     * dropped; one that is kept keeps the roads it shares columns with. Roads are ended in the reverse order they were laid.
     *
     * @param least the sample a road out of the town reaches at least
     * @param plain how many samples such a road goes on before it fades
     * @param track over how many it then fades
     * @param step  how far the road lies over or under the land at a sample; it ends where that is least
     */
    void end(int least, int plain, int track, IntUnaryOperator step) {
        used = needed();
        int needed = leaves ? Math.max(used, least) : used;
        int furthest = needed < 0 ? -1 : Math.min(needed + (leaves ? plain + track : plain), xs.length - 1);
        end = furthest;
        for (int sample = furthest - 1; sample > needed && step.applyAsInt(end) > 1; sample--) {
            end = step.applyAsInt(sample) < step.applyAsInt(end) ? sample : end;
        }
        fade = Math.min(leaves ? track : plain, end - needed);
        for (Shared column : shared) {
            if (column.sample() <= end - fade) {
                column.road().lead(column.olderSample());
            }
        }
    }

    /** The last sample that is laid. */
    int end() {
        return end;
    }

    /** How much of the road is left at a sample, from 1 to 0 where it has faded out. */
    double strength(int sample) {
        return sample > end ? 0 : fade <= 0 ? 1 : Math.min(1, (double) (end - sample + 1) / (fade + 1));
    }

    private record Shared(int sample, TownRoad road, int olderSample) {
    }
}
