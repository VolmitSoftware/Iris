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
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

/** Finds out how wide a chimney can be over a fireplace, and where it steps aside. */
final class ChimneySearch {
    /** Blocks beside the front door a chimney keeps away from. */
    private static final int BESIDE_DOOR = 2;
    /** Layers of the foot beside the fireplace. */
    private static final int LOW_FOOT = 3;
    /** The least height of straight walls with a bend of the chimney before them. */
    private static final int TALL_WALL = 9;

    private final BuildingSizes sizes;
    private final ChimneyLook look;
    private final List<StoreyPlan> storeys;
    private final WallLayers layers;
    private final WayIn wayIn;
    private final int groundY;
    /** The layer a bend before the wall is in, and its way; 0 for none. */
    private final int wallBendLayer;
    private final int wallBend;
    private final int firstBend;
    private final int secondBend;

    /** @param layers null when the walls stand straight */
    ChimneySearch(BuildingSizes sizes, List<StoreyPlan> storeys, WallLayers layers, WayIn wayIn, RNG rng) {
        this.sizes = sizes;
        this.look = sizes.chimney();
        this.storeys = storeys;
        this.layers = layers;
        this.wayIn = wayIn;
        this.groundY = storeys.getFirst().floorY();
        int height = storeys.size() * sizes.storeyHeight();
        boolean crooked = look.crooked();
        this.wallBend = crooked && layers == null && height >= TALL_WALL && rng.nextBoolean() ? rng.nextBoolean() ? 1 : -1 : 0;
        this.wallBendLayer = wallBend == 0 ? 0 : height / 2 + rng.i(height / 4);
        this.firstBend = crooked ? rng.nextBoolean() ? 1 : -1 : 0;
        this.secondBend = crooked && look.rise() >= ChimneyLook.TWO_BENDS && wallBend == 0 ? rng.i(3) == 0 ? firstBend : -firstBend : 0;
    }

    /** The widest chimney over a fireplace there that fits, up to the wanted one; null when not even a single column does. */
    BuildingPlan.Hearth at(WallRun run, int position, List<BuildingPlan.Column> stack) {
        int top = storeys.size() * sizes.storeyHeight();
        List<BuildingPlan.Column> straight = stack.size() > 1 ? stack : Collections.nCopies(top + 1, stack.getFirst());
        List<BuildingPlan.Column> crooked = new ArrayList<>();
        for (int layer = 0; layer < straight.size(); layer++) {
            crooked.add(straight.get(layer).beside(run.along(), wallBend != 0 && layer >= wallBendLayer ? wallBend : 0));
        }
        for (int width = look.width(); width >= 1; width--) {
            for (int depth = width == 1 ? 1 : width; depth >= Math.min(width, 2); depth--) {
                int shoulder = width > 1 && storeys.size() > 1 && layers == null ? sizes.storeyHeight() : LOW_FOOT;
                ChimneyStack chimney = new ChimneyStack(width, depth, shoulder, look.rise(), 0, 0, look.pots());
                for (List<BuildingPlan.Column> columns : wallBend == 0 ? List.of(straight) : List.of(crooked, straight)) {
                    BuildingPlan.Hearth hearth = new BuildingPlan.Hearth(run, position, List.copyOf(columns), chimney);
                    if (hasRoom(hearth)) {
                        return bent(hearth);
                    }
                }
            }
        }
        return null;
    }

    /** The chimney with its bends above the roof, to the other side where one leaves the plot. */
    private BuildingPlan.Hearth bent(BuildingPlan.Hearth hearth) {
        for (int way = 1; way >= -1 && firstBend != 0; way -= 2) {
            ChimneyStack chimney = hearth.chimney().bent(way * firstBend, way * secondBend);
            int farthest = Math.abs(firstBend + secondBend) > 1 ? 2 : 1;
            BlockFace side = way * firstBend > 0 ? hearth.run().along() : hearth.run().along().opposite();
            if (hearth.columns(Integer.MAX_VALUE).stream().map(column -> column.beside(side, farthest)).allMatch(this::isInPlot)) {
                return new BuildingPlan.Hearth(hearth.run(), hearth.position(), hearth.stack(), chimney);
            }
        }
        return hearth;
    }

    private boolean isInPlot(BuildingPlan.Column column) {
        return sizes.plot().contains(column.x(), 0, column.z());
    }

    private boolean hasRoom(BuildingPlan.Hearth hearth) {
        BlockFace back = hearth.run().out().opposite();
        boolean foot = hearth.columns(0).stream().allMatch(column -> !wayIn.isBefore(column.x(), column.z(), wayIn.dressed() + BESIDE_DOOR)
                && (hearth.chimney().width() == 1 || IntStream.rangeClosed(1, 2 + hearth.chimney().depth()).anyMatch(in -> isWall(0, column.beside(back, in)))));
        return foot && IntStream.range(0, hearth.stack().size()).allMatch(layer -> hasRoom(hearth.columns(layer), hearth.run().out(), layer));
    }

    /** Whether a layer of a chimney stays in the plot and shows outside the wall; a round wall may take some of its inner columns. */
    private boolean hasRoom(List<BuildingPlan.Column> chimney, BlockFace out, int layer) {
        return chimney.stream().allMatch(column -> isInPlot(column) && (chimney.contains(column.beside(out, 1)) || !isWall(layer, column)));
    }

    /** Whether the building fills a column at a layer. */
    private boolean isWall(int layer, BuildingPlan.Column column) {
        if (layers != null) {
            return layers.covers(column.x(), groundY + layer, column.z());
        }
        return storeys.stream().anyMatch(storey -> layer >= storey.level() * sizes.storeyHeight() && layer <= (storey.level() + 1) * sizes.storeyHeight()
                && storey.shell().get(column.x(), column.z()) != StoreyPlan.OPEN_AIR);
    }
}
