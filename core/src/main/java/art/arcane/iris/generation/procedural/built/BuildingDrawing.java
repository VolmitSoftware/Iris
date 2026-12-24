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
import java.util.TreeMap;

/** Places the blocks of a planned building. */
final class BuildingDrawing {
    private static final int CHIMNEY_ABOVE_ROOF = 2;

    private final BuildingStyle style;
    private final BuildingPlan plan;
    private final Mason mason;
    private final RNG rng;
    private final List<RoofDrawing> roofs = new ArrayList<>();
    /** Cuts the windows under the roofs, once every roof that could hide one is there. */
    private final List<Runnable> gables = new ArrayList<>();
    private int highestY;

    BuildingDrawing(BuildingStyle style, BuildingPlan plan, Mason mason, RNG rng) {
        this.style = style;
        this.plan = plan;
        this.mason = mason;
        this.rng = rng;
    }

    BuildBox draw() {
        List<StoreyPlan> storeys = plan.storeys();
        if (plan.basement() != null) {
            drawBasement(plan.basement());
        }
        drawFoundation(plan.ground());
        for (StoreyPlan storey : storeys) {
            StoreyPlan above = storey.level() + 1 < storeys.size() ? storeys.get(storey.level() + 1) : null;
            drawFloor(storey);
            drawWalls(storey);
            drawInnerWalls(storey);
            drawTop(storey, above);
        }
        drawRoofs();
        FacadeDrawing facade = new FacadeDrawing(style, plan, mason, rng);
        facade.draw();
        for (int index = 0; index < plan.flights().size(); index++) {
            drawFlight(plan.flights().get(index), index == 0 ? null : plan.flights().get(index - 1));
        }
        if (plan.hearth() != null) {
            drawHearth(plan.hearth());
        }
        if (plan.basement() != null) {
            new FurniturePlacer(plan.basement(), mason, rng).furnish();
        }
        for (StoreyPlan storey : storeys) {
            new FurniturePlacer(storey, mason, rng).furnish();
        }
        mason.corners(corners());
        if (plan.basement() != null) {
            spareWayDown(plan.basement(), plan.flights().getFirst());
        }
        BuildBox plot = plan.sizes().plot();
        int lowestY = plan.basement() == null ? -1 : plan.basement().floorY();
        return new BuildBox(plot.minX(), lowestY, plot.minZ(), plot.maxX(), Math.max(highestY, lowestY), plot.maxZ());
    }

    /** The tops of the outside corners of the tallest wings, or of the middle of every side where a wing has none. */
    private List<int[]> corners() {
        int tallest = plan.outline().wings().stream().filter(wing -> !wing.isAddition()).mapToInt(BuildingWing::storeys).max().orElse(1);
        StoreyPlan top = plan.storeys().get(tallest - 1);
        List<int[]> corners = new ArrayList<>();
        for (BuildingWing wing : plan.wingsAt(tallest - 1)) {
            if (wing.isAddition()) {
                continue;
            }
            int middleX = (wing.minX() + wing.maxX()) / 2;
            int middleZ = (wing.minZ() + wing.maxZ()) / 2;
            int[][] spots = wing.isSquare()
                    ? new int[][]{{wing.minX(), wing.minZ()}, {wing.maxX(), wing.minZ()}, {wing.minX(), wing.maxZ()}, {wing.maxX(), wing.maxZ()}}
                    : new int[][]{{middleX, wing.minZ()}, {wing.maxX(), middleZ}, {middleX, wing.maxZ()}, {wing.minX(), middleZ}};
            for (int[] spot : spots) {
                if (top.isWall(spot[0], spot[1])) {
                    corners.add(new int[]{spot[0], top.ceilingY(), spot[1]});
                }
            }
        }
        return corners;
    }

    /** Keeps the floor from the front door to the stairs over a cellar, those stairs, and the doorways and arrivals down there. */
    private void spareWayDown(StoreyPlan basement, StairFlight flight) {
        StoreyPlan ground = plan.ground();
        List<int[]> way = new ArrayList<>(ground.way(ground.startX(), ground.startZ(), flight.landingX(), flight.landingZ()));
        WallRun front = plan.door().run();
        for (int position = plan.door().start(); position <= plan.door().end(); position++) {
            way.add(new int[]{front.insideX(position), front.insideZ(position)});
        }
        for (int[] spot : way) {
            mason.spare(spot[0], ground.floorY(), spot[1]);
        }
        for (int up = 1; up <= flight.climb(); up++) {
            StairFlight.Step step = flight.steps().get(flight.ladder() ? 0 : Math.min(up, flight.steps().size()) - 1);
            int y = flight.lowerFloorY() + up;
            mason.spare(step.x(), y, step.z());
            if (flight.ladder()) {
                mason.spare(step.x() + step.up().stepX(), y, step.z() + step.up().stepZ());
            } else {
                mason.spare(step.x(), y - 1, step.z());
            }
        }
        mason.spare(flight.entryX(), basement.floorY(), flight.entryZ());
        for (StoreyPlan.InnerDoor door : basement.innerDoors()) {
            for (int side = -1; side <= 1; side++) {
                mason.spare(door.x() + side * door.through().stepX(), basement.floorY(), door.z() + side * door.through().stepZ());
            }
        }
    }

