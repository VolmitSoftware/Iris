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

/** Builds windows with a small roof of their own out of the slopes of a roof that is already drawn. */
final class DormerDrawing {
    private static final RoofStyle ROOF = new RoofStyle(RoofShape.GABLE, RoofRidge.LONG, 1, 1, 0, 0, false);
    private static final int APART = 6;
    private static final int LEAST_LENGTH = 7;
    /** Where a window that would meet an inside wall is tried next. */
    private static final int[] ASIDE = {0, 1, -1, 2, -2};

    private final Mason mason;
    private final RoofDrawing roof;
    private final boolean timber;
    private final BuildingPlan.Hearth hearth;
    private final StoreyPlan attic;

    /**
     * @param hearth the fireplace whose chimney rises before the roof, or null
     * @param attic  the floor under the roof, or null
     */
    DormerDrawing(Mason mason, RoofDrawing roof, boolean timber, BuildingPlan.Hearth hearth, StoreyPlan attic) {
        this.mason = mason;
        this.roof = roof;
        this.timber = timber;
        this.hearth = hearth;
        this.attic = attic;
    }

    /** Dormers at even distances along both long sides of the wing's roof, where nothing else meets the slope. */
    void draw(RoofWing wing, BuildBox plot) {
        boolean eastWest = wing.ridgeEastWest();
        int start = eastWest ? wing.minX() : wing.minZ();
        int length = (eastWest ? wing.maxX() : wing.maxZ()) - start + 1;
        if (length < LEAST_LENGTH) {
            return;
        }
        int count = Math.max(1, (length - 1) / APART);
        for (BlockFace out : eastWest ? new BlockFace[]{BlockFace.SOUTH, BlockFace.NORTH} : new BlockFace[]{BlockFace.EAST, BlockFace.WEST}) {
            for (int index = 0; index < count; index++) {
                int fromStart = (2 * index + 1) * length / (2 * count);
                boolean mirrored = 2 * index + 1 > count;
                int along = start + (mirrored ? length - 1 - (2 * (count - 1 - index) + 1) * length / (2 * count) : fromStart);
                for (int shift : attic == null ? new int[]{0} : ASIDE) {
                    if (drawOne(wing, out, along + shift, plot)) {
                        break;
                    }
                }
            }
        }
    }

    /** Returns whether there was room for it. */
    private boolean drawOne(RoofWing wing, BlockFace out, int along, BuildBox plot) {
        boolean eastWest = wing.ridgeEastWest();
        int edge = switch (out) {
            case SOUTH -> wing.maxZ();
            case NORTH -> wing.minZ();
            case EAST -> wing.maxX();
            default -> wing.minX();
        };
        int inward = out == BlockFace.SOUTH || out == BlockFace.EAST ? -1 : 1;
        if (isBehindChimney(eastWest, along, edge, inward)) {
            return false;
        }
        int middle = eastWest ? (wing.minZ() + wing.maxZ()) / 2 : (wing.minX() + wing.maxX()) / 2;
        int ridgeY = topY(eastWest, along, middle);
        // The sides of a mansard roof are too steep to stand a window on, so it stands on the eaves in front of them.
        boolean before = roof.shape() == RoofShape.MANSARD;
        if (before && roof.overhang() == 0) {
            return false;
        }
        // An attic needs its windows low, so they stand on the wall there.
        for (int inset : before ? new int[]{-1} : attic == null ? new int[]{1, 0} : new int[]{0, 1}) {
            int front = edge + inward * inset;
            int sillY = topY(eastWest, along, front);
            int height = Math.min(attic == null ? 2 : Math.min(2, attic.ceilingY() - 1 - sillY), ridgeY - sillY - 3);
            if (height > 0 && !isAtInnerWall(eastWest, along, front, middle, inward) && isClear(wing, out, along, front) && isFree(eastWest, along, front - inward, middle, inward, sillY + height + 3)) {
                build(eastWest, along, front, middle, inward, sillY + 1, height, plot);
                return true;
            }
        }
        return false;
    }

