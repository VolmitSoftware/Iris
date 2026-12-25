package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.pack.datapack.export.compile.noise.NoiseRegistry;
import art.arcane.iris.pack.datapack.export.ir.Axis;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.NoiseDef;

import java.util.ArrayList;
import java.util.List;

/**
 * Joins the caves of a layer across the borders between its profiles. The four corners of a lattice cell each carve the profile of
 * their column, and a corner opens less the smaller its share is, so a cave narrows at a border instead of ending at a wall. Noise
 * takes a part of small shares, or caves that are wide open would all end along the lattice.
 */
final class CaveBorders {
    static final int CELL = 16;
    private static final int CORNERS = 4;
    private static final double HALF = 0.5;
    private static final double SMALLEST_WEIGHT = HALF / (CELL * CELL);
    private static final Field ONE = new Field.Const(1.0);
    private static final Field ZERO = new Field.Const(0.0);
    private static final Field SOLID = new Field.Const(CaveProfileCompiler.SOLID);
    // What Iris takes from the threshold of a profile by its share: 0.24 of the missing share, and up to 0.72 more under a share of 0.4.
    private static final List<Field.Knot> PENALTY = List.of(
            new Field.Knot(0.0, new Field.Const(0.96), -3.84),
            new Field.Knot(0.4, new Field.Const(0.144), -0.24),
            new Field.Knot(1.0, ZERO, -0.24));
    private static final NoiseDef NOISE = new NoiseDef("cave/border", -4, List.of(1.0));
    private static final double NOISE_REACH = 0.75;

    private final String prefix;
    private final CaveLayer layer;
    private final Field noise;

    CaveBorders(String name, CaveLayer layer, NoiseRegistry noises) {
        this.prefix = "cave/" + name + "/";
        this.layer = layer;
        Field signed = new Field.Noise(noises.register(NOISE), 1.0, 1.0, null, null, null);
        this.noise = new Field.Shared("cave/border_noise", new Field.Curve(signed, List.of(
                new Field.Knot(-NOISE_REACH, ZERO, 0.0), new Field.Knot(NOISE_REACH, ONE, 0.0))));
    }

    /** {@code fields} and {@code gains} hold the opening field of each profile of the layer and the factor it is scaled by. */
    Field join(List<Field> fields, List<Double> gains) {
        List<Field> profiles = new ArrayList<>(fields.size());
        List<Double> thresholds = new ArrayList<>(fields.size());
        List<Field> factors = new ArrayList<>(fields.size() + 1);
        for (int position = 0; position < fields.size(); position++) {
            profiles.add(new Field.Shared(prefix + "profile_" + position, fields.get(position)));
            thresholds.add(position + HALF);
            factors.add(new Field.Const(gains.get(position)));
        }
        factors.add(ONE);
        List<Field> weights = new ArrayList<>(CORNERS);
        List<Field> owners = new ArrayList<>(CORNERS);
        for (int corner = 0; corner < CORNERS; corner++) {
            weights.add(multiply(ramp(Axis.X, corner & 1), ramp(Axis.Z, corner >> 1)));
            owners.add(owner(corner, weights.get(corner)));
        }
        Field union = null;
        for (int corner = 0; corner < CORNERS; corner++) {
            Field share = share(corner, weights, owners);
            Field owner = owners.get(corner);
            Field kept = subtract(share, multiply(subtract(ONE, share), noise));
            Field penalty = multiply(new Field.Curve(kept, PENALTY), new Field.Partition(owner, thresholds, factors));
            Field carved = add(layer.select(owner, profiles, SOLID), new Field.Shared(prefix + "penalty_" + corner, penalty));
            Field part = add(new Field.Gate(share, subtract(carved, SOLID)), SOLID);
            union = union == null ? part : new Field.Binary(Field.BinaryOp.MIN, union, part);
        }
        return union;
    }

    /** One of the four corners of a cell has this weight above 0, so the interpolated product holds its index alone. */
    private Field owner(int corner, Field weight) {
        Field weighted = new Field.Grid(multiply(layer.index(), weight), CELL, 1);
        Field index = new Field.Binary(Field.BinaryOp.DIV, weighted, new Field.Binary(Field.BinaryOp.MAX, weight, new Field.Const(SMALLEST_WEIGHT)));
        return new Field.Shared(prefix + "owner_" + corner, new Field.Round(Field.RoundMode.ROUND, index, ONE));
    }

    /** The first corner of an owner holds the weights of all its corners, and the others hold 0. */
    private Field share(int corner, List<Field> weights, List<Field> owners) {
        Field share = weights.get(corner);
        for (int other = corner + 1; other < CORNERS; other++) {
            share = add(share, matching(owners.get(corner), owners.get(other), weights.get(other), ZERO));
        }
        for (int earlier = 0; earlier < corner; earlier++) {
            share = multiply(share, matching(owners.get(corner), owners.get(earlier), ZERO, ONE));
        }
        return new Field.Shared(prefix + "share_" + corner, share);
    }

    private static Field matching(Field owner, Field other, Field same, Field different) {
        return new Field.RangeIf(subtract(owner, other), -HALF, HALF, same, different);
    }

    private static Field ramp(Axis axis, int corner) {
        return new Field.Coord(axis, Field.Tiling.MIRRORED_REPEAT, 0.0, CELL, 1 - corner, corner);
    }

    private static Field add(Field left, Field right) {
        return new Field.Binary(Field.BinaryOp.ADD, left, right);
    }

    private static Field subtract(Field left, Field right) {
        return new Field.Binary(Field.BinaryOp.SUB, left, right);
    }

    private static Field multiply(Field left, Field right) {
        return new Field.Binary(Field.BinaryOp.MUL, left, right);
    }
}