    private void drawBasement(StoreyPlan basement) {
        basement.shell().each((x, z, value) -> {
            if (value == StoreyPlan.OPEN_AIR) {
                return;
            }
            mason.full(x, basement.floorY(), z, BuildRole.FOUNDATION);
            for (int y = basement.floorY() + 1; y < basement.ceilingY(); y++) {
                if (value == StoreyPlan.WALL) {
                    mason.full(x, y, z, BuildRole.FOUNDATION);
                } else {
                    mason.air(x, y, z);
                }
            }
        });
        drawInnerWalls(basement);
    }

    /** Walls reach one block into the ground, and a raised floor stands on solid ground rather than over a gap. */
    private void drawFoundation(StoreyPlan ground) {
        ground.shell().each((x, z, value) -> {
            if (value == StoreyPlan.OPEN_AIR) {
                return;
            }
            int lowestY = value == StoreyPlan.WALL ? -1 : 0;
            if (value == StoreyPlan.INSIDE && plan.basement() != null && plan.basement().shell().get(x, z) != StoreyPlan.OPEN_AIR) {
                return;
            }
            for (int y = lowestY; y < ground.floorY() + (value == StoreyPlan.WALL ? 1 : 0); y++) {
                mason.full(x, y, z, BuildRole.FOUNDATION);
            }
        });
    }

    private void drawFloor(StoreyPlan storey) {
        storey.shell().each((x, z, value) -> {
            if (value != StoreyPlan.INSIDE) {
                return;
            }
            if (!storey.isHole(x, z)) {
                mason.full(x, storey.floorY(), z, BuildRole.FLOOR);
            } else {
                mason.air(x, storey.floorY(), z);
            }
            for (int y = storey.floorY() + 1; y < storey.ceilingY(); y++) {
                mason.air(x, y, z);
            }
        });
    }

    private void drawWalls(StoreyPlan storey) {
        BuildRole wall = storey.level() > 0 ? BuildRole.UPPER : BuildRole.WALL;
        storey.shell().each((x, z, value) -> {
            if (value == StoreyPlan.WALL) {
                for (int y = storey.floorY() + (storey.level() > 0 ? 0 : 1); y < storey.ceilingY(); y++) {
                    mason.full(x, y, z, wall);
                }
            }
        });
    }

    private void drawInnerWalls(StoreyPlan storey) {
        BuildRole role = storey.level() < 0 ? BuildRole.FOUNDATION : BuildRole.INNER;
        storey.shell().each((x, z, value) -> {
            int room = value == StoreyPlan.INSIDE ? storey.roomAt(x, z) : StoreyPlan.NO_ROOM;
            if (room == StoreyPlan.INNER_WALL || room == StoreyPlan.DOORWAY) {
                for (int y = storey.floorY() + (room == StoreyPlan.DOORWAY ? 3 : 1); y < storey.ceilingY(); y++) {
                    mason.full(x, y, z, role);
                }
            }
        });
        for (StoreyPlan.InnerDoor door : storey.innerDoors()) {
            if (door.leaf()) {
                mason.door(door.x(), storey.floorY() + 1, door.z(), BuildRole.DOOR, door.through(), false);
            }
        }
    }