    /** Whether the first room behind the window ends in a wall right there. */
    private boolean isAtInnerWall(boolean eastWest, int along, int front, int middle, int inward) {
        for (int at = front; attic != null && at != middle; at += inward) {
            int x = eastWest ? along : at;
            int z = eastWest ? at : along;
            if (attic.isInside(x, z)) {
                return attic.roomAt(x, z) < 0;
            }
        }
        return false;
    }

    private boolean isBehindChimney(boolean eastWest, int along, int edge, int inward) {
        if (hearth == null) {
            return false;
        }
        int x = hearth.top().x();
        int z = hearth.top().z();
        return Math.abs((eastWest ? x : z) - along) <= 2 + hearth.aside() && ((eastWest ? z : x) - edge) * inward < 0;
    }

    private boolean isClear(RoofWing wing, BlockFace out, int along, int front) {
        for (int side = -2; side <= 2; side++) {
            boolean eastWest = wing.ridgeEastWest();
            int x = eastWest ? along + side : front;
            int z = eastWest ? front : along + side;
            if (roof.slopeAt(x, z) != out.opposite()) {
                return false;
            }
        }
        return true;
    }

    /** Whether nothing else stands on the roof where the dormer goes, such as a turret beside it. */
    private boolean isFree(boolean eastWest, int along, int front, int middle, int inward, int highestY) {
        for (int at = front; at != middle + inward; at += inward) {
            for (int side = -2; side <= 2; side++) {
                int x = eastWest ? along + side : at;
                int z = eastWest ? at : along + side;
                int topY = roof.topY(x, z);
                for (int y = highestY; topY != Integer.MIN_VALUE && y > topY; y--) {
                    if (mason.has(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private void build(boolean eastWest, int along, int front, int middle, int inward, int bottomY, int height, BuildBox plot) {
        int firstY = bottomY + height;
        RoofDrawing small = new RoofDrawing(mason, plot, ROOF);
        // Its overhang ends level with the window, which would lie in its shadow otherwise.
        int from = Math.min(front + inward, middle);
        int to = Math.max(front + inward, middle);
        small.add(eastWest ? RoofWing.square(along - 1, from, along + 1, to, firstY, false, false, false)
                : RoofWing.square(from, along - 1, to, along + 1, firstY, true, false, false));
        for (int at = front; at != middle + inward; at += inward) {
            for (int side = -1; side <= 1; side++) {
                int x = eastWest ? along + side : at;
                int z = eastWest ? at : along + side;
                for (int y = bottomY; side == 0 && at != front && y < firstY && !isInAttic(x, y, z); y++) {
                    // Opens the roof behind the window to the attic.
                    mason.air(x, y, z);
                }
                boolean opened = side == 0 && roof.topY(x, z) < firstY;
                if ((at == front || !opened) && roof.topY(x, z) < small.topY(x, z)) {
                    roof.fillTop(x, z);
                }
                for (int y = roof.topY(x, z) + 1; y <= small.topY(x, z); y++) {
                    if (at == front && side == 0 && y < firstY) {
                        mason.put(x, y, z, BuildRole.WINDOW, BlockShape.of(BlockForm.PANE));
                    } else if (at == front || side != 0) {
                        if (timber && at == front) {
                            mason.beam(x, y, z, BuildRole.FRAME, BlockFace.UP);
                        } else {
                            mason.full(x, y, z, BuildRole.GABLE);
                        }
                    }
                }
            }
        }
        small.draw((x, y, z) -> {
            boolean besideWindow = (eastWest ? z : x) == front && Math.abs((eastWest ? x : z) - along) <= 1 && y < firstY;
            return besideWindow || y <= roof.topY(x, z) || ((eastWest ? z : x) - middle) * inward > 0;
        });
    }

    private boolean isInAttic(int x, int y, int z) {
        return attic != null && attic.isInside(x, z) && y < roof.undersideY(x, z);
    }

    private int topY(boolean eastWest, int along, int across) {
        return eastWest ? roof.topY(along, across) : roof.topY(across, along);
    }
}
