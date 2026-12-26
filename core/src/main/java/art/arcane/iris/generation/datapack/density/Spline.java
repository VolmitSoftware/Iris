package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.Interval;

import java.util.ArrayList;
import java.util.List;

/** A value, or a curve through points over one input whose heights are splines again. */
sealed interface Spline {
    Interval range(List<Interval> inputs);

    record Flat(float value) implements Spline {
        @Override
        public Interval range(List<Interval> inputs) {
            return Interval.exact(value);
        }
    }

    record Point(float location, float derivative, Spline value) {
        float extend(float input, float height) {
            return derivative == 0F ? height : height + derivative * (input - location);
        }
    }

    record Points(int input, List<Point> points) implements Spline {
        @Override
        public Interval range(List<Interval> inputs) {
            Interval range = inputs.get(input);
            if (range.isNone()) {
                return range;
            }
            List<Interval> heights = new ArrayList<>();
            for (Point point : points) {
                heights.add(point.value.range(inputs));
            }
            Limits limits = new Limits();
            if (range.min() < points.getFirst().location) {
                limits.add(points.getFirst().extend(range.min(), heights.getFirst().min()));
                limits.add(points.getFirst().extend(range.min(), heights.getFirst().max()));
            }
            if (range.max() > points.getLast().location) {
                limits.add(points.getLast().extend(range.max(), heights.getLast().min()));
                limits.add(points.getLast().extend(range.max(), heights.getLast().max()));
            }
            for (Interval height : heights) {
                limits.add(height.min());
                limits.add(height.max());
            }
            for (int i = 1; i < points.size(); i++) {
                limits.addBetween(points.get(i - 1), points.get(i), heights.get(i - 1), heights.get(i));
            }
            return Interval.of(limits.min, limits.max);
        }
    }

    final class Limits {
        private float min = Float.POSITIVE_INFINITY;
        private float max = Float.NEGATIVE_INFINITY;

        private void add(float value) {
            min = Math.min(min, value);
            max = Math.max(max, value);
        }

        private void addBetween(Point left, Point right, Interval first, Interval second) {
            if (left.derivative == 0F && right.derivative == 0F) {
                return;
            }
            float width = right.location - left.location;
            float rise = left.derivative * width;
            float fall = right.derivative * width;
            float lowest = Math.min(rise - second.max() + first.min(), -fall + second.min() - first.max());
            float highest = Math.max(rise - second.min() + first.max(), -fall + second.max() - first.min());
            min = Math.min(min, Math.min(first.min(), second.min()) + 0.25F * lowest);
            max = Math.max(max, Math.max(first.max(), second.max()) + 0.25F * highest);
        }
    }
}
