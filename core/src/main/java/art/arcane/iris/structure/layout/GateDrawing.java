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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.structure.layout.Masonry.Stone;

/** Draws the gates a wall is given when a pack names no objects for them. */
final class GateDrawing {
    private static final int LOW = 4;
    private static final int HIGH = 5;
    /** Gates wider than this are {@link #HIGH} blocks high. */
    private static final int LOW_WIDTH = 3;
    /** How much wider than the way through a gate without towers is to either side. */
    static final int JAMB = 2;
    /** How far a lamp hangs over the road, and how far the crown of a gate rises over the ledge of its wall. */
    private static final int LAMP = 3;
    private static final int CROWN = 2;
    private static final int MIN_FLANK = 2;

    private final WallDrawing wall;
    private final Masonry masonry;
    private final WallMaterials materials;

    GateDrawing(WallDrawing wall) {
        this.wall = wall;
        this.masonry = wall.masonry;
        this.materials = wall.materials;
    }

    /** How high the way through a gate is. */
    static int opening(IrisLayoutWall settings) {
        return settings.getGates().getWidth() > LOW_WIDTH ? HIGH : LOW;
    }

    /** The columns of the way through, counted sideways from its middle. */
    static int first(IrisLayoutWall settings) {
        return -(settings.getGates().getWidth() - 1) / 2;
    }

    static int last(IrisLayoutWall settings) {
        return settings.getGates().getWidth() / 2;
    }

    /** The radius of the towers beside the way through, or 0 when it has none. */
    static int flank(IrisLayoutWall settings) {
        boolean flanked = settings.getGates().isFlanked() && settings.getTowers().getShape() != WallTowerShape.NONE
                && settings.getKind() == WallKind.STONE;
        return flanked ? Math.max(MIN_FLANK, settings.getTowers().widestRadius() - 1) : 0;
    }

    /** How far a gate reaches to either side of the middle of its road. */
    static int reach(IrisLayoutWall settings) {
        int flank = flank(settings);
        return last(settings) + (flank == 0 ? JAMB : 2 * flank + 1);
    }

    /** How far it reaches back into the site and out of it, from the line of the wall. */
    static int back(IrisLayoutWall settings) {
        return (settings.getThickness() - 1) / 2 + 1;
    }

    static int front(IrisLayoutWall settings) {
        return Math.max(settings.getThickness() / 2 + 1, 1 + flank(settings));
    }

    /** The two towers beside the way through. */
    static WallTower[] flanks(IrisLayoutWall settings, WallGate gate) {
        int radius = flank(settings);
        if (radius == 0) {
            return new WallTower[0];
        }
        WallTower[] towers = new WallTower[2];
        int[] sideways = {first(settings) - radius - 1, last(settings) + radius + 1};
        for (int index = 0; index < 2; index++) {
            towers[index] = new WallTower(gate.columnX(1, sideways[index]), gate.columnZ(1, sideways[index]), radius, settings.getTowers().highestRise() - 1,
                    settings.getTowers().getShape() == WallTowerShape.ROUND, gate.out().opposite());
        }
        return towers;
    }

