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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;

/** The spots a cluster places its copies at. */
abstract class ClusterCopies {
    private static final BlockFace[] FACES = BlockFace.values();

    private final int count;
    private final double radius;

    private ClusterCopies(int count, double radius) {
        this.count = count;
        this.radius = radius;
    }

    static ClusterCopies of(PartCluster cluster, PartSpot spot, PartCanvas canvas, RNG rng) {
        int count = cluster.layout() == ClusterLayout.BAYS ? 0 : Math.min(PackLimits.MAX_PROCEDURAL_COPIES, Math.max(0, (int) Math.round(cluster.count().sample(rng, 0))));
        double radius = cluster.radius() == null ? PartCluster.DEFAULT_RADIUS : Math.max(0, cluster.radius().sample(rng, 0));
        double facing = cluster.facing() == null ? rng.d(0, 360) : cluster.facing().sample(rng, 0);
        return switch (cluster.layout()) {
            case BAYS -> {
                double margin = cluster.margin().sample(rng, 0);
                double spacing = cluster.spacing() == null ? FormRules.BAY_WIDTH : cluster.spacing().sample(rng, 0);
                double run = FormRules.run(radius, margin);
                int bays = FormRules.bays(run, spacing, PackLimits.MAX_PROCEDURAL_COPIES);
                yield new InRows(spot, bays, Math.max(1, bays), 1, FormRules.pitch(run, bays), facing, run / 2);
            }
            case GRID -> grid(cluster, spot, count, radius, facing, rng);
            case SURFACE -> new OverSurface(facesToCover(cluster, spot, canvas, count, radius, rng), radius);
            case RANDOM, RING, LINE, GOLDEN -> new AroundCenter(cluster.layout(), spot, count, radius, facing);
        };
    }

    abstract Placed placed(int index, RNG rng);

    int count() {
        return count;
    }

    double radius() {
        return radius;
    }

    private static ClusterCopies grid(PartCluster cluster, PartSpot spot, int count, double radius, double facing, RNG rng) {
        int rows = cluster.rows() == null ? (int) Math.round(Math.sqrt(count)) : (int) Math.round(cluster.rows().sample(rng, 0));
        rows = Math.max(1, Math.min(Math.max(1, count), rows));
        int columns = Math.max(1, Math.ceilDiv(count, rows));
        double spacing = cluster.spacing() == null ? 2 * radius / Math.max(1, Math.max(rows, columns) - 1) : cluster.spacing().sample(rng, 0);
        double farthest = Math.hypot((rows - 1) / 2.0, (columns - 1) / 2.0) * spacing;
        return new InRows(spot, count, columns, rows, spacing, facing, farthest);
    }

    /** The open faces the copies cover, in the order they are placed. */
    private static List<Covered> facesToCover(PartCluster cluster, PartSpot spot, PartCanvas canvas, int count, double radius, RNG rng) {
        long seed = rng.nextLong();
        double spacing = cluster.spacing() == null ? 0 : cluster.spacing().sample(rng, 0);
        int role = cluster.on() == null || cluster.on().isBlank() ? -1 : canvas.role(cluster.on());
        // Far fewer faces are taken than are open, so they are put in order only as they are asked for.
        Queue<Covered> open = new PriorityQueue<>(Comparator.comparingDouble(Covered::order).thenComparingLong(Covered::key));
        canvas.sample(canvas.cells().size());
        for (Long2ObjectMap.Entry<PartCanvas.Cell> block : canvas.cells().long2ObjectEntrySet()) {
            long key = block.getLongKey();
            PartCanvas.Cell cell = block.getValue();
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            if ((role >= 0 && cell.role() != role) || (cluster.radius() != null && Math.hypot(x - spot.origin()[0], z - spot.origin()[2]) > radius)) {
                continue;
            }
            for (BlockFace face : FACES) {
                if (cluster.face().covers(face) && !canvas.has(x + face.stepX(), y + face.stepY(), z + face.stepZ())) {
                    open.add(new Covered(x, y, z, face, cell.along(), PartNoise.hash(x, y, z, seed + face.ordinal())));
                }
            }
        }
        List<Covered> chosen = new ArrayList<>();
        while (chosen.size() < count && !open.isEmpty()) {
            Covered candidate = open.poll();
            if (chosen.stream().noneMatch(taken -> taken.isWithin(spacing, candidate))) {
                chosen.add(candidate);
            }
        }
        return chosen;
    }

