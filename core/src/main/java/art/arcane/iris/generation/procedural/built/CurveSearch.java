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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Bends the walls of a building as far as its recipe asks and its plot and its rooms allow. */
final class CurveSearch {
    /**
     * What a recipe asks for, in blocks for each floor.
     *
     * @param lean  always to the same side
     * @param to    the side it leans to; null to draw one
     * @param sway  to another side each time
     * @param swell out on every side
     */
    record Wanted(double lean, BlockFace to, double sway, double swell) {
        boolean none() {
            return lean <= 0 && sway <= 0 && swell <= 0;
        }
    }

    /**
     * The building the curve is for.
     *
     * @param glass    rows of glass in its windows
     * @param eaves    blocks its roof needs around the walls
     * @param skirt    blocks the roofs between its floors reach out
     * @param foot     blocks its walls spread out at the ground
     * @param wayIn    blocks the porch and the steps need before the front wall
     * @param platform blocks a balcony over the front door needs before the wall
     */
    record Body(BuildBox plot, BuildingFootprint footprint, int storeys, int height, int glass, int eaves, int skirt, int foot, int wayIn, int platform) {
        private Body withEaves(int blocks) {
            return new Body(plot, footprint, storeys, height, glass, blocks, skirt, foot, wayIn, platform);
        }

        private int top() {
            return storeys * height;
        }
    }

    /**
     * @param share how much of what was asked for the walls do
     */
    record Found(WallCurve curve, Body body, double share) {
        /** The plot around the ground floor's walls and as much eaves, once every side has room for what the walls do there. */
        BuildBox ground() {
            BuildBox plot = body.plot();
            return new BuildBox(plot.minX() + beside(curve, BlockFace.WEST, body) - body.eaves(), 0, plot.minZ() + beside(curve, BlockFace.NORTH, body) - body.eaves(),
                    plot.maxX() - beside(curve, BlockFace.EAST, body) + body.eaves(), 0, plot.maxZ() - beside(curve, BlockFace.SOUTH, body) + body.eaves());
        }
    }

    /** The narrowest ground floor under walls that move. */
    static final int NARROWEST = 7;
    /** Layers the wall with the front door stands straight. */
    private static final int DOOR = 3;
    /** The row of a floor its windows begin in. */
    private static final int UNDER_GLASS = 2;
    private static final int NARROWEST_ROOM = 3;
    /** Walls and three blocks of room, in which stairs just wind around. */
    private static final int NARROWEST_TOWER_ROOM = 5;
    /** The width with its walls from which on a round floor can do with less than it has. */
    private static final int ROOMY_TOWER = 9;
    /** Blocks two floors must share for the stairs between them. */
    private static final int STAIRS = 2;
    private static final int NARROWEST_WING = 5;
    /** Above 1 the walls stand almost straight below and flare towards the top. */
    private static final double FLARE = 1.6;
    private static final double LESS = 0.1;
    /** The share of a curve that is worth narrower eaves. */
    private static final double MOST_OF_IT = 0.6;
    /** A wall moves on once it is this far behind its curve. */
    private static final double HALF = 0.5 + 1e-6;

    private final Body body;
    private final BlockFace leaning;
    /** Where each floor is pushed, in shares of the sway. */
    private final int[][] pushes;

    private CurveSearch(Body body, BlockFace leaning, int[][] pushes) {
        this.body = body;
        this.leaning = leaning;
        this.pushes = pushes;
    }

    /**
     * The strongest curve the plot has room for. Wide eaves give way when they would take most of it.
     *
     * @param leastEaves the narrowest eaves the building can have
     */
    static Found find(Wanted wanted, Body body, int leastEaves, RNG rng) {
        BlockFace leaning = wanted.lean() <= 0 ? BlockFace.EAST : wanted.to() != null ? wanted.to() : leaningSide(body, rng);
        int[][] pushes = wanted.sway() > 0 ? pushes(body, rng) : new int[body.storeys()][2];
        Found best = null;
        for (int eaves = body.eaves(); eaves >= Math.min(leastEaves, body.eaves()) && (best == null || best.share() < MOST_OF_IT); eaves--) {
            Found found = new CurveSearch(body.withEaves(eaves), leaning, pushes).strongest(wanted);
            best = best == null || found.share() > best.share() ? found : best;
        }
        return best;
    }