    /**
     * @param ground the height of the road through it
     * @param level  the height of the walk over it
     */
    void draw(WallGate gate, int ground, int level, TowerDrawing towers) {
        IrisLayoutWall settings = wall.settings;
        int first = first(settings);
        int last = last(settings);
        boolean plain = flank(settings) == 0;
        int jamb = plain ? JAMB : flank(settings) + 1;
        int back = -back(settings);
        int front = settings.getThickness() / 2;
        int opening = ground + opening(settings);
        boolean timber = settings.getKind() == WallKind.PALISADE;
        for (int sideways = first - jamb; sideways <= last + jamb; sideways++) {
            for (int ahead = back; ahead <= front; ahead++) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                boolean way = sideways >= first && sideways <= last;
                if (timber) {
                    if (way) {
                        masonry.open(x, z, ground - 1, opening);
                    }
                    continue;
                }
                masonry.open(x, z, level + 1, level + 2);
                masonry.fill(x, z, way ? opening + 1 : wall.base(x, z), level - 1, materials.main());
                masonry.put(x, level, z, materials.floor());
                if (way) {
                    masonry.open(x, z, ground - 1, opening);
                }
            }
        }
        if (plain) {
            drawLamps(gate, ground);
        }
        if (timber) {
            drawTimber(gate, level, opening);
            return;
        }
        drawArch(gate, opening, back, plain ? front + 1 : front, first, last);
        if (plain) {
            drawLedge(gate, opening + 2, front + 1);
        }
        drawRails(gate, level, back, front, first, last);
        if (plain && settings.getBattlements() == WallBattlements.NONE) {
            drawCrown(gate, level + 1, settings.getThickness() == 1 ? back : front, front);
        }
        for (WallTower tower : flanks(settings, gate)) {
            towers.draw(tower, level, towers.look(gate.x(), gate.z()));
        }
        for (int sideways = first; sideways <= last; sideways++) {
            for (int ahead = back - 1; ahead <= front + 2; ahead++) {
                masonry.open(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways), ground - 1, opening - 1);
            }
        }
    }

    /** Rounds off the way through at its upper corners, on trimmed faces, with a raised grille between towers. */
    private void drawArch(WallGate gate, int opening, int back, int front, int first, int last) {
        BlockFace right = gate.out().turned(1);
        for (int ahead = back; ahead <= front; ahead++) {
            boolean face = ahead == back || ahead == front;
            for (int sideways = first; sideways <= last; sideways++) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                boolean corner = last > first && (sideways == first || sideways == last);
                if (corner) {
                    masonry.put(x, opening, z, materials.trim().cut(BlockShape.facing(BlockForm.STAIRS, sideways == first ? right.opposite() : right).onUpperHalf()));
                } else if (ahead == front - 1 && flank(wall.settings) > 0) {
                    masonry.put(x, opening, z, materials.bars());
                }
                if (face) {
                    masonry.put(x, opening + 1, z, materials.trim());
                }
            }
            for (int sideways : face ? new int[]{first - 1, last + 1} : new int[0]) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                masonry.fill(x, z, wall.base(x, z), opening + 1, materials.trim());
            }
        }
    }

    /** Battlements over the way in, and a plain ledge over the way out. */
    private void drawRails(WallGate gate, int level, int back, int front, int first, int last) {
        IrisLayoutWall settings = wall.settings;
        int jamb = flank(settings) == 0 ? JAMB : 0;
        int outer = settings.isOverhang() ? front + 1 : front;
        for (int sideways = first - jamb; sideways <= last + jamb; sideways++) {
            boolean merlon = Math.floorMod(sideways - first + jamb, 3) != 1 || last - first + 2 * jamb < 2;
            wall.battlement(gate.columnX(outer, sideways), gate.columnZ(outer, sideways), level, merlon, settings.isOverhang(),
                    Math.floorMod(sideways, 2) == 0, BlockShape.facing(BlockForm.STAIRS, gate.out().opposite()));
            if (settings.getThickness() > 1) {
                masonry.put(gate.columnX(back, sideways), level + 1, gate.columnZ(back, sideways), materials.main());
            }
        }
    }

    /** A lamp to either side of the way in, each on a post of its own so that it never outlasts what holds it. */
    private void drawLamps(WallGate gate, int ground) {
        IrisLayoutWall settings = wall.settings;
        int front = front(settings);
        Stone post = settings.getKind() == WallKind.PALISADE ? materials.floor() : materials.trim();
        for (int sideways : new int[]{first(settings) - JAMB, last(settings) + JAMB}) {
            int x = gate.columnX(front, sideways);
            int z = gate.columnZ(front, sideways);
            masonry.fill(x, z, wall.base(x, z), ground + LAMP - 2, materials.base());
            masonry.put(x, ground + LAMP - 1, z, post.cut(BlockShape.of(BlockForm.WALL)));
            masonry.putLoose(x, ground + LAMP, z, materials.lamp());
        }
    }

    /** Covers the arch and the posts it stands on with a sloped ledge. */
    private void drawLedge(WallGate gate, int y, int ahead) {
        BlockShape slope = BlockShape.facing(BlockForm.STAIRS, gate.out().opposite());
        for (int sideways = first(wall.settings) - 1; sideways <= last(wall.settings) + 1; sideways++) {
            masonry.put(gate.columnX(ahead, sideways), y, gate.columnZ(ahead, sideways), materials.trim().cut(slope));
        }
    }

    /** Raises a low gable over the gate of a wall without battlements. */
    private void drawCrown(WallGate gate, int ledge, int back, int front) {
        BlockFace right = gate.out().turned(1);
        int first = first(wall.settings) - JAMB;
        int last = last(wall.settings) + JAMB;
        for (int sideways = first; sideways <= last; sideways++) {
            boolean left = sideways == first;
            boolean end = left || sideways == last;
            BlockShape top = end ? BlockShape.facing(BlockForm.STAIRS, left ? right : right.opposite()) : BlockShape.of(BlockForm.SLAB);
            for (int ahead = back; ahead <= front; ahead++) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                int rise = end ? 1 : CROWN;
                for (int y = ledge; y < ledge + rise; y++) {
                    masonry.putLoose(x, y, z, materials.main());
                }
                masonry.putLoose(x, ledge + rise, z, materials.trim().cut(top));
            }
        }
    }

    private void drawTimber(WallGate gate, int level, int opening) {
        IrisLayoutWall settings = wall.settings;
        int front = front(settings);
        BlockFace right = gate.out().turned(1);
        for (int sideways : new int[]{first(settings) - 1, last(settings) + 1}) {
            for (int ahead : new int[]{-back(settings) + 1, front}) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                wall.post(x, z, level, wall.base(x, z), level + 3);
            }
        }
        for (int sideways = first(settings) - JAMB; sideways <= last(settings) + JAMB; sideways++) {
            int x = gate.columnX(front, sideways);
            int z = gate.columnZ(front, sideways);
            masonry.put(x, opening + 1, z, materials.main().cut(BlockShape.facing(BlockForm.FULL, right)));
        }
    }
}
