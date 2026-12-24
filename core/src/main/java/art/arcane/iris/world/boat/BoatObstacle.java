package art.arcane.iris.world.boat;

import art.arcane.iris.world.boat.BoatTerrain.Box;

import java.util.ArrayList;
import java.util.List;

/** The first thing a hull would run into along a heading. */
final class BoatObstacle {
    static final double EPSILON = 1.0E-4;
    private static final double SAME_FACE = 0.05;

    private final BoatFrame boat;
    private final BoatTerrain terrain;
    private final double headingX;
    private final double headingZ;
    private final double distance;
    private final List<Hit> hits;
    private double nearest = Double.POSITIVE_INFINITY;

    private BoatObstacle(BoatFrame boat, BoatTerrain terrain, double headingX, double headingZ, double distance,
                         List<Hit> hits) {
        this.boat = boat;
        this.terrain = terrain;
        this.headingX = headingX;
        this.headingZ = headingZ;
        this.distance = distance;
        this.hits = hits;
    }

    static BoatObstacle ahead(BoatFrame boat, BoatTerrain terrain, double headingX, double headingZ, double distance) {
        BoatObstacle sweep = new BoatObstacle(boat, terrain, headingX, headingZ, distance, new ArrayList<>());
        int minX = floor(boat.minX() + Math.min(0, headingX * distance));
        int maxX = floor(boat.maxX() + Math.max(0, headingX * distance));
        int minZ = floor(boat.minZ() + Math.min(0, headingZ * distance));
        int maxZ = floor(boat.maxZ() + Math.max(0, headingZ * distance));
        // Fences and walls reach half a block above their own cell.
        int minY = floor(boat.y()) - 1;
        int maxY = floor(boat.maxY());
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    for (Box box : terrain.collision(x, y, z)) {
                        if (box.maxY() <= boat.y() + EPSILON || box.minY() >= boat.maxY() - EPSILON) {
                            continue;
                        }
                        double entry = sweep.entry(box);
                        if (entry <= distance) {
                            sweep.hits.add(new Hit(entry, x, y, z, box.maxY()));
                            sweep.nearest = Math.min(sweep.nearest, entry);
                        }
                    }
                }
            }
        }
        double face = sweep.nearest + SAME_FACE;
        sweep.hits.removeIf(hit -> hit.entry() > face);
        return sweep.hits.isEmpty() ? null : sweep;
    }

    double nearest() {
        return nearest;
    }

    boolean matches(List<String> blocks) {
        if (blocks.isEmpty()) {
            return true;
        }
        for (Hit hit : hits) {
            if (!terrain.matches(hit.x(), hit.y(), hit.z(), blocks)) {
                return false;
            }
        }
        return true;
    }

    /** Lift that puts the hull over every block on the face with room to fit, or infinity when that exceeds {@code limit}. */
    double liftToClear(double limit) {
        double highest = boat.y();
        for (Hit hit : hits) {
            double top = hit.top();
            int y = hit.y();
            while (top - boat.y() <= limit && y <= floor(top + boat.height())) {
                for (Box box : terrain.collision(hit.x(), y, hit.z())) {
                    if (box.maxY() > top && box.minY() < top + boat.height() - EPSILON && entry(box) <= distance) {
                        top = box.maxY();
                    }
                }
                y++;
            }
            if (top - boat.y() > limit) {
                return Double.POSITIVE_INFINITY;
            }
            highest = Math.max(highest, top);
        }
        return highest - boat.y();
    }

    /** Whether water lies on the ledge once the hull is lifted onto it. */
    boolean carriesWater(double lift) {
        int y = floor(boat.y() + lift + EPSILON);
        for (Hit hit : hits) {
            if (terrain.waterHeight(hit.x(), y, hit.z()) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Distance along the heading until the hull touches the box, or infinity when it passes by or already overlaps. */
    private double entry(Box box) {
        double nearX = axisEntry(boat.minX(), boat.maxX(), box.minX(), box.maxX(), headingX);
        double nearZ = axisEntry(boat.minZ(), boat.maxZ(), box.minZ(), box.maxZ(), headingZ);
        double farX = axisExit(boat.minX(), boat.maxX(), box.minX(), box.maxX(), headingX);
        double farZ = axisExit(boat.minZ(), boat.maxZ(), box.minZ(), box.maxZ(), headingZ);
        double near = Math.max(nearX, nearZ);
        return near < -EPSILON || near >= Math.min(farX, farZ) - EPSILON ? Double.POSITIVE_INFINITY : Math.max(0, near);
    }

    private static double axisEntry(double hullMin, double hullMax, double boxMin, double boxMax, double heading) {
        if (heading > 0) {
            return (boxMin - hullMax) / heading;
        }
        if (heading < 0) {
            return (boxMax - hullMin) / heading;
        }
        return hullMax > boxMin + EPSILON && hullMin < boxMax - EPSILON ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
    }

    private static double axisExit(double hullMin, double hullMax, double boxMin, double boxMax, double heading) {
        if (heading > 0) {
            return (boxMax - hullMin) / heading;
        }
        if (heading < 0) {
            return (boxMin - hullMax) / heading;
        }
        return Double.POSITIVE_INFINITY;
    }

    static int floor(double value) {
        return (int) Math.floor(value);
    }

    private record Hit(double entry, int x, int y, int z, double top) {
    }
}
