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

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

@Description("A whole building: walls, floors, rooms, stairs, windows, doors, a roof and furniture. Its front faces south. It paints with the material roles wall, upper, gable, inner, foundation, trim, frame, floor, roof, steps, chimney, door, shutter, furniture, fence, window and light; a role without a material takes a related one, so wall, trim, floor and roof are enough.")
public final class PartBuilding implements BuiltPart {
    @MinNumber(PackLimits.MIN_BUILDING_SIZE)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from side to side, with everything that sticks out, such as the eaves.")
    private ProceduralValue width = ProceduralValue.constant(11);

    @MinNumber(PackLimits.MIN_BUILDING_SIZE)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from front to back, with everything that sticks out, such as the eaves and the porch.")
    private ProceduralValue depth = ProceduralValue.constant(11);

    @Description("The outlines to draw from. Empty makes a rectangle.")
    @ArrayType(type = BuildingFootprint.class)
    private List<BuildingFootprint> footprints = List.of();

    @MinNumber(PackLimits.MIN_STOREYS)
    @MaxNumber(PackLimits.MAX_STOREYS)
    @Description("How many floors it has above the ground.")
    private ProceduralValue storeys = ProceduralValue.constant(1);

    @MinNumber(PackLimits.MIN_STOREYS)
    @MaxNumber(PackLimits.MAX_STOREYS)
    @Description("How many floors the side wings of an L, T, U or courtyard have. More than the main wing makes them towers. Unset, some are one floor lower.")
    @Unset(UnsetValue.RANDOM)
    private ProceduralValue wingStoreys;