    /** Closes a floor above: with the next floor where there is one, with a ceiling elsewhere, and a band over the walls. */
    private void drawTop(StoreyPlan storey, StoreyPlan above) {
        int y = storey.ceilingY();
        storey.shell().each((x, z, value) -> {
            int over = above == null ? StoreyPlan.OPEN_AIR : above.shell().get(x, z);
            if (value == StoreyPlan.OPEN_AIR || over == StoreyPlan.INSIDE) {
                return;
            }
            if (value == StoreyPlan.INSIDE && plan.outline().isBuiltAgainst(x, z)) {
                mason.full(x, y, z, BuildRole.WALL);
                return;
            }
            if (value == StoreyPlan.INSIDE && over == StoreyPlan.OPEN_AIR && style.openRoof() && !hasFlatRoof(storey, x, z)) {
                boolean beam = isBeamLine(storey, x, z);
                if (beam) {
                    mason.beam(x, y, z, BuildRole.FRAME, beamWay(x, z));
                } else {
                    mason.air(x, y, z);
                }
                return;
            }
            if (value == StoreyPlan.INSIDE && above != null && wingAt(storey, x, z).storeys() > storey.level() + 1) {
                // The ledge an upper floor leaves when it steps in.
                mason.full(x, y, z, BuildRole.TRIM);
                return;
            }
            mason.full(x, y, z, value == StoreyPlan.WALL ? storey.level() + 1 > 0 && above != null ? BuildRole.UPPER : BuildRole.WALL : BuildRole.FLOOR);
        });
    }

    /** Whether the wing over the spot has a flat roof. */
    private boolean hasFlatRoof(StoreyPlan storey, int x, int z) {
        return style.roofOf(wingAt(storey, x, z), plan.outline()).shape() == RoofShape.FLAT;
    }

    private BuildingWing wingAt(StoreyPlan storey, int x, int z) {
        for (BuildingWing wing : plan.wingsAt(storey.level())) {
            if (wing.contains(x, z)) {
                return wing;
            }
        }
        return plan.outline().wings().getFirst();
    }

    private boolean isBeamLine(StoreyPlan storey, int x, int z) {
        BuildingWing wing = wingAt(storey, x, z);
        return wing.isSquare() && (wing.ridgeEastWest() ? plan.lines().hasX(x) : plan.lines().hasZ(z));
    }

    private BlockFace beamWay(int x, int z) {
        return wingAt(plan.storeys().getLast(), x, z).ridgeEastWest() ? BlockFace.SOUTH : BlockFace.EAST;
    }

    /** The roofs of the wings from the lowest up, then those of what is built against them. */
    private void drawRoofs() {
        TreeMap<Integer, List<BuildingWing>> byHeight = new TreeMap<>();
        for (BuildingWing wing : plan.outline().wings()) {
            if (!wing.isAddition()) {
                byHeight.computeIfAbsent(wing.storeys(), ignored -> new ArrayList<>()).add(wing);
            }
        }
        byHeight.forEach((storeys, ignored) -> drawRoof(storeys, BuildingWing.Kind.WING));
        for (BuildingWing wing : plan.outline().wings()) {
            if (wing.isAddition()) {
                drawRoof(wing.storeys(), wing.kind());
            }
        }
        gables.forEach(Runnable::run);
    }

    /** The roof over the wings of a kind that end after {@code storeys} floors. */
    private void drawRoof(int storeys, BuildingWing.Kind kind) {
        StoreyPlan top = plan.storeys().get(storeys - 1);
        List<BuildingWing> standing = plan.wingsAt(storeys - 1);
        List<BuildingWing> wings = standing.stream().filter(wing -> wing.storeys() == storeys && wing.kind() == kind).toList();
        boolean main = kind == BuildingWing.Kind.WING && plan.outline().main().storeys() == storeys;
        RoofStyle look = style.roofOf(wings.getFirst(), plan.outline());
        int firstY = top.ceilingY() + 1;
        RoofDrawing roof = new RoofDrawing(mason, plan.sizes().plot(), look);
        for (BuildingWing wing : wings) {
            roof.add(roofOf(wing, standing, wings, firstY));
        }
        StoreyPlan taller = plan.storeys().size() > storeys ? plan.storeys().get(storeys) : null;
        int tallestY = plan.storeys().getLast().ceilingY();
        boolean leaning = kind == BuildingWing.Kind.LEAN_TO;
        roof.draw((x, y, z) -> taller != null && y <= tallestY && taller.shell().get(x, z) != StoreyPlan.OPEN_AIR
                || leaning && (mason.has(x, y, z) || isMainAbove(storeys, x, z)));
        List<int[]> posts = new ArrayList<>();
        if (style.frame() == BuildingFrame.TIMBER) {
            for (WallRun run : top.runs()) {
                for (int post : run.posts(plan.lines())) {
                    posts.add(new int[]{run.x(post), run.z(post)});
                }
            }
        }
        BuildingWing first = wings.getFirst();
        roof.closeGables((x, z) -> leaning ? first.isEdge(x, z) && !isMainAbove(storeys, x, z)
                : covers(wings, x, z) && (top.isWall(x, z) || plan.outline().isBuiltAgainst(x, z)), firstY, posts);
        if (style.windows().chance() > 0) {
            for (BuildingWing wing : wings) {
                gables.add(() -> openGables(wing, top, roof, look, firstY));
            }
        }
        if (main && plan.sizes().dormers()) {
            new DormerDrawing(mason, roof, style.frame() == BuildingFrame.TIMBER, plan.hearth())
                    .draw(roofOf(standing.getFirst(), standing, wings, firstY), plan.sizes().plot());
        }
        if (style.openRoof()) {
            top.shell().each((x, z, value) -> {
                boolean open = value == StoreyPlan.INSIDE && (taller == null || taller.shell().get(x, z) == StoreyPlan.OPEN_AIR) && !plan.outline().isBuiltAgainst(x, z);
                for (int y = firstY; open && y < roof.undersideY(x, z); y++) {
                    mason.air(x, y, z);
                }
            });
        }
        highestY = Math.max(highestY, roof.highestY());
        roofs.add(roof);
    }

