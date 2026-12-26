package art.arcane.iris.generation.datapack.density;

import java.util.ArrayList;
import java.util.List;

/** A spline as flat arrays: for each curve its input and its points, for each point its height or the curve that gives it. */
final class SplineCurve {
    /** The steps that give the inputs. */
    final int[] inputs;
    final int[] input;
    final int[] start;
    final int[] end;
    final float[] location;
    final float[] derivative;
    final float[] value;
    final int[] child;

    SplineCurve(Spline.Points root, int[] inputs) {
        this.inputs = inputs;
        List<Spline.Points> curves = new ArrayList<>(List.of(root));
        List<Spline.Point> points = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        List<Integer> children = new ArrayList<>();
        for (int i = 0; i < curves.size(); i++) {
            starts.add(points.size());
            for (Spline.Point point : curves.get(i).points()) {
                points.add(point);
                if (point.value() instanceof Spline.Points curve) {
                    children.add(curves.size());
                    curves.add(curve);
                } else {
                    children.add(-1);
                }
            }
        }
        input = new int[curves.size()];
        start = new int[curves.size()];
        end = new int[curves.size()];
        for (int i = 0; i < input.length; i++) {
            input[i] = curves.get(i).input();
            start[i] = starts.get(i);
            end[i] = start[i] + curves.get(i).points().size();
        }
        location = new float[points.size()];
        derivative = new float[points.size()];
        value = new float[points.size()];
        child = new int[points.size()];
        for (int i = 0; i < location.length; i++) {
            Spline.Point point = points.get(i);
            location[i] = point.location();
            derivative[i] = point.derivative();
            value[i] = point.value() instanceof Spline.Flat flat ? flat.value() : 0F;
            child[i] = children.get(i);
        }
    }

    float extend(int point, float at, float height) {
        return derivative[point] == 0F ? height : height + derivative[point] * (at - location[point]);
    }

    /** The first point of a curve that lies above the position. The position is between the first and the last one. */
    int above(int curve, float at) {
        int point = start[curve] + 1;
        while (point < end[curve] - 1 && !(at < location[point])) {
            point++;
        }
        return point;
    }

    float between(int right, float at, float first, float second) {
        int left = right - 1;
        float width = location[right] - location[left];
        float rise = second - first;
        float part = (at - location[left]) / width;
        float bendLeft = derivative[left] * width - rise;
        float bendRight = -derivative[right] * width + rise;
        return first + part * (second - first) + part * (1F - part) * (bendLeft + part * (bendRight - bendLeft));
    }
}