    @MinNumber(PackLimits.MIN_STOREY_HEIGHT)
    @MaxNumber(PackLimits.MAX_STOREY_HEIGHT)
    @Description("Blocks from one floor to the next, the floor included.")
    private ProceduralValue storeyHeight = ProceduralValue.constant(4);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of a basement.")
    private double basement = 0;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_FLOOR_RAISE)
    @Description("Blocks the ground floor is raised above the ground, on its foundation.")
    private ProceduralValue raised = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Blocks the upper floors reach out over the front.")
    private ProceduralValue jetty = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_TAPER)
    @Description("Blocks each side steps in from one floor to the next, on a building of one piece. 0.5 steps in every second floor.")
    private ProceduralValue taper = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Blocks the top floor reaches out all around on a building of one piece, carried by stones.")
    private ProceduralValue crown = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of a slim turret for the stairs, a floor taller than the rest, against a building of one piece. A building with a turret has no taper or crown.")
    private double turret = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of a low room under a sloping roof against a building of one piece.")
    private double leanTo = 0;

    @Description("What may stand out of the walls. Each building draws one; empty leaves the walls plain.")
    @ArrayType(type = BuildingFrame.class)
    private List<BuildingFrame> frames = List.of();

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BAY)
    @Description("Blocks of wall between two posts. Windows sit in the middle of each.")
    private ProceduralValue bay = ProceduralValue.constant(3);

    @Description("If true the ends of the floor beams stick out of the front and back walls.")
    private boolean beamEnds = false;

    @Description("The kinds of windows it may have. Each building draws one for all its windows.")
    @ArrayType(type = BuildingWindows.class)
    private List<BuildingWindows> windows = List.of();

    @Description("The front doors it may have. Each building draws one.")
    @ArrayType(type = BuildingDoor.class)
    private List<BuildingDoor> doors = List.of();

    @Description("The roofs it may have, over the building's own width and depth. Each building draws one; empty makes a gable roof.")
    @ArrayType(type = PartRoof.class)
    private List<PartRoof> roofs = List.of();

    @Description("The roofs turrets, and side wings that end higher or lower than the main wing, may have. Empty makes them like the main one.")
    @ArrayType(type = PartRoof.class)
    private List<PartRoof> wingRoofs = List.of();

    @Description("If true the top floor is open to the roof, with beams across.")
    private boolean openRoof = false;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance a sloped roof has windows built out of it.")
    private double dormers = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of a balcony over the front door.")
    private double balcony = 0;

    @MinNumber(PackLimits.MIN_ROOM_SIZE)
    @MaxNumber(PackLimits.MAX_ROOM_SIZE)
    @Description("Blocks of floor a room should have. Larger floors are split into rooms of about this size.")
    private ProceduralValue roomSize = ProceduralValue.constant(16);

    @Description("The rooms to pick from. Empty leaves them bare.")
    @ArrayType(type = BuildingRoom.class)
    private List<BuildingRoom> rooms = List.of();

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        BuildingFootprint footprint = Rolled.pick(footprints, BuildingFootprint.RECTANGLE, rng);
        BuildingStyle drawn = style(site, rng);
        BuildingSizes sizes = roll(site, footprint, drawn, rng);
        BuildingStyle style = drawn.withEaves(eaves(drawn, sizes));
        Integer wingFloors = wingStoreys == null ? null : Rolled.blocks(wingStoreys, 1, PackLimits.MIN_STOREYS, PackLimits.MAX_STOREYS, rng);
        BuildingOutline outline = BuildingOutline.draw(footprint, sizes, wingFloors, style.roof(), rng);
        BuildingPlan plan = plan(style, sizes, outline, new RNG(rng.nextLong()));
        return new BuildingDrawing(style, plan, new Mason(site), new RNG(rng.nextLong())).draw();
    }

    /** Plans the building, leaving out additions, the basement and then upper floors while there is no way through to them. */
    private BuildingPlan plan(BuildingStyle style, BuildingSizes sizes, BuildingOutline outline, RNG rng) {
        BuildingPlan plan = new BuildingPlanner(style, sizes, outline).plan(rng);
        if (plan != null) {
            return plan;
        }
        if (!outline.joints().isEmpty()) {
            return plan(style, sizes, outline.withoutAdditions(), rng);
        }
        if (sizes.basement()) {
            return plan(style, sizes.withoutBasement(), outline, rng);
        }
        if (outline.storeys() == 1) {
            throw new IllegalArgumentException("No way through a building of " + sizes.plot().width() + " by " + sizes.plot().depth());
        }
        return plan(style, sizes, outline.upTo(outline.storeys() - 1), rng);
    }

    private BuildingStyle style(BuildSite site, RNG rng) {
        RoofStyle main = Rolled.pick(allowed(roofs, site), new PartRoof(), rng).style(rng);
        PartRoof other = Rolled.pick(allowed(wingRoofs, site), null, rng);
        return new BuildingStyle(Rolled.pick(frames, BuildingFrame.NONE, rng), Rolled.pick(windows, new BuildingWindows(), rng),
                Rolled.pick(doors, new BuildingDoor(), rng), main, other == null ? main : other.style(rng), openRoof, beamEnds, rooms());
    }

    private static List<PartRoof> allowed(List<PartRoof> roofs, BuildSite site) {
        return roofs == null ? List.of() : roofs.stream().filter(roof -> site.holds(roof.when())).toList();
    }

    private BuildingSizes roll(BuildSite site, BuildingFootprint footprint, BuildingStyle style, RNG rng) {
        BuildBox plot = site.standing(Rolled.blocks(width, 11, PackLimits.MIN_BUILDING_SIZE, PackLimits.MAX_BUILDING_SIZE, rng), 1,
                Rolled.blocks(depth, 11, PackLimits.MIN_BUILDING_SIZE, PackLimits.MAX_BUILDING_SIZE, rng));
        int floors = Rolled.blocks(storeys, 1, PackLimits.MIN_STOREYS, PackLimits.MAX_STOREYS, rng);
        int floorHeight = Rolled.blocks(storeyHeight, 4, PackLimits.MIN_STOREY_HEIGHT, PackLimits.MAX_STOREY_HEIGHT, rng);
        int raise = Rolled.blocks(raised, 0, 0, PackLimits.MAX_FLOOR_RAISE, rng);
        int reach = floors > 1 ? Rolled.blocks(jetty, 0, 0, 1, rng) : 0;
        double narrowing = Rolled.number(taper, 0, 0, PackLimits.MAX_BUILDING_TAPER, rng);
        int wideTop = Rolled.blocks(crown, 0, 0, 1, rng);
        boolean stairTurret = Rolled.happens(turret, rng) && floors > 1 && footprint.onePiece();
        boolean sideRoom = Rolled.happens(leanTo, rng) && footprint.onePiece();
        int bayWidth = Rolled.blocks(bay, 3, 1, PackLimits.MAX_BAY, rng);
        int windowWidth = Rolled.blocks(style.windows().width(), 1, 1, PackLimits.MAX_BAY, rng);
        int windowHeight = Rolled.blocks(style.windows().height(), 2, 1, PackLimits.MAX_STOREY_HEIGHT, rng);
        int roomFloor = Rolled.blocks(roomSize, 16, PackLimits.MIN_ROOM_SIZE, PackLimits.MAX_ROOM_SIZE, rng);
        boolean cellar = Rolled.happens(basement, rng);
        boolean shutters = Rolled.happens(style.windows().shutters(), rng);
        boolean angled = footprint.shape() != PlanShape.SQUARE;
        boolean overDoor = Rolled.happens(balcony, rng) && floors > 1 && !angled;
        boolean inRoof = Rolled.happens(dormers, rng) && !angled && style.roof().shape() != RoofShape.DOME;
        if (stairTurret || floors == 1 || !footprint.onePiece()) {
            narrowing = 0;
            wideTop = 0;
        }
        BuildingPorch porch = overDoor ? BuildingPorch.NONE : style.door().porch();
        reach = overDoor || angled || narrowing > 0 || wideTop > 0 ? 0 : reach;

        int eaves = wantedEaves(style);
        int around = Math.max(1, eaves) + wideTop;
        int side = fit(plot.width(), around, around);
        int wantedFront = Math.max(around + reach, Math.max(overDoor ? FacadeDrawing.PLATFORM_DEPTH : 0, (porch == BuildingPorch.PORCH ? FacadeDrawing.PLATFORM_DEPTH : 0) + raise));
        int back = fit(plot.depth(), around, 1);
        int front = Math.min(wantedFront, plot.depth() - back - BuildingOutline.NARROWEST);
        if (front < 1 && back > 0) {
            back--;
            front = Math.min(wantedFront, plot.depth() - back - BuildingOutline.NARROWEST);
        }
        wideTop = Math.min(side, Math.min(back, front)) >= wideTop ? wideTop : 0;
        reach = front < reach + Math.min(eaves, Math.min(side, back)) ? 0 : reach;
        raise = Math.min(raise, front);
        if (porch == BuildingPorch.PORCH && front < FacadeDrawing.PLATFORM_DEPTH + raise) {
            porch = front >= 1 + raise ? BuildingPorch.CANOPY : BuildingPorch.NONE;
        }
        if (porch == BuildingPorch.CANOPY && front < 1) {
            porch = BuildingPorch.NONE;
        }
        BuildBox walls = new BuildBox(plot.minX() + side, 0, plot.minZ() + back, plot.maxX() - side, 0, plot.maxZ() - front);
        return new BuildingSizes(plot, walls, floors, floorHeight, cellar, raise, reach, narrowing, wideTop, stairTurret, sideRoom, bayWidth, windowWidth,
                windowHeight, shutters, roomFloor, porch, overDoor && front >= FacadeDrawing.PLATFORM_DEPTH, inRoof);
    }

    private static int wantedEaves(BuildingStyle style) {
        return Math.max(style.roof().shape() == RoofShape.FLAT ? 0 : style.roof().overhang(), style.wingRoof().shape() == RoofShape.FLAT ? 0 : style.wingRoof().overhang());
    }

    /** How far roofs can reach past the walls without leaving the plot. */
    private static int eaves(BuildingStyle style, BuildingSizes sizes) {
        BuildBox plot = sizes.plot();
        BuildBox walls = sizes.walls();
        int around = Math.min(walls.minX() - plot.minX(), walls.minZ() - plot.minZ()) - sizes.crown();
        return Math.min(wantedEaves(style), Math.min(around, plot.maxZ() - walls.maxZ() - sizes.crown() - sizes.jetty()));
    }

    /** The most up to {@code wanted} blocks that can be left on both sides with room for walls between. */
    private static int fit(int blocks, int wanted, int other) {
        int left = wanted;
        while (left > 0 && blocks - left - Math.min(left, other) < BuildingOutline.NARROWEST) {
            left--;
        }
        return left;
    }

    List<BuildingWindows> windows() {
        return windows == null ? List.of() : windows;
    }

    List<BuildingDoor> doors() {
        return doors == null ? List.of() : doors;
    }

    /** Whether one of the lists of looks has an empty entry, by the name a pack writes it under; null when none has. */
    String emptyChoice() {
        Map<String, List<?>> lists = new TreeMap<>(Map.of("windows", windows(), "doors", doors()));
        lists.put("footprints", footprints);
        lists.put("frames", frames);
        lists.put("roofs", roofs);
        lists.put("wingRoofs", wingRoofs);
        for (Map.Entry<String, List<?>> list : lists.entrySet()) {
            if (list.getValue() != null && list.getValue().stream().anyMatch(Objects::isNull)) {
                return list.getKey();
            }
        }
        return null;
    }

    List<BuildingRoom> rooms() {
        return rooms == null ? List.of() : rooms;
    }
}
