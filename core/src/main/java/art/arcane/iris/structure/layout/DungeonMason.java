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
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildSite;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.iris.generation.procedural.part.DrawnObject;
import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds a planned dungeon: hollows out every room and corridor first, then walls the space, then finishes what is in
 * it. Positions are world positions throughout.
 */
final class DungeonMason implements Diggings {
    private static final double BROKEN = 0.3D;
    /** The share of the broken stones that fell out of the wall, over the ones that only crumbled down to the rock. */
    private static final double FALLEN = 0.65D;
    private static final int BROKEN_PATCH = 4;
    private static final long BROKEN_SALT = 11L;
    private static final long SEAL_SALT = 13L;
    private static final long ROOM_SALT = 1_009L;
    private static final long LINK_SALT = 500_009L;
    private static final long STRIDE = 7_919L;

    final DungeonSetting set;
    final DungeonMaterials materials;
    final Excavation rock = new Excavation();
    final int surface;
    /** Whether an object of the pack stands over the way in. */
    final boolean topped;
    private final DungeonMap map;
    private final int middleX;
    private final int middleZ;
    private final long seed;
    private final DrawnObject object;
    private final DrawnObject seals = new DrawnObject(null, 0);
    private final List<int[]> fallen = new ArrayList<>();

    DungeonMason(DungeonSetting set, DungeonMap map, int surface, boolean topped, long seed) {
        this.set = set;
        this.map = map;
        this.surface = surface;
        this.topped = topped;
        this.seed = seed;
        this.middleX = set.context.x();
        this.middleZ = set.context.z();
        this.object = new DrawnObject(set.context.style().theme(), set.decay);
        this.materials = new DungeonMaterials(set.context.style().theme());
    }

    SiteDrawing.Drawn build(IrisData data, List<PlacedStructurePiece> placed, String key, List<CaveWorks.Mouth> mouths) {
        RoomMason rooms = new RoomMason(this);
        CorridorMason corridors = new CorridorMason(this);
        for (DungeonRoom room : map.rooms()) {
            rooms.hollow(room, placed);
        }
        for (FittedPiece passage : map.passages()) {
            rooms.hollow(passage, placed);
        }
        for (FittedPiece cap : map.caps()) {
            rooms.close(cap, placed);
        }
        for (DungeonLink link : map.links()) {
            if (link.parts().isEmpty()) {
                corridors.hollow(link);
            }
        }
        rock.forEachOpen(object.site()::clear);
        rock.hull(this::enclose);
        for (int index = 0; index < map.rooms().size(); index++) {
            rooms.finish(map.rooms().get(index), DungeonSetting.random(seed + ROOM_SALT + index * STRIDE));
        }
        for (int index = 0; index < map.links().size(); index++) {
            if (map.links().get(index).parts().isEmpty()) {
                corridors.finish(map.links().get(index), DungeonSetting.random(seed + LINK_SALT + index * STRIDE));
            }
        }
        fallen.forEach(this::knockOut);
        IrisObject baked = object.isEmpty() ? null : object.bake(data, key, materials.all(), set.layout.getOvergrowth(), seed);
        return new SiteDrawing.Drawn(baked, caves(data, mouths));
    }

    private void enclose(int x, int y, int z, Excavation.Side side, boolean walled) {
        if (y > surface || topped && y == surface) {
            return;
        }
        if (!walled && y < surface && isCleft(world(x, middleX), y, world(z, middleZ))) {
            object.site().put(x, y, z, materials.rock());
            return;
        }
        BuildBlock block = y == surface ? materials.trim() : switch (side) {
            case FLOOR -> materials.floor();
            case CEILING -> materials.ceiling();
            case WALL -> materials.wall();
        };
        double strength = walled && side != Excavation.Side.FLOOR && y < surface && !rock.isDam(x, y, z)
                ? patches(world(x, middleX), y, world(z, middleZ), BROKEN_PATCH, BROKEN_SALT) / BROKEN : 1;
        if (strength < set.decay * FALLEN && side == Excavation.Side.WALL && rock.isBeside(x, y, z) && !isSecret(world(x, middleX), world(z, middleZ))) {
            fallen.add(new int[]{x, y, z});
        }
        (walled && strength >= set.decay ? object : seals).site().put(x, y, z, block);
    }

