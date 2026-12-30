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
    private final RNG furnishings;
    private final List<RoofDrawing> roofs = new ArrayList<>();
    /** Cuts the windows under the roofs, once every roof that could hide one is there. */
    private final List<Runnable> gables = new ArrayList<>();
    private int highestY;

    BuildingDrawing(BuildingStyle style, BuildingPlan plan, Mason mason, RNG rng, RNG furnishings) {
        this.style = style;
        this.plan = plan;
        this.mason = mason;
        this.rng = rng;
        this.furnishings = furnishings;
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
            new FurniturePlacer(plan.basement(), mason, furnishings).furnish();
        }
        for (StoreyPlan storey : storeys) {
            new FurniturePlacer(storey, mason, furnishings).furnish();
        }
        if (plan.attic() != null) {
            new FurniturePlacer(plan.attic(), mason, furnishings).furnish();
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
        FloorGrid shell = plan.shellUnderRoof(top);
        for (BuildingWing wing : plan.wingsUnderRoof(tallest - 1)) {
            if (wing.isAddition()) {
                continue;
            }
            int middleX = (wing.minX() + wing.maxX()) / 2;
            int middleZ = (wing.minZ() + wing.maxZ()) / 2;
            int[][] spots = wing.isSquare()
                    ? new int[][]{{wing.minX(), wing.minZ()}, {wing.maxX(), wing.minZ()}, {wing.minX(), wing.maxZ()}, {wing.maxX(), wing.maxZ()}}
                    : new int[][]{{middleX, wing.minZ()}, {wing.maxX(), middleZ}, {middleX, wing.maxZ()}, {wing.minX(), middleZ}};
            for (int[] spot : spots) {
                if (shell.get(spot[0], spot[1]) == StoreyPlan.WALL) {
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
                    mason.room(x, y, z);
                }
            }
        });
        drawInnerWalls(basement);
    }

    /** Walls reach one block into the ground, and a raised floor stands on solid ground rather than over a gap. */
    private void drawFoundation(StoreyPlan ground) {
        FloorGrid outline = plan.layers() == null ? ground.shell() : plan.layers().at(ground.floorY());
        outline.each((x, z, covered) -> {
            if (covered == StoreyPlan.OPEN_AIR) {
                return;
            }
            int value = ground.isInside(x, z) ? StoreyPlan.INSIDE : StoreyPlan.WALL;
            int lowestY = value == StoreyPlan.WALL ? -1 : 0;
            if (value == StoreyPlan.INSIDE && plan.basement() != null && plan.basement().shell().get(x, z) != StoreyPlan.OPEN_AIR) {
                return;
            }
            boolean overCellar = plan.basement() != null && plan.basement().isInside(x, z);
            for (int y = overCellar ? ground.floorY() : lowestY; y < ground.floorY() + (value == StoreyPlan.WALL ? 1 : 0); y++) {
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
                mason.room(x, y, z);
            }
        });
    }

    private void drawWalls(StoreyPlan storey) {
        BuildRole wall = storey.level() > 0 ? BuildRole.UPPER : BuildRole.WALL;
        for (int height = storey.level() > 0 ? 0 : 1; height < storey.height(); height++) {
            int y = storey.floorY() + height;
            (plan.layers() == null ? storey.shell() : plan.layers().at(y)).each((x, z, value) -> {
                if (value != StoreyPlan.OPEN_AIR && !storey.isInside(x, z) && !isRoomBelow(storey, x, y, z)) {
                    mason.full(x, y, z, wall);
                }
            });
        }
    }

    /** Whether a room of the floor below ends right under the spot, which its own ceiling closes. */
    private boolean isRoomBelow(StoreyPlan storey, int x, int y, int z) {
        return plan.layers() != null && y == storey.floorY() && storey.level() > 0 && plan.storeys().get(storey.level() - 1).isInside(x, z);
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
        FloorGrid shell = plan.shellUnderRoof(storey);
        shell.each((x, z, covered) -> {
            int value = plan.layers() == null || covered == StoreyPlan.WALL ? covered : storey.isInside(x, z) ? StoreyPlan.INSIDE : covered == StoreyPlan.OPEN_AIR ? covered : StoreyPlan.WALL;
            int over = above == null ? StoreyPlan.OPEN_AIR : above.shell().get(x, z);
            if (value == StoreyPlan.OPEN_AIR || over == StoreyPlan.INSIDE) {
                return;
            }
            if (value == StoreyPlan.INSIDE && plan.outline().isBuiltAgainst(x, z)) {
                mason.full(x, y, z, BuildRole.WALL);
                return;
            }
            if (value == StoreyPlan.INSIDE && above != null && wingAt(storey, x, z).storeys() > storey.level() + 1) {
                // The ledge an upper floor leaves when it steps in, or a room under the thick of a leaning wall.
                mason.full(x, y, z, plan.layers() == null ? BuildRole.TRIM : BuildRole.FLOOR);
                return;
            }
            if (value == StoreyPlan.INSIDE && over == StoreyPlan.OPEN_AIR && isOpenToRoof() && !hasFlatRoof(storey, x, z)) {
                boolean beam = isBeamLine(storey, x, z);
                if (beam) {
                    mason.beam(x, y, z, BuildRole.FRAME, beamWay(x, z));
                } else {
                    mason.air(x, y, z);
                }
                return;
            }
            mason.full(x, y, z, value == StoreyPlan.WALL ? storey.level() + 1 > 0 && above != null ? BuildRole.UPPER : BuildRole.WALL : BuildRole.FLOOR);
        });
    }

    private boolean isOpenToRoof() {
        return style.openRoof() && plan.attic() == null;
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
        return wing.isSquare() && (wing.ridgeEastWest() ? storey.lines().hasX(x) : storey.lines().hasZ(z));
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
        roofs.forEach(roof -> roof.closeNotches((x, z) -> covers(plan.outline().wings(), x, z), roofs));
        gables.forEach(Runnable::run);
    }

    /** The roof over the wings of a kind that end after {@code storeys} floors. */
    private void drawRoof(int storeys, BuildingWing.Kind kind) {
        StoreyPlan top = plan.storeys().get(storeys - 1);
        FloorGrid shell = plan.shellUnderRoof(top);
        List<BuildingWing> standing = plan.wingsUnderRoof(storeys - 1);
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
        roof.draw(plan.layers() != null ? (x, y, z) -> plan.isBeforeOriel(x, y, z) || (y < top.ceilingY() ? plan.layers().covers(x, y, z) : plan.layers().isTaller(storeys, x, y, z))
                : (x, y, z) -> plan.isBeforeOriel(x, y, z) || taller != null && y <= tallestY && (taller.shell().get(x, z) != StoreyPlan.OPEN_AIR || isInHigherFloor(storeys, x, y, z))
                || leaning && (mason.has(x, y, z) || isMainAbove(storeys, x, z)),
                (x, y, z) -> !covers(wings, x, z) && (mason.isUncut(x, y, z) || roofs.stream().anyMatch(lower -> lower.isAt(x, y, z))));
        List<int[]> posts = new ArrayList<>();
        if (style.frame() == BuildingFrame.TIMBER) {
            for (WallRun run : plan.layers() == null ? top.runs() : plan.layers().runsAt(top.ceilingY())) {
                for (int post : run.posts(top.lines())) {
                    posts.add(new int[]{run.x(post), run.z(post)});
                }
            }
        }
        if (main) {
            drawOrielRoofs(top, standing, roof, look);
        }
        BuildingWing first = wings.getFirst();
        roof.closeGables((x, z) -> leaning ? first.isEdge(x, z) && !isMainAbove(storeys, x, z)
                : covers(wings, x, z) && (shell.get(x, z) == StoreyPlan.WALL || plan.outline().isBuiltAgainst(x, z)), firstY, posts);
        if (main && plan.attic() != null) {
            AtticDrawing.draw(plan.attic(), roof, mason);
        }
        if (style.windows().chance() > 0) {
            for (BuildingWing wing : wings) {
                gables.add(() -> openGables(wing, shell, roof, look, firstY));
            }
        }
        if (isOpenToRoof()) {
            top.shell().each((x, z, value) -> {
                boolean open = value == StoreyPlan.INSIDE && shell.get(x, z) == StoreyPlan.INSIDE && (taller == null || taller.shell().get(x, z) == StoreyPlan.OPEN_AIR)
                        && !plan.outline().isBuiltAgainst(x, z);
                for (int y = firstY; open && y < roof.undersideY(x, z); y++) {
                    mason.air(x, y, z);
                }
            });
        }
        if (!leaning) {
            roof.closeSteps((x, z) -> covers(wings, x, z) && shell.get(x, z) != StoreyPlan.OPEN_AIR, firstY);
        }
        if (main && plan.sizes().dormers()) {
            new DormerDrawing(mason, roof, style.frame() == BuildingFrame.TIMBER, plan.hearth(), plan.attic())
                    .draw(roofOf(standing.getFirst(), standing, wings, firstY), plan.sizes().plot());
        }
        highestY = Math.max(highestY, roof.highestY());
        roofs.add(roof);
    }

    /** The roofs of the bay windows that end right under the roof of the house. */
    private void drawOrielRoofs(StoreyPlan top, List<BuildingWing> standing, RoofDrawing roof, RoofStyle look) {
        for (Oriel oriel : plan.oriels()) {
            Oriel.Box box = oriel.top();
            int middle = (box.start() + box.end()) / 2;
            BuildingWing wing = !oriel.roofed() || box.storey() != top ? null
                    : standing.stream().filter(under -> under.contains(box.x(middle, box.wall()), box.z(middle, box.wall()))).findFirst().orElse(null);
            if (wing != null) {
                highestY = Math.max(highestY, OrielRoof.draw(mason, plan.sizes().plot(), box, wing, roof, look));
            }
        }
    }

    /** Puts a window in the wall under each end of the roof that is high enough for one. */
    private void openGables(BuildingWing wing, FloorGrid shell, RoofDrawing roof, RoofStyle look, int firstY) {
        if (look.shape() != RoofShape.GABLE && look.shape() != RoofShape.GAMBREL || !wing.isSquare()) {
            return;
        }
        boolean eastWest = wing.ridgeEastWest();
        for (int end : eastWest ? new int[]{wing.minX(), wing.maxX()} : new int[]{wing.minZ(), wing.maxZ()}) {
            int start = wing.gableWindow()[0];
            int width = wing.gableWindow()[1] - start + 1;
            int undersideY = Integer.MAX_VALUE;
            boolean open = true;
            for (int at = start; at < start + width; at++) {
                int x = eastWest ? end : at;
                int z = eastWest ? at : end;
                int outsideX = x + (eastWest ? end == wing.minX() ? -1 : 1 : 0);
                int outsideZ = z + (eastWest ? 0 : end == wing.minZ() ? -1 : 1);
                undersideY = Math.min(undersideY, roof.undersideY(x, z));
                open &= roofs.stream().noneMatch(other -> other != roof && other.topY(x, z) > firstY);
                open &= shell.get(x, z) == StoreyPlan.WALL && shell.get(outsideX, outsideZ) == StoreyPlan.OPEN_AIR && !isChimney(outsideX, outsideZ)
                        && plan.oriels().stream().noneMatch(oriel -> oriel.isCappedAt(outsideX, firstY + 1, outsideZ));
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
        return plan.hearth() != null && plan.hearth().columns(Integer.MAX_VALUE).contains(new BuildingPlan.Column(x, z));
    }

    /** Whether the main wing goes on above {@code storeys} floors at the spot, as another floor or as its roof. */
    private boolean isMainAbove(int storeys, int x, int z) {
        BuildingWing main = plan.outline().main();
        return main.storeys() == storeys ? main.contains(x, z) : plan.storeys().get(storeys).shell().get(x, z) != StoreyPlan.OPEN_AIR;
    }

    /** Whether the spot is in one of the floors from {@code level} up, which may reach out over the one below them. */
    private boolean isInHigherFloor(int level, int x, int y, int z) {
        for (StoreyPlan storey : plan.storeys().subList(level, plan.storeys().size())) {
            if (y >= storey.floorY() && y <= storey.ceilingY() && storey.shell().get(x, z) != StoreyPlan.OPEN_AIR) {
                return true;
            }
        }
        return false;
    }

    private static boolean covers(List<BuildingWing> wings, int x, int z) {
        return wings.stream().anyMatch(wing -> wing.contains(x, z));
    }

    /** The stretch of roof over a wing. Where it joins a wing as tall, it runs on into that wing's slope, so the two meet in a valley. */
    static RoofWing roofOf(BuildingWing wing, List<BuildingWing> standing, List<BuildingWing> level, int firstY) {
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
        if (hearth.chimney() != null) {
            highestY = Math.max(highestY, new ChimneyDrawing(plan, mason, roofs).draw(rng));
            return;
        }
        WallRun run = hearth.run();
        int position = hearth.position();
        StoreyPlan ground = plan.ground();
        int floorY = ground.floorY();
        int depth = breastDepth(hearth);
        for (int side = -1; side <= 1; side++) {
            int x = run.x(position + side);
            int z = run.z(position + side);
            boolean wall = position + side >= 0 && position + side < run.length();
            for (int y = floorY + 1; wall && y <= floorY + 3; y++) {
                mason.full(x, y, z, BuildRole.CHIMNEY);
            }
            for (int y = -1; wall && y <= floorY + 3; y++) {
                for (int out = 1; out <= depth; out++) {
                    mason.full(x + run.out().stepX() * out, y, z + run.out().stepZ() * out, BuildRole.CHIMNEY);
                }
            }
        }
        BlockFace along = run.along();
        for (int side = -1; side <= 1; side += 2) {
            if (position + side >= 0 && position + side < run.length()) {
                BuildingPlan.Column shoulder = new BuildingPlan.Column(run.x(position + side), run.z(position + side)).beside(run.out(), depth);
                mason.stairs(shoulder.x(), floorY + 3, shoulder.z(), BuildRole.CHIMNEY, side < 0 ? along : along.opposite());
            }
        }
        mason.exact(run.x(position), floorY + 1, run.z(position), BuildRole.CHIMNEY, "minecraft:campfire",
                BlockShape.facing(BlockForm.FULL, run.out().opposite()));
        mason.stairsUnder(run.x(position), floorY + 2, run.z(position), BuildRole.CHIMNEY, run.out());
        drawStack(hearth, new BuildingPlan.Column(run.x(position), run.z(position)).beside(run.out(), depth), floorY + 4);
    }

    /** Blocks the wide foot of the chimney goes out from the wall of the room, through the thick of a wall that moves. */
    private static int breastDepth(BuildingPlan.Hearth hearth) {
        WallRun run = hearth.run();
        int depth = 1;
        for (int layer = 0; layer <= 3; layer++) {
            BuildingPlan.Column at = hearth.at(layer);
            depth = Math.max(depth, (at.x() - run.x(hearth.position())) * run.out().stepX() + (at.z() - run.z(hearth.position())) * run.out().stepZ());
        }
        return depth;
    }

    /** The chimney over the fireplace, from {@code firstY} on the column below it up to where it clears the roof. */
    private void drawStack(BuildingPlan.Hearth hearth, BuildingPlan.Column below, int firstY) {
        BuildingPlan.Column top = hearth.top();
        int roofY = firstY - 1;
        for (RoofDrawing roof : roofs) {
            for (int stepX = -1; stepX <= 1; stepX++) {
                for (int stepZ = -1; stepZ <= 1; stepZ++) {
                    roofY = Math.max(roofY, roof.topY(top.x() + stepX, top.z() + stepZ));
                }
            }
        }
        int topY = roofY + CHIMNEY_ABOVE_ROOF;
        BuildingPlan.Column from = below;
        for (int y = firstY; y <= topY; y++) {
            BuildingPlan.Column at = hearth.at(y - plan.ground().floorY());
            if (!at.equals(from)) {
                stepAside(from, at, y);
            }
            mason.full(at.x(), y, at.z(), BuildRole.CHIMNEY);
            from = at;
        }
        mason.put(top.x(), topY + 1, top.z(), BuildRole.CHIMNEY, BlockShape.of(BlockForm.WALL));
        highestY = Math.max(highestY, topY + 1);
    }

    /** Joins a chimney that goes on from another column at {@code y}: on a shoulder where the old one is in the open, else over upside-down steps. */
    private void stepAside(BuildingPlan.Column from, BuildingPlan.Column to, int y) {
        boolean shoulder = !plan.layers().covers(from.x(), y, from.z());
        int at = shoulder ? y : y - 1;
        BlockFace eastWest = to.x() > from.x() ? BlockFace.EAST : BlockFace.WEST;
        BlockFace northSouth = to.z() > from.z() ? BlockFace.SOUTH : BlockFace.NORTH;
        BlockFace way = to.x() != from.x() ? eastWest : northSouth;
        BuildingPlan.Column between = from.beside(way, 1);
        if (to.x() != from.x() && to.z() != from.z() && plan.layers().covers(between.x(), at, between.z())) {
            way = northSouth;
            between = from.beside(way, 1);
        }
        if (!between.equals(to)) {
            mason.full(between.x(), at, between.z(), BuildRole.CHIMNEY);
        }
        if (shoulder) {
            mason.stairs(from.x(), at, from.z(), BuildRole.CHIMNEY, way);
        } else {
            BlockFace back = to.x() == between.x() && to.z() == between.z() ? way.opposite() : to.x() != between.x() ? eastWest.opposite() : northSouth.opposite();
            mason.stairsUnder(to.x(), at, to.z(), BuildRole.CHIMNEY, back);
        }
    }
}
