package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Sorts splines whose points are out of order. Games before 26.4 looked for the points around a position with a binary
 * search and newer ones go through them one by one, which is the same only when the points are in order. The sorted spline
 * has a piece for each part of the old one, and two points at one place where the old one jumped.
 */
final class SplineOrder {
    private SplineOrder() {
    }

    static Json sorted(Json spline) {
        if (!spline.isObject()) {
            return spline;
        }
        List<Point> points = new ArrayList<>();
        Json copies = Json.array();
        boolean ordered = true;
        for (Json point : spline.need("points").elements()) {
            Json value = sorted(point.need("value"));
            Point read = new Point(point.need("location").asFloat(), value, point.need("derivative").asFloat());
            ordered &= points.isEmpty() || points.getLast().location <= read.location;
            points.add(read);
            copies.add(Json.object().with("location", point.need("location")).with("value", value).with("derivative", point.need("derivative")));
        }
        Json result = Json.array();
        if (!ordered) {
            pieces(points).forEach(point -> result.add(point.json()));
        }
        return Json.object().with("coordinate", spline.need("coordinate")).with("points", ordered ? copies : result);
    }

    private static List<Point> pieces(List<Point> points) {
        TreeSet<Float> places = new TreeSet<>();
        points.forEach(point -> places.add(point.location));
        List<Point> pieces = new ArrayList<>();
        pieces.add(extended(points.getFirst(), places.first()));
        Float from = places.first();
        while (from != null) {
            int left = search(points, from);
            Float to = places.higher(from);
            while (to != null && search(points, to) == left) {
                to = places.higher(to);
            }
            add(pieces, at(points, left, from));
            if (to != null) {
                add(pieces, at(points, left, to));
            }
            from = to;
        }
        return pieces;
    }

    private static void add(List<Point> pieces, Point point) {
        if (!pieces.getLast().equals(point)) {
            pieces.add(point);
        }
    }

    /** The point left of a position as the binary search finds it, or -1. */
    private static int search(List<Point> points, float at) {
        int from = 0;
        int size = points.size();
        while (size > 0) {
            int half = size / 2;
            if (at < points.get(from + half).location) {
                size = half;
            } else {
                from += half + 1;
                size -= half + 1;
            }
        }
        return from - 1;
    }

    private static Point at(List<Point> points, int left, float place) {
        if (left < 0 || left == points.size() - 1) {
            return extended(points.get(Math.max(left, 0)), place);
        }
        Point first = points.get(left);
        Point second = points.get(left + 1);
        if (place == first.location) {
            return first;
        }
        if (place == second.location) {
            return second;
        }
        double width = (double) second.location - first.location;
        double rise = second.height() - first.height();
        double part = (place - first.location) / width;
        double bendLeft = first.derivative * width - rise;
        double bend = -second.derivative * width + rise - bendLeft;
        double height = first.height() + part * rise + part * (1D - part) * (bendLeft + part * bend);
        double slope = rise + (1D - 2D * part) * (bendLeft + part * bend) + part * (1D - part) * bend;
        return new Point(place, Json.of((float) height), (float) (slope / width));
    }

    private static Point extended(Point end, float place) {
        if (place == end.location || end.derivative == 0F) {
            return new Point(place, end.value, end.derivative);
        }
        return new Point(place, Json.of((float) (end.height() + end.derivative * ((double) place - end.location))), end.derivative);
    }

    private record Point(float location, Json value, float derivative) {
        private double height() {
            if (!value.isNumber()) {
                throw new IllegalArgumentException("a spline has points out of order around another spline, which newer games read in another way");
            }
            return value.asFloat();
        }

        private Json json() {
            return Json.object().with("location", Json.of(location)).with("value", value).with("derivative", Json.of(derivative));
        }
    }
}