    /** Whether a secret room lies there, whose walls have no holes. */
    private boolean isSecret(int x, int z) {
        return map.rooms().stream().anyMatch(room -> room.isSecret() && room.walls().contains(x, z));
    }

    /** Whether the rock there belongs to a cleft the theme has a material for. */
    private boolean isCleft(int x, int y, int z) {
        return materials.hasRock() && map.links().stream().anyMatch(link -> link.chasm() != null && link.chasm().contains(x, y, z));
    }

    /** Leaves a hole in a wall, unless something was built there or hangs on it, or it would let daylight in. */
    private void knockOut(int[] stone) {
        if (object.site().has(stone[0], stone[1], stone[2]) || !set.context.reach().grown(-1).contains(world(stone[0], middleX), world(stone[2], middleZ))) {
            return;
        }
        for (int[] step : Excavation.AROUND) {
            if (set.terrain.ground(world(stone[0] + step[0], middleX), world(stone[2] + step[2], middleZ)) <= stone[1] + 1) {
                return;
            }
            if (object.site().has(stone[0] + step[0], stone[1] + step[1], stone[2] + step[2]) && rock.isOpen(stone[0] + step[0], stone[1] + step[1], stone[2] + step[2])) {
                return;
            }
        }
        rock.open(stone[0], stone[1], stone[2], false);
        for (int[] step : Excavation.AROUND) {
            if (rock.isLoose(stone[0] + step[0], stone[1] + step[1], stone[2] + step[2])) {
                rock.close(stone[0], stone[1], stone[2]);
                return;
            }
        }
        object.site().clear(stone[0], stone[1], stone[2]);
        seals.site().clear(stone[0], stone[1], stone[2]);
        for (int[] step : Excavation.AROUND) {
            int x = stone[0] + step[0];
            int y = stone[1] + step[1];
            int z = stone[2] + step[2];
            if (!rock.isOpen(x, y, z) && !rock.isKept(x, y, z) && !object.site().has(x, y, z)) {
                seals.site().put(x, y, z, materials.wall());
            }
        }
    }

    private CaveWorks caves(IrisData data, List<CaveWorks.Mouth> mouths) {
        List<CaveWorks.Seal> sealed = new ArrayList<>();
        List<DungeonRoom> rough = map.rooms().stream().filter(room -> room.isBuilt() && room.isRough()).toList();
        List<List<CaveWorks.Seal>> floors = new ArrayList<>();
        rough.forEach(room -> floors.add(new ArrayList<>()));
        seals.paint(data, materials.all(), seed + SEAL_SALT, (x, y, z, state) -> {
            CaveWorks.Seal seal = new CaveWorks.Seal(world(x, middleX), y, world(z, middleZ), state);
            int room = object.site().has(x, y, z) ? rough.size() : 0;
            while (room < rough.size() && !(rough.get(room).floor() == y && rough.get(room).walls().contains(seal.x(), seal.z()))) {
                room++;
            }
            (room < rough.size() ? floors.get(room) : sealed).add(seal);
        });
        if (mouths.isEmpty()) {
            return new CaveWorks(sealed, floors, List.of(), null);
        }
        DrawnObject step = new DrawnObject(null, 0);
        step.site().put(0, 0, 0, materials.floor());
        List<CaveWorks> works = new ArrayList<>();
        step.paint(data, materials.all(), seed, (x, y, z, state) -> works.add(new CaveWorks(sealed, floors, mouths, state)));
        return works.isEmpty() ? new CaveWorks(sealed, floors, List.of(), null) : works.getFirst();
    }

    private static int world(int offset, int middle) {
        return offset + middle;
    }

    @Override
    public void open(int x, int y, int z, boolean walled) {
        if (y <= surface) {
            rock.open(x - middleX, y, z - middleZ, walled);
        }
    }

    /** Hollows out what a fluid goes into. */
    void flood(int x, int y, int z, boolean walled) {
        open(x, y, z, walled);
        rock.flood(x - middleX, y, z - middleZ);
    }

    boolean isLoose(int x, int y, int z) {
        return rock.isLoose(x - middleX, y, z - middleZ);
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return rock.isOpen(x - middleX, y, z - middleZ);
    }

