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
import java.util.stream.IntStream;

@Description("A whole building: walls, floors, rooms, stairs, windows, doors, a roof and furniture. Its front faces south. It paints with the material roles wall, upper, gable, inner, foundation, trim, frame, floor, roof, steps, chimney, door, shutter, furniture, fence, window and light; a role without a material takes a related one, so wall, trim, floor and roof are enough.")
public final class PartBuilding implements BuiltPart {
    /** Blocks around the walls that bay windows and their eaves take. */
    private static final int ORIEL_ROOM = 3;
    /** The narrowest house that gives up some of its width for them. */
    private static final int ROOMY = 9;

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
    @MaxNumber(PackLimits.MAX_LEAN)
    @Description("Blocks the walls lean over to one side on every floor, sloping block by block. The plot needs that much room beside a ground floor of 7; with less they lean less.")
    private ProceduralValue lean = ProceduralValue.constant(0);

    @Description("The side it leans over to. Unset, each building draws left or right, or forward on a plot much deeper than wide.")
    @Unset(UnsetValue.RANDOM)
    private LeanSide leanSide;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_SWAY)
    @Description("Blocks each floor is pushed off the middle, each to another side, so the building bends about as it rises. The plot needs that much room on every side.")
    private ProceduralValue sway = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_SWELL)
    @Description("Blocks the walls move out on every side for each floor, little below and more towards the top, like a trumpet. The top gets at most twice as wide as the ground floor. Not for a U or a courtyard.")
    private ProceduralValue swell = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_FOOT)
    @Description("Blocks the walls spread out where they meet the ground, like roots.")
    private ProceduralValue foot = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_SKIRT)
    @Description("Blocks a small roof reaches out from the walls at every upper floor. Its corners sweep up like those of the main roof. A building with these has no balcony.")
    private ProceduralValue skirt = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of bay windows: large windows that stand one or two blocks out of a wall, over each other on one or more floors, on a base or on carved stones and with a small roof. The plot needs a block or two of room for them. Not together with a skirt.")
    private double oriels = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that a round balcony with a railing runs all the way around a ROUND or OCTAGON building at one or two of its floors, on a thick stone that narrows towards the wall. It needs two floors and a plot 13 or more wide, 17 for rooms of some size. Not together with a skirt.")
    private double galleries = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of a slim turret for the stairs, a floor taller than the rest, against a building of one piece. A building with a turret has no taper or crown, and one that leans, sways or swells has none of the three.")
    private double turret = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance of a low room under a sloping roof against a building of one piece that does not lean, sway or swell.")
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

    @Description("The kinds of chimneys it may have over a room with a fireplace. Empty gives a plain one.")
    @ArrayType(type = BuildingChimney.class)
    private List<BuildingChimney> chimneys = List.of();

    @Description("If true every bay draws its own kind of window from the list, at its own height above the floor, so that no two need to be alike.")
    private boolean mixedWindows = false;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that each slanted part of the walls of a ROUND or OCTAGON building has a window, one block of glass wide.")
    private double slantedWindows = 0;

    @Description("The kinds of windows it may have. Each building draws one for all its windows, or one for each with mixedWindows.")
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

    @MinNumber(Integer.MIN_VALUE)
    @MaxNumber(Integer.MAX_VALUE)
    @Description("A nonzero number gives the main and wing roofs their own random draws. Change it to redraw the roofs. Zero uses the building's draws.")
    private int roofSalt = 0;

    @Description("If true the top floor is open to the roof, with beams across.")
    private boolean openRoof = false;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance a sloped roof has windows built out of it.")
    private double dormers = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that the space under a GABLE, GAMBREL, HIP or MANSARD roof is a floor of its own, with rooms for upper floors. The roof has to leave 4 blocks under its ridge.")
    private double attic = 0;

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

    @MinNumber(Integer.MIN_VALUE)
    @MaxNumber(Integer.MAX_VALUE)
    @Description("A nonzero number gives furniture placement its own random draws. Change it to refurnish the rooms. Zero uses the building's draws.")
    private int furnitureSalt = 0;

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        BuildingFootprint footprint = Rolled.pick(footprints, BuildingFootprint.RECTANGLE, rng);
        BuildingStyle drawn = style(site, rng);
        BuildingSizes sizes = roll(site, footprint, drawn, rng);
        BuildingStyle style = drawn.withEaves(sizes.eaves());
        Integer wingFloors = wingStoreys == null ? null : Rolled.blocks(wingStoreys, 1, PackLimits.MIN_STOREYS, PackLimits.MAX_STOREYS, rng);
        BuildingOutline outline = BuildingOutline.draw(footprint, sizes, wingFloors, style.roof(), rng);
        BuildingPlan plan = plan(style, sizes, outline, new RNG(rng.nextLong()));
        RNG details = new RNG(rng.nextLong());
        RNG furnishings = furnitureSalt == 0 ? details : details.nextParallelRNG(65537L * furnitureSalt);
        return new BuildingDrawing(style, plan, new Mason(site), details, furnishings).draw();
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
        if (sizes.attic()) {
            return plan(style, sizes.withoutAttic(), outline, rng);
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
        // A level roof uses fewer random draws than a bent one. Isolate both
        // the choice and its style so changing the shape cannot reroll floors.
        RNG roof = roofSalt == 0 ? rng : rng.nextParallelRNG(65537L * roofSalt);
        RoofStyle main = Rolled.pick(allowed(roofs, site), new PartRoof(), roof).style(roof);
        PartRoof other = Rolled.pick(allowed(wingRoofs, site), null, roof);
        return new BuildingStyle(Rolled.pick(frames, BuildingFrame.NONE, rng), Rolled.pick(windows, new BuildingWindows(), rng),
                Rolled.pick(doors, new BuildingDoor(), rng), main, other == null ? main : other.style(roof), openRoof, beamEnds, rooms());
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
        CurveSearch.Wanted moves = new CurveSearch.Wanted(Rolled.number(lean, 0, 0, PackLimits.MAX_LEAN, rng), leanSide == null ? null : leanSide.face(), Rolled.number(sway, 0, 0, PackLimits.MAX_SWAY, rng),
                footprint.canSwell() ? Rolled.number(swell, 0, 0, PackLimits.MAX_SWELL, rng) : 0);
        int spread = Rolled.blocks(foot, 0, 0, PackLimits.MAX_FOOT, rng);
        int between = floors == 1 ? 0 : Rolled.blocks(skirt, 0, 0, PackLimits.MAX_SKIRT, rng);
        boolean bayWindows = Rolled.happens(oriels, rng) && between == 0;
        List<Integer> balconies = Rolled.happens(galleries, rng) && footprint.shape() != PlanShape.SQUARE && floors > 1 && between == 0 ? galleryFloors(floors, rng) : List.of();
        BuildingChimney smoking = Rolled.pick(chimneys, null, rng);
        ChimneyLook chimney = smoking == null ? null : ChimneyLook.of(smoking, rng);
        boolean stairTurret = Rolled.happens(turret, rng) && floors > 1 && footprint.onePiece() && moves.none();
        boolean sideRoom = Rolled.happens(leanTo, rng) && footprint.onePiece() && moves.none() && balconies.isEmpty();
        int bayWidth = Rolled.blocks(bay, 3, 1, PackLimits.MAX_BAY, rng);
        int windowWidth = Rolled.blocks(style.windows().width(), 1, 1, PackLimits.MAX_BAY, rng);
        int windowHeight = Rolled.blocks(style.windows().height(), 2, 1, PackLimits.MAX_STOREY_HEIGHT, rng);
        List<BuildingWindows> mixed = mixedWindows ? windows() : List.of();
        int glassRows = mixed.isEmpty() ? windowHeight : mixed.stream().mapToInt(kind -> Rolled.blocks(kind.height(), 2, 1, PackLimits.MAX_STOREY_HEIGHT, rng)).max().orElse(windowHeight) + 1;
        int roomFloor = Rolled.blocks(roomSize, 16, PackLimits.MIN_ROOM_SIZE, PackLimits.MAX_ROOM_SIZE, rng);
        boolean cellar = Rolled.happens(basement, rng);
        boolean shutters = Rolled.happens(style.windows().shutters(), rng);
        boolean angled = footprint.shape() != PlanShape.SQUARE;
        boolean overDoor = Rolled.happens(balcony, rng) && floors > 1 && !angled && between == 0;
        boolean inRoof = Rolled.happens(dormers, rng) && !angled && style.roof().shape() != RoofShape.DOME;
        boolean underRoof = Rolled.happens(attic, rng);
        if (stairTurret || floors == 1 || !footprint.onePiece() || !moves.none()) {
            narrowing = 0;
            wideTop = 0;
        }
        BuildingPorch porch = overDoor || balconies.contains(1) ? BuildingPorch.NONE : style.door().porch();
        reach = overDoor || angled || narrowing > 0 || wideTop > 0 || !moves.none() ? 0 : reach;

        int eaves = wantedEaves(style);
        int around = Math.max(1, eaves) + wideTop;
        int farOut = Math.max(Math.max(bayWindows ? ORIEL_ROOM : 0, chimney == null || chimney.width() == 1 ? 0 : chimney.depth()), balconies.isEmpty() ? 0 : GalleryDrawing.REACH + wideTop);
        WallCurve curve = WallCurve.STRAIGHT;
        BuildBox ground = plot;
        int narrowest = BuildingOutline.NARROWEST;
        if (!moves.none() || between > 0 || spread > 0) {
            narrowest = Math.min(CurveSearch.NARROWEST, Math.min(plot.width(), plot.depth()));
            int spare = Math.max(0, (Math.min(plot.width(), plot.depth()) - narrowest) / 2);
            between = Math.min(between, spare);
            spread = Math.min(spread, spare);
            int glass = Math.clamp(glassRows, 1, Math.max(1, floorHeight - 2));
            int spareFront = Math.max(1, plot.depth() - narrowest - 1);
            int wayIn = Math.min(spareFront, raise + (porch == BuildingPorch.PORCH ? FacadeDrawing.PLATFORM_DEPTH : 0));
            int platform = Math.min(spareFront, overDoor ? FacadeDrawing.PLATFORM_DEPTH : 0);
            CurveSearch.Found found = CurveSearch.find(moves, new CurveSearch.Body(plot, footprint, floors, floorHeight, glass, around, Math.max(between, Math.min(spare, farOut)), spread, wayIn, platform), 1 + wideTop, rng);
            curve = found.curve();
            around = found.body().eaves();
            ground = found.ground();
        }
        if (farOut > 0 && curve.isStraight()) {
            around = Math.max(around, Math.min(farOut, (Math.min(ground.width(), ground.depth()) - (balconies.isEmpty() ? ROOMY : CurveSearch.NARROWEST)) / 2));
        }
        int side = fit(ground.width(), around, around, narrowest);
        int beforeGround = plot.maxZ() - ground.maxZ();
        int wantedFront = Math.max(around + reach, Math.max(overDoor ? FacadeDrawing.PLATFORM_DEPTH : 0, (porch == BuildingPorch.PORCH ? FacadeDrawing.PLATFORM_DEPTH : 0) + raise) - beforeGround);
        int back = fit(ground.depth(), around, 1, narrowest);
        int front = Math.min(wantedFront, ground.depth() - back - narrowest);
        if (front < 1 && back > 0) {
            back--;
            front = Math.min(wantedFront, ground.depth() - back - narrowest);
        }
        wideTop = Math.min(side, Math.min(back, front)) >= wideTop ? wideTop : 0;
        reach = front < reach + Math.min(eaves, Math.min(side, back)) ? 0 : reach;
        eaves = Math.min(eaves, Math.min(Math.min(side, back), front - reach) - wideTop);
        BuildBox walls = new BuildBox(ground.minX() + side, 0, ground.minZ() + back, ground.maxX() - side, 0, ground.maxZ() - front);
        front += beforeGround;
        raise = Math.min(raise, front);
        if (porch == BuildingPorch.PORCH && front < FacadeDrawing.PLATFORM_DEPTH + raise) {
            porch = front >= 1 + raise ? BuildingPorch.CANOPY : BuildingPorch.NONE;
        }
        if (porch == BuildingPorch.CANOPY && front < 1) {
            porch = BuildingPorch.NONE;
        }
        return new BuildingSizes(plot, walls, floors, floorHeight, cellar, raise, reach, narrowing, wideTop, curve, between, spread, bayWindows, balconies, chimney, eaves, stairTurret, sideRoom, bayWidth,
                new WindowLook(style.windows(), windowWidth, windowHeight, shutters, false), mixed, footprint.shape() == PlanShape.SQUARE ? 0 : slantedWindows, glassRows, roomFloor, porch, overDoor && front >= FacadeDrawing.PLATFORM_DEPTH, inRoof, underRoof);
    }

    /** One floor above the ground, or two that are at least two floors apart. */
    private static List<Integer> galleryFloors(int floors, RNG rng) {
        int first = 1 + rng.i(floors - 1);
        List<Integer> others = IntStream.range(1, floors).filter(level -> Math.abs(level - first) > 1).boxed().toList();
        return others.isEmpty() || rng.nextBoolean() ? List.of(first) : List.of(first, others.get(rng.i(others.size())));
    }

    private static int wantedEaves(BuildingStyle style) {
        return Math.max(style.roof().shape() == RoofShape.FLAT ? 0 : style.roof().overhang(), style.wingRoof().shape() == RoofShape.FLAT ? 0 : style.wingRoof().overhang());
    }

    /** The most up to {@code wanted} blocks that can be left on both sides with {@code narrowest} for the walls between. */
    private static int fit(int blocks, int wanted, int other, int narrowest) {
        int left = wanted;
        while (left > 0 && blocks - left - Math.min(left, other) < narrowest) {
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
        lists.put("chimneys", chimneys);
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