    /**
     * Where one copy sits.
     *
     * @param heading    the way it points before it tilts
     * @param azimuth    the way it tilts, and what is outward for it
     * @param fromCenter how far out it is, from 0 to 1, for the values that change with it
     */
    record Placed(double[] origin, double[] heading, double azimuth, double fromCenter) {
        PartSpot spot(double tilt, double radius) {
            double[] tilted = tilt == 0 ? heading.clone() : Vectors.tilted(heading, azimuth, tilt);
            return new PartSpot(origin, tilted, fromCenter, Math.max(1, radius), azimuth);
        }
    }

    private static final class AroundCenter extends ClusterCopies {
        private final ClusterLayout layout;
        private final PartSpot spot;
        private final double facing;

        AroundCenter(ClusterLayout layout, PartSpot spot, int count, double radius, double facing) {
            super(count, radius);
            this.layout = layout;
            this.spot = spot;
            this.facing = facing;
        }

        @Override
        Placed placed(int index, RNG rng) {
            double azimuth;
            double distance;
            switch (layout) {
                case RING -> {
                    azimuth = facing + index * 360.0 / Math.max(1, count());
                    distance = radius();
                }
                case GOLDEN -> {
                    azimuth = facing + index * BranchCopies.GOLDEN_ANGLE_DEGREES;
                    distance = radius() * Math.sqrt((index + 0.5) / Math.max(1, count()));
                }
                case LINE -> {
                    double lane = count() <= 1 ? 0 : -radius() + 2 * radius() * index / (count() - 1.0);
                    azimuth = lane < 0 ? facing + 180 : facing;
                    distance = Math.abs(lane);
                }
                default -> {
                    azimuth = rng.d(0, 360);
                    distance = radius() * Math.sqrt(rng.nextDouble());
                }
            }
            double[] origin = Vectors.add(spot.origin(), Vectors.scale(Vectors.direction(azimuth, 0), distance));
            return new Placed(origin, spot.heading(), azimuth, radius() <= 0 ? 0 : Math.min(1, distance / radius()));
        }
    }

    private static final class InRows extends ClusterCopies {
        private final PartSpot spot;
        private final int columns;
        private final int rows;
        private final double spacing;
        private final double facing;

        InRows(PartSpot spot, int count, int columns, int rows, double spacing, double facing, double farthest) {
            super(count, farthest);
            this.spot = spot;
            this.columns = columns;
            this.rows = rows;
            this.spacing = spacing;
            this.facing = facing;
        }

        @Override
        Placed placed(int index, RNG rng) {
            double along = (index % columns - (columns - 1) / 2.0) * spacing;
            double across = (index / columns - (rows - 1) / 2.0) * spacing;
            double[] origin = Vectors.addScaled(spot.origin(), Vectors.direction(facing + 90, 0), along);
            origin = Vectors.addScaled(origin, Vectors.direction(facing, 0), across);
            return new Placed(origin, spot.heading(), facing, radius() <= 0 ? 0 : Math.hypot(along, across) / radius());
        }
    }

    private static final class OverSurface extends ClusterCopies {
        private final List<Covered> faces;

        OverSurface(List<Covered> faces, double radius) {
            super(faces.size(), radius);
            this.faces = faces;
        }

        @Override
        Placed placed(int index, RNG rng) {
            Covered covered = faces.get(index);
            BlockFace face = covered.face();
            double[] normal = {face.stepX(), face.stepY(), face.stepZ()};
            double[] origin = Vectors.add(new double[]{covered.x(), covered.y(), covered.z()}, normal);
            double azimuth = face.isVertical() ? rng.d(0, 360) : Vectors.azimuth(normal);
            return new Placed(origin, normal, azimuth, covered.along());
        }
    }

    /** An open side of a block a copy grows on. */
    private record Covered(int x, int y, int z, BlockFace face, double along, double order) {
        long key() {
            return PartCanvas.key(x, y, z) * FACES.length + face.ordinal();
        }

        boolean isWithin(double distance, Covered other) {
            return Math.hypot(Math.hypot(x - other.x, y - other.y), z - other.z) < distance;
        }
    }
}