    /** Puts a window in the wall under each end of the roof that is high enough for one. */
    private void openGables(BuildingWing wing, StoreyPlan top, RoofDrawing roof, RoofStyle look, int firstY) {
        if (look.shape() != RoofShape.GABLE && look.shape() != RoofShape.GAMBREL || !wing.isSquare()) {
            return;
        }
        boolean eastWest = wing.ridgeEastWest();
        int least = eastWest ? wing.minZ() : wing.minX();
        int most = eastWest ? wing.maxZ() : wing.maxX();
        for (int end : eastWest ? new int[]{wing.minX(), wing.maxX()} : new int[]{wing.minZ(), wing.maxZ()}) {
            int width = (most - least + 1) % 2 == 0 ? 2 : 1;
            int start = least + (most - least + 1 - width) / 2;
            int undersideY = Integer.MAX_VALUE;
            boolean open = true;
            for (int at = start; at < start + width; at++) {
                int x = eastWest ? end : at;
                int z = eastWest ? at : end;
                int outsideX = x + (eastWest ? end == wing.minX() ? -1 : 1 : 0);
                int outsideZ = z + (eastWest ? 0 : end == wing.minZ() ? -1 : 1);
                undersideY = Math.min(undersideY, roof.undersideY(x, z));
                open &= top.isWall(x, z) && top.shell().get(outsideX, outsideZ) == StoreyPlan.OPEN_AIR && !isChimney(outsideX, outsideZ);
            }
            int height = Math.min(2, undersideY - firstY - 2);
            for (int at = start; at < start + width; at++) {
                height = Math.min(height, openRows(eastWest ? end : at, firstY + 1, eastWest ? at : end, eastWest));
            }
            for (int at = start; open && height > 0 && at < start + width; at++) {
                for (int y = firstY + 1; y <= firstY + height; y++) {
                    mason.put(eastWest ? end : at, y, eastWest ? at : end, BuildRole.WINDOW, BlockShape.of(BlockForm.PANE));
                }
            }
        }
    }

    /** How many blocks of wall from {@code y} up have nothing before or behind them. */
    private int openRows(int x, int y, int z, boolean facesEastWest) {
        int rows = 0;
        int stepX = facesEastWest ? 1 : 0;
        int stepZ = facesEastWest ? 0 : 1;
        while (rows < 2 && !mason.has(x + stepX, y + rows, z + stepZ) && !mason.has(x - stepX, y + rows, z - stepZ)) {
            rows++;
        }
        return rows;
    }

    private boolean isChimney(int x, int z) {
        BuildingPlan.Hearth hearth = plan.hearth();
        return hearth != null && hearth.run().outsideX(hearth.position()) == x && hearth.run().outsideZ(hearth.position()) == z;
    }

    /** Whether the main wing goes on above {@code storeys} floors at the spot, as another floor or as its roof. */
    private boolean isMainAbove(int storeys, int x, int z) {
        BuildingWing main = plan.outline().main();
        return main.storeys() == storeys ? main.contains(x, z) : plan.storeys().get(storeys).shell().get(x, z) != StoreyPlan.OPEN_AIR;
    }

    private static boolean covers(List<BuildingWing> wings, int x, int z) {
        return wings.stream().anyMatch(wing -> wing.contains(x, z));
    }