    /** To the left or right as people see it from the front; to the front only on a plot that is much deeper than wide. */
    private static BlockFace leaningSide(Body body, RNG rng) {
        boolean left = rng.nextBoolean();
        return body.plot().depth() * 2 > body.plot().width() * 3 ? BlockFace.SOUTH : left ? BlockFace.WEST : BlockFace.EAST;
    }

    /** A walk about the middle, one push for each floor, never straight back. */
    private static int[][] pushes(Body body, RNG rng) {
        boolean diagonal = body.footprint().shape() == PlanShape.SQUARE;
        int[][] places = new int[body.storeys()][2];
        for (int level = 1; level < places.length; level++) {
            int[] from = places[level - 1];
            int[] before = places[Math.max(0, level - 2)];
            List<int[]> next = new ArrayList<>();
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    int steps = Math.abs(x - from[0]) + Math.abs(z - from[1]);
                    boolean near = steps == 1 || diagonal && steps == 2 && x != from[0] && z != from[1];
                    if (near && (level == 1 || x != before[0] || z != before[1])) {
                        next.add(new int[]{x, z});
                    }
                }
            }
            places[level] = next.get(rng.i(next.size()));
        }
        return places;
    }

    private Found strongest(Wanted wanted) {
        double lean = wanted.lean();
        double sway = wanted.sway();
        double swell = wanted.swell();
        while (lean > 0 || sway > 0 || swell > 0) {
            WallCurve curve = curve(lean, sway, swell, false);
            if (isCramped(curve)) {
                curve = curve(lean, sway, swell, true);
            }
            if (isTooWide(curve)) {
                swell -= LESS;
                continue;
            }
            boolean eastWest = isTight(curve, BlockFace.EAST, BlockFace.WEST);
            if (!eastWest && !isTight(curve, BlockFace.SOUTH, BlockFace.NORTH)) {
                double share = (Math.max(0, lean) + Math.max(0, sway) + Math.max(0, swell)) / (wanted.lean() + wanted.sway() + wanted.swell());
                return new Found(curve.layers().stream().allMatch(LayerShift.NONE::equals) ? WallCurve.STRAIGHT : curve, body, share);
            }
            double byLean = eastWest == (leaning.stepX() != 0) ? lean * body.storeys() : 0;
            double bySway = body.storeys() > 1 ? 2 * sway : 0;
            double bySwell = 2 * swell * body.storeys();
            if (byLean > 0 && byLean >= bySwell && byLean >= bySway) {
                lean -= LESS;
            } else if (bySwell > 0 && bySwell >= bySway) {
                swell -= LESS;
            } else if (sway > 0) {
                sway -= LESS;
            } else {
                lean = 0;
                swell = 0;
            }
        }
        boolean roomy = !isTight(WallCurve.STRAIGHT, BlockFace.EAST, BlockFace.WEST) && !isTight(WallCurve.STRAIGHT, BlockFace.SOUTH, BlockFace.NORTH);
        return new Found(WallCurve.STRAIGHT, body, roomy ? wanted.none() ? 1 : 0.01 : 0);
    }

    /**
     * The walls layer by layer. Each side moves a block at most from one layer to the next, and never within a row of windows.
     *
     * @param betweenFloors whether the walls of a room stand still and move at the floor lines only
     */
    private WallCurve curve(double lean, double sway, double swell, boolean betweenFloors) {
        List<LayerShift> layers = new ArrayList<>(List.of(LayerShift.NONE));
        LayerShift at = LayerShift.NONE;
        for (int layer = 1; layer <= body.top(); layer++) {
            int row = layer % body.height();
            if (betweenFloors ? row > 1 : row > UNDER_GLASS && row < UNDER_GLASS + body.glass()) {
                layers.add(at);
                continue;
            }
            // Right under the glass a wall already takes the steps that are due halfway up the window.
            double due = Math.min(body.top(), layer + (betweenFloors ? row == 1 ? body.height() / 2D : 0 : row == UNDER_GLASS ? body.glass() / 2D : 0));
            double floors = due / body.height();
            double[] swayed = swayed(due);
            double behindEast = Math.max(0, lean) * floors * leaning.stepX() + Math.max(0, sway) * swayed[0] - at.east();
            double behindSouth = Math.max(0, lean) * floors * leaning.stepZ() + Math.max(0, sway) * swayed[1] - at.south();
            double behindWider = Math.max(0, swell) * body.storeys() * Math.pow(due / body.top(), FLARE) - at.wider();
            boolean square = body.footprint().shape() == PlanShape.SQUARE;
            // Beside a wing or on a slanted side the door is not clear of walls that move to the side.
            int east = layer <= (square && body.footprint().onePiece() ? 1 : DOOR) ? 0 : step(behindEast);
            // The outline of a tower would come apart at its slanted sides.
            int south = layer <= DOOR || east != 0 && !square ? 0 : step(behindSouth);
            int wider = layer <= DOOR ? 0 : step(behindWider);
            if (wider != 0 && (east != 0 || south != 0)) {
                boolean widerFirst = behindWider > Math.max(Math.abs(behindEast), Math.abs(behindSouth));
                wider = widerFirst ? wider : 0;
                east = widerFirst ? 0 : east;
                south = widerFirst ? 0 : south;
            }
            at = new LayerShift(at.east() + east, at.south() + south, at.wider() + wider);
            layers.add(at);
        }
        return new WallCurve(List.copyOf(layers));
    }

    private static int step(double behind) {
        return behind > HALF ? 1 : behind < -HALF ? -1 : 0;
    }

    /** Where the sway has brought a layer: from the middle of one floor to the middle of the next. */
    private double[] swayed(double layer) {
        double floors = Math.max(0, layer / body.height() - 0.5);
        int lower = Math.min((int) floors, pushes.length - 1);
        int upper = Math.min(lower + 1, pushes.length - 1);
        double share = Math.min(1, floors - lower);
        return new double[]{pushes[lower][0] + (pushes[upper][0] - pushes[lower][0]) * share, pushes[lower][1] + (pushes[upper][1] - pushes[lower][1]) * share};
    }

    /** Whether the top would be more than twice as wide as the ground floor. */
    private boolean isTooWide(WallCurve curve) {
        int wider = curve.at(body.top()).wider();
        return wider > 0 && 2 * wider > Math.min(ground(curve, BlockFace.EAST, BlockFace.WEST), ground(curve, BlockFace.SOUTH, BlockFace.NORTH));
    }

    /** Whether the plot leaves too little for the ground floor, or the walls too little for a room or for the stairs. */
    private boolean isTight(WallCurve curve, BlockFace plus, BlockFace minus) {
        int ground = body.footprint().shape() == PlanShape.SQUARE ? ground(curve, plus, minus)
                : Math.min(ground(curve, BlockFace.EAST, BlockFace.WEST), ground(curve, BlockFace.SOUTH, BlockFace.NORTH));
        if (ground < NARROWEST) {
            return true;
        }
        if (body.footprint().shape() != PlanShape.SQUARE) {
            return isTightTower(curve, ground);
        }
        for (int level = 0; level < body.storeys(); level++) {
            int room = shared(curve, plus, minus, ground, level, level);
            int stairs = level + 1 < body.storeys() ? shared(curve, plus, minus, ground, level, level + 1) : STAIRS;
            if (room < NARROWEST_ROOM || stairs < STAIRS || !body.footprint().onePiece() && room - ground + NARROWEST_WING < STAIRS) {
                return true;
            }
        }
        return false;
    }

    /** Whether a round or eight-sided floor loses room to walls that move beside it. */
    private boolean isCramped(WallCurve curve) {
        int ground = Math.min(ground(curve, BlockFace.EAST, BlockFace.WEST), ground(curve, BlockFace.SOUTH, BlockFace.NORTH));
        if (body.footprint().shape() == PlanShape.SQUARE || ground < NARROWEST) {
            return false;
        }
        BuildingWing walls = BuildingWing.main(new BuildBox(0, 0, 0, ground - 1, 0, ground - 1), body.storeys(), true, body.footprint().shape());
        return IntStream.range(0, body.storeys()).anyMatch(level -> roomOf(walls, curve, level).width() < Math.min(ground, ROOMY_TOWER));
    }

    /** What every layer of a floor has in common. */
    private BuildingWing roomOf(BuildingWing walls, WallCurve curve, int level) {
        int first = level * body.height();
        return BuildingWing.shared(IntStream.range(first + 1, first + body.height()).mapToObj(layer -> curve.at(layer).of(walls)).toList());
    }

    /** Whether the circle or octagon that fits into every layer of a floor, or of two with stairs between them, gets too small. */
    private boolean isTightTower(WallCurve curve, int ground) {
        BuildingWing walls = BuildingWing.main(new BuildBox(0, 0, 0, ground - 1, 0, ground - 1), body.storeys(), true, body.footprint().shape());
        if (!hasWayIn(walls, curve)) {
            return true;
        }
        for (int level = 0; level < body.storeys(); level++) {
            int first = level * body.height();
            int last = Math.min(body.top(), first + 2 * body.height());
            List<BuildingWing> both = IntStream.range(first + 1, last).filter(layer -> layer % body.height() != 0).mapToObj(layer -> curve.at(layer).of(walls)).toList();
            if (roomOf(walls, curve, level).width() < NARROWEST_TOWER_ROOM || BuildingWing.shared(both).width() < NARROWEST_TOWER_ROOM) {
                return true;
            }
        }
        return false;
    }

    /** Whether the front of the rooms on the ground floor has a spot for a door behind the front of its walls. */
    private boolean hasWayIn(BuildingWing walls, WallCurve curve) {
        BuildingWing rooms = BuildingWing.shared(IntStream.range(1, body.height()).mapToObj(layer -> curve.at(layer).of(walls)).toList());
        return IntStream.rangeClosed(walls.minX(), walls.maxX()).anyMatch(x -> IntStream.rangeClosed(x - 1, x + 1)
                .allMatch(at -> walls.contains(at, walls.maxZ()) && rooms.contains(at, rooms.maxZ())));
    }

    /** Blocks between the walls that every layer of the floors has in common. */
    private int shared(WallCurve curve, BlockFace plus, BlockFace minus, int ground, int fromLevel, int toLevel) {
        int most = Integer.MAX_VALUE;
        int back = Integer.MAX_VALUE;
        for (int level = fromLevel; level <= toLevel; level++) {
            for (int row = 1; row < body.height(); row++) {
                most = Math.min(most, curve.reach(plus, level * body.height() + row));
                back = Math.min(back, curve.reach(minus, level * body.height() + row));
            }
        }
        return ground - 2 + most + back;
    }

    private int ground(WallCurve curve, BlockFace plus, BlockFace minus) {
        return (plus.stepX() != 0 ? body.plot().width() : body.plot().depth()) - beside(curve, plus, body) - beside(curve, minus, body);
    }

    /** Blocks one side of the plot needs from the ground floor's wall to its edge. */
    private static int beside(WallCurve curve, BlockFace side, Body body) {
        int most = Math.max(Math.max(1, body.foot()), side == BlockFace.SOUTH ? body.wayIn() : 0);
        for (int layer = 1; layer <= body.top(); layer++) {
            boolean line = layer % body.height() == 0;
            int around = layer == body.top() || line && !body.footprint().onePiece() ? body.eaves() : 1;
            around = Math.max(around, line && layer < body.top() ? body.skirt() : 0);
            around = Math.max(around, side == BlockFace.SOUTH && layer == body.height() ? body.platform() : 0);
            most = Math.max(most, curve.reach(side, layer) + around);
        }
        return most;
    }
}
