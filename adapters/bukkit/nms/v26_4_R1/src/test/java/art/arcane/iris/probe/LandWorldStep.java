package art.arcane.iris.probe;

import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.probe.LandWorld.Area;
import art.arcane.iris.probe.LandWorld.Column;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Two dry columns beside each other near the border of a land.
 *
 * @param apart how far the closer of both is from the border, 0 for the two columns directly at it
 */
record LandWorldStep(Side first, Side second, int apart) {
    /** How far from the border the ground is looked at. */
    static final int REACH = 8;

    /** Every pair near the border in an area, the highest step first. */
    static List<LandWorldStep> of(LandWorld world, Area area) {
        int width = area.width();
        int[] apart = apart(world, area);
        Side[] sides = new Side[width * width];
        for (int column = 0; column < sides.length; column++) {
            int blockX = area.minX() + column / width;
            int blockZ = area.minZ() + column % width;
            sides[column] = apart[column] <= REACH && !world.bare(blockX, blockZ).isWet() ? Side.of(world, blockX, blockZ) : null;
        }
        List<LandWorldStep> steps = new ArrayList<>();
        for (int column = 0; column < sides.length; column++) {
            for (int other : new int[]{column + width, column % width == width - 1 ? sides.length : column + 1}) {
                if (other < sides.length && sides[column] != null && sides[other] != null) {
                    int near = sides[column].owner() == sides[other].owner() ? Math.min(apart[column], apart[other]) : 0;
                    steps.add(new LandWorldStep(sides[column], sides[other], near));
                }
            }
        }
        steps.sort(Comparator.comparingInt(LandWorldStep::height).reversed());
        return steps;
    }

    /** How many blocks each column of an area is from the other side of the border, by the longer axis. */
    private static int[] apart(LandWorld world, Area area) {
        int width = area.width();
        int outer = width + 2 * REACH;
        int[] owners = new int[outer * outer];
        for (int column = 0; column < owners.length; column++) {
            owners[column] = world.owner(area.minX() - REACH + column / outer, area.minZ() - REACH + column % outer);
        }
        int[] apart = new int[width * width];
        for (int column = 0; column < apart.length; column++) {
            int middle = (column / width + REACH) * outer + column % width + REACH;
            int closest = REACH + 1;
            for (int x = -REACH; x <= REACH; x++) {
                for (int z = -REACH; z <= REACH; z++) {
                    closest = owners[middle + x * outer + z] != owners[middle] ? Math.min(closest, Math.max(Math.abs(x), Math.abs(z))) : closest;
                }
            }
            apart[column] = closest;
        }
        return apart;
    }

    int height() {
        return Math.abs(first.ground - second.ground);
    }

    /** The step that the same two columns have without a bend, 0 across the border. */
    double natural() {
        return apart == 0 ? 0D : Math.abs(first.natural - second.natural);
    }

    double planned() {
        return Math.abs(first.planned - second.planned);
    }

    /** Whether neither the land nor Iris would have this step alone. */
    boolean isMade() {
        return height() > natural() + 2D;
    }

    /** Whether caves or structures changed one of the two after the bend. */
    boolean isCarved() {
        return height() > planned() + 2D;
    }

    /** The same columns after structures and features. */
    LandWorldStep now(LandWorld world) {
        return new LandWorldStep(first.now(world), second.now(world), apart);
    }

    @Override
    public String toString() {
        return "step %d (natural %.0f, planned %.0f), %d from the border: %s | %s".formatted(height(), natural(), planned(), apart, first, second);
    }

    /**
     * One column with all its heights in world Y.
     *
     * @param natural without a bend, for the land moved to the sea of Iris
     * @param planned with the bend, before caves and structures
     * @param ground  the highest block of the ground
     */
    record Side(int x, int z, int owner, double natural, double planned, int ground) {
        static Side of(LandWorld world, int blockX, int blockZ) {
            Column column = world.bare(blockX, blockZ);
            int owner = world.owner(blockX, blockZ);
            if (owner != LandPlan.IRIS) {
                LandRuntime runtime = world.land();
                Land land = runtime.lands().get(owner);
                int natural = runtime.column(land, blockX, blockZ).floor() - 1 + land.offset();
                return new Side(blockX, blockZ, owner, natural, natural + runtime.plan().shift(blockX, blockZ), column.ground());
            }
            double[] iris = new double[1];
            world.engine().getComplex().sampleHydrologyHeights(new int[]{blockX}, new int[]{blockZ}, 0, 1, false, iris);
            double natural = iris[0] + world.bottom();
            return new Side(blockX, blockZ, owner, natural, world.land().plan().irisHeight(blockX, blockZ, natural), column.ground());
        }

        private Side now(LandWorld world) {
            return new Side(x, z, owner, natural, planned, world.ground(x, z));
        }

        @Override
        public String toString() {
            return "%s %d %d natural %.0f planned %.0f block %d".formatted(owner != LandPlan.IRIS ? "land" : "Iris", x, z, natural, planned, ground);
        }
    }
}