    /** The stretch of roof over a wing. Where it joins a wing as tall, it runs on into that wing's slope, so the two meet in a valley. */
    private static RoofWing roofOf(BuildingWing wing, List<BuildingWing> standing, List<BuildingWing> level, int firstY) {
        int minZ = wing.minZ();
        int maxZ = wing.maxZ();
        boolean openNorth = wing.joinsNorth() && standing.stream().anyMatch(other -> other != wing && other.maxZ() == wing.minZ());
        boolean openSouth = wing.joinsSouth() && standing.stream().anyMatch(other -> other != wing && other.minZ() == wing.maxZ());
        for (BuildingWing other : level) {
            if (other == wing || wing.isAddition() || !other.ridgeEastWest() || wing.ridgeEastWest()) {
                continue;
            }
            boolean wider = wing.width() > other.depth();
            if (wing.joinsNorth() && other.maxZ() == wing.minZ()) {
                minZ = wider ? other.minZ() : (other.minZ() + other.maxZ() + 1) / 2;
                openNorth = !wider;
            }
            if (wing.joinsSouth() && other.minZ() == wing.maxZ()) {
                maxZ = wider ? other.maxZ() : (other.minZ() + other.maxZ()) / 2;
                openSouth = !wider;
            }
        }
        return new RoofWing(wing.minX(), minZ, wing.maxX(), maxZ, firstY, wing.ridgeEastWest(), wing.shape(), openNorth, openSouth,
                wing.kind() == BuildingWing.Kind.LEAN_TO ? wing.against() : null);
    }

    private void drawFlight(StairFlight flight, StairFlight below) {
        if (flight.ladder()) {
            StairFlight.Step ladder = flight.steps().getFirst();
            for (int y = flight.lowerFloorY() + 1; y <= flight.lowerFloorY() + flight.climb(); y++) {
                mason.exact(ladder.x(), y, ladder.z(), BuildRole.FURNITURE, "minecraft:ladder", BlockShape.facing(BlockForm.FULL, ladder.up().opposite()));
            }
            return;
        }
        for (int index = 0; index < flight.steps().size(); index++) {
            StairFlight.Step step = flight.steps().get(index);
            int y = flight.lowerFloorY() + 1 + index;
            mason.stairs(step.x(), y, step.z(), BuildRole.FURNITURE, step.up());
            if (index == 0 || flight.sameWay(below)) {
                continue;
            }
            if (index == 1) {
                mason.full(step.x(), y - 1, step.z(), BuildRole.FURNITURE);
            } else {
                mason.stairsUnder(step.x(), y - 1, step.z(), BuildRole.FURNITURE, step.up().opposite());
            }
        }
    }

    private void drawHearth(BuildingPlan.Hearth hearth) {
        WallRun run = hearth.run();
        int position = hearth.position();
        StoreyPlan ground = plan.ground();
        int floorY = ground.floorY();
        for (int side = -1; side <= 1; side++) {
            int x = run.x(position + side);
            int z = run.z(position + side);
            boolean wall = position + side >= 0 && position + side < run.length();
            for (int y = floorY + 1; wall && y <= floorY + 3; y++) {
                mason.full(x, y, z, BuildRole.CHIMNEY);
            }
            for (int y = -1; wall && y <= floorY + 3; y++) {
                mason.full(run.outsideX(position + side), y, run.outsideZ(position + side), BuildRole.CHIMNEY);
            }
        }
        BlockFace along = run.along();
        for (int side = -1; side <= 1; side += 2) {
            if (position + side >= 0 && position + side < run.length()) {
                mason.stairs(run.outsideX(position + side), floorY + 3, run.outsideZ(position + side), BuildRole.CHIMNEY,
                        side < 0 ? along : along.opposite());
            }
        }
        mason.exact(run.x(position), floorY + 1, run.z(position), BuildRole.CHIMNEY, "minecraft:campfire",
                BlockShape.facing(BlockForm.FULL, run.out().opposite()));
        mason.stairsUnder(run.x(position), floorY + 2, run.z(position), BuildRole.CHIMNEY, run.out());
        int outsideX = run.outsideX(position);
        int outsideZ = run.outsideZ(position);
        int roofY = floorY + 3;
        for (RoofDrawing roof : roofs) {
            for (int stepX = -1; stepX <= 1; stepX++) {
                for (int stepZ = -1; stepZ <= 1; stepZ++) {
                    roofY = Math.max(roofY, roof.topY(outsideX + stepX, outsideZ + stepZ));
                }
            }
        }
        int topY = roofY + CHIMNEY_ABOVE_ROOF;
        for (int y = floorY + 4; y <= topY; y++) {
            mason.full(outsideX, y, outsideZ, BuildRole.CHIMNEY);
        }
        mason.put(outsideX, topY + 1, outsideZ, BuildRole.CHIMNEY, BlockShape.of(BlockForm.WALL));
        highestY = Math.max(highestY, topY + 1);
    }
}