    @Override
    public void keep(int x, int y, int z) {
        rock.keep(x - middleX, y, z - middleZ);
    }

    @Override
    public boolean isKept(int x, int y, int z) {
        return rock.isKept(x - middleX, y, z - middleZ);
    }

    @Override
    public void put(int x, int y, int z, BuildBlock block) {
        object.site().put(x - middleX, y, z - middleZ, block);
    }

    /** Takes away what an object left in some blocks above each other. */
    void empty(int x, int y, int z, int height) {
        for (int up = 0; up < height; up++) {
            object.site().clear(x - middleX, y + up, z - middleZ);
        }
    }

    /** Where blocks are put in world positions. */
    BuildSite site() {
        return new RockSite(object.site(), rock).movedBy(-middleX, 0, -middleZ);
    }

    /** The furniture of the contents meant for an area, as far as they go there. */
    List<RoomFurniture> furniture(DungeonArea area, double zone) {
        List<RoomFurniture> furniture = new ArrayList<>();
        for (IrisDungeonContent content : set.layout.getContents()) {
            if (content.getArea() == area && PieceDraw.isInZone(content.getZone(), zone)) {
                furniture.addAll(content.getFurniture());
            }
        }
        return furniture;
    }

    boolean isBuilt(int x, int y, int z) {
        return object.site().has(x - middleX, y, z - middleZ);
    }

    /** Whether something was built there that is no full block, so nothing hangs from it. */
    boolean isCut(int x, int y, int z) {
        return isBuilt(x, y, z) && !object.site().isUncut(x - middleX, y, z - middleZ);
    }

    /** Replaces a block of the hull; open space stays open. */
    void inlay(int x, int y, int z, BuildBlock block) {
        if (!isOpen(x, y, z) && !isKept(x, y, z)) {
            put(x, y, z, block);
        }
    }

    /** A value from 0 to 1 for the block, the same every time. */
    double roll(int x, int y, int z, long salt) {
        return PartNoise.hash(x, y, z, seed + salt);
    }

    double patches(int x, int y, int z, int size, long salt) {
        return PartNoise.patches(x, y, z, size, seed + salt);
    }

    /** Rounds the edge between a wall and the ceiling with stairs upside down, corners included. */
    void cornice(int x, int y, int z, Solid solid) {
        cornice(x, y, z, solid, false);
    }

    /** @param rib whether it is part of a band of trim across the ceiling */
    void cornice(int x, int y, int z, Solid solid, boolean rib) {
        Turn turn = turn(x, y, z, solid);
        if (turn != null) {
            put(x, y, z, rib ? materials.rib(turn.facing, turn.shape) : materials.cornice(turn.facing, turn.shape));
        }
    }

    /** A step of stairs that go down into something from all sides, corners included. */
    void step(int x, int y, int z, Solid higher) {
        Turn turn = turn(x, y, z, higher);
        put(x, y, z, turn == null ? materials.floorSlab() : materials.steps(turn.facing, turn.shape));
    }

    /** How a stair leans on what is solid beside it; null where none fits. */
    private static Turn turn(int x, int y, int z, Solid solid) {
        BlockFace facing = null;
        String shape = "straight";
        int walls = 0;
        for (BlockFace side : DungeonFloor.SIDES) {
            if (!solid.at(x + side.stepX(), y, z + side.stepZ())) {
                continue;
            }
            walls++;
            BlockFace left = side.turned(-1);
            boolean corner = solid.at(x + left.stepX(), y, z + left.stepZ());
            if (facing == null || corner) {
                facing = side;
                shape = corner ? "inner_left" : "straight";
            }
        }
        if (walls == 0) {
            for (BlockFace side : DungeonFloor.SIDES) {
                BlockFace left = side.turned(-1);
                if (solid.at(x + side.stepX() + left.stepX(), y, z + side.stepZ() + left.stepZ())) {
                    if (facing != null) {
                        return null;
                    }
                    facing = side;
                    shape = "outer_left";
                }
            }
        }
        return facing == null || walls > 2 || walls == 2 && "straight".equals(shape) ? null : new Turn(facing, shape);
    }

    private record Turn(BlockFace facing, String shape) {
    }

    interface Solid {
        boolean at(int x, int y, int z);
    }
}
