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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Draws the roof over one or more wings with eaves at the same height. Every wing gives each column a height in half
 * blocks; the highest wins, so roofs that cross meet in valleys and ridges without either knowing the other.
 */
final class RoofDrawing {
    private static final int NONE = Integer.MIN_VALUE;
    private static final double SMALL_DOME = 3;
    private static final int FLAT_TOP = -1;
    private static final int EDGE = 1;
    private static final int VERGE = 2;
    private static final int HIP_CORNER = 4;
    private static final int FINIALS_APART = 4;
    private static final int CREST_CORNER = 2;
    /** Half a block and a little, so that the middle of an even width is found too. */
    private static final double THIN = 0.6;
    private static final double SPIRE_PITCH = 1.5;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /** Whether something else already takes the spot, such as a taller wing's wall. */
    interface Taken {
        boolean at(int x, int y, int z);
    }

    /** Whether a wall stands in the column. */
    interface WallColumns {
        boolean at(int x, int z);
    }

    private final Mason mason;
    private final BuildBox area;
    private final RoofStyle style;
    private final FloorGrid tops;
    private final FloorGrid uphill;
    private final FloorGrid marks;
    private final FloorGrid undersides;
    private final List<RoofWing> wings = new ArrayList<>();
    private final List<int[]> domeTops = new ArrayList<>();
    /** What rounded roofs fill; null for the others, which give every column a height. */
    private RoofVolume volume;
    private final List<RoundedRoof> rounded = new ArrayList<>();
    private final List<SlopedRoof> sloped = new ArrayList<>();
    private final List<RoofRibs> ribs = new ArrayList<>();
    /** The columns whose lowest block has a whole underside, so that something can hang from it. */
    private final FloorGrid hooks;
    /** The columns whose only block is a slab in the upper half, so that a wall below ends half a block short of it. */
    private final FloorGrid slabs;
    /** The tall side of the stairs a column ends in, counted from one; 0 for other blocks. */
    private final FloorGrid stairs;
    private Taken taken = (x, y, z) -> false;
    private int edgeRise = 1;
    private boolean angled;
    private int lowestY = Integer.MAX_VALUE;
    private int highestY = Integer.MIN_VALUE;

    RoofDrawing(Mason mason, BuildBox area, RoofStyle style) {
        this.mason = mason;
        this.style = style;
        this.tops = FloorGrid.over(area, NONE);
        this.uphill = FloorGrid.over(area, FLAT_TOP);
        this.marks = FloorGrid.over(area, 0);
        this.undersides = FloorGrid.over(area, NONE);
        this.area = area;
        this.hooks = FloorGrid.over(area, 0);
        this.slabs = FloorGrid.over(area, 0);
        this.stairs = FloorGrid.over(area, 0);
    }

    void add(RoofWing wing) {
        wings.add(wing);
        if (style.isRounded()) {
            openVolume(wing);
            for (RoofWing part : style.shape() == RoofShape.ONION ? wing.squares() : List.of(wing)) {
                RoundedRoof roof = new RoundedRoof(volume, style, part, area);
                roof.fill();
                rounded.add(roof);
            }
            return;
        }
        if (style.isCurved()) {
            openVolume(wing);
            SlopedRoof slopes = new SlopedRoof(style, wing);
            volume.fillShell(slopes.columns(), slopes);
            sloped.add(slopes);
            return;
        }
        int reach = style.overhang();
        boolean square = wing.shape() == PlanShape.SQUARE;
        angled |= !square;
        if (style.shape() == RoofShape.FLAT) {
            for (int x = wing.minX(); x <= wing.maxX(); x++) {
                for (int z = wing.minZ(); z <= wing.maxZ(); z++) {
                    if (square || wing.inward(x, z, 0) >= 0) {
                        raise(x, z, 2 * wing.firstY(), null, 0);
                    }
                }
            }
            return;
        }
        if (style.ornaments().ribs() > 0 && (style.shape() == RoofShape.CONE || style.shape() == RoofShape.DOME && !square)) {
            double radius = (Math.max(wing.maxX() - wing.minX(), wing.maxZ() - wing.minZ()) + 1) / 2D + reach;
            ribs.add(new RoofRibs((wing.minX() + wing.maxX() + 1) / 2D, (wing.minZ() + wing.maxZ() + 1) / 2D, radius, wing.firstY(), style.pitch() * radius));
        }
        if (!square) {
            addAngled(wing, reach);
            return;
        }
        if (style.shape() == RoofShape.DOME) {
            addDomes(wing);
            return;
        }
        boolean hip = style.shape() == RoofShape.HIP || style.shape() == RoofShape.CONE;
        int north = wing.openNorth() || wing.leansTo() == BlockFace.NORTH ? 0 : reach;
        int south = wing.openSouth() || wing.leansTo() == BlockFace.SOUTH ? 0 : reach;
        int minX = wing.minX() - (wing.leansTo() == BlockFace.WEST ? 0 : reach);
        int maxX = wing.maxX() + (wing.leansTo() == BlockFace.EAST ? 0 : reach);
        int minZ = wing.minZ() - north;
        int maxZ = wing.maxZ() + south;
        int across = (wing.ridgeEastWest() ? maxZ - minZ : maxX - minX) + 1;
        int columns = style.shape() == RoofShape.SHED ? across : (across + 1) / 2;
        int[] profile = style.profile(columns);
        edgeRise = profile[0];
        int base = 2 * wing.firstY() - (reach == 0 ? 0 : profile[Math.min(reach, profile.length) - 1]);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                int fromWest = x - minX;
                int fromEast = maxX - x;
                int fromNorth = wing.openNorth() ? Integer.MAX_VALUE : z - minZ;
                int fromSouth = wing.openSouth() ? Integer.MAX_VALUE : maxZ - z;
                int distance;
                BlockFace up;
                boolean corner = false;
                if (style.shape() == RoofShape.SHED) {
                    up = style.climbs(wing);
                    distance = switch (up) {
                        case NORTH -> fromSouth;
                        case SOUTH -> fromNorth;
                        case WEST -> fromEast;
                        default -> fromWest;
                    };
                } else {
                    int acrossX = Math.min(fromWest, fromEast);
                    int acrossZ = Math.min(fromNorth, fromSouth);
                    boolean slopesX = hip ? acrossX < acrossZ : !wing.ridgeEastWest();
                    corner = hip && acrossX == acrossZ;
                    distance = slopesX ? acrossX : acrossZ;
                    int low = slopesX ? fromWest : fromNorth;
                    int high = slopesX ? fromEast : fromSouth;
                    up = low == high ? null : slopesX ? low < high ? BlockFace.EAST : BlockFace.WEST : low < high ? BlockFace.SOUTH : BlockFace.NORTH;
                }
                int top = base + (style.shape() == RoofShape.CONE ? spireTop(Math.min(fromWest, fromEast), Math.min(fromNorth, fromSouth))
                        : profile[Math.min(distance, profile.length - 1)]);
                if (up == null && distance > 0 && style.pitch() >= 1 && style.shape() != RoofShape.CONE) {
                    top = base + profile[distance - 1] + 1;
                }
                int ends = Math.min(wing.ridgeEastWest() ? Math.min(fromWest, fromEast) : Math.min(fromNorth, fromSouth), Integer.MAX_VALUE);
                int mark = (distance == 0 ? EDGE : 0) | (!hip && ends == 0 && reach > 0 ? VERGE : 0) | (corner ? HIP_CORNER : 0);
                raise(x, z, top, up, mark);
            }
        }
    }

    private void openVolume(RoofWing wing) {
        volume = volume == null ? new RoofVolume(area, (x, z) -> wings.stream().anyMatch(other -> other.covers(x, z)), wing.firstY()) : volume;
    }

    /** A spire on a square: square at its edge, eight-sided above it. */
    private int spireTop(int acrossX, int acrossZ) {
        double inward = Math.min(Math.min(acrossX, acrossZ), ((double) acrossX + acrossZ - 1) * Math.sqrt(0.5));
        return style.slopeTop(Math.max(0, inward));
    }

    /** A dome over a square floor stands on a flat deck; a long floor gets a row of them. */
    private void addDomes(RoofWing wing) {
        angled = true;
        int width = wing.maxX() - wing.minX() + 1;
        int depth = wing.maxZ() - wing.minZ() + 1;
        boolean alongX = width >= depth;
        int count = Math.max(1, Math.round(Math.max(width, depth) / (float) Math.min(width, depth)));
        double length = Math.max(width, depth) / (double) count;
        double radiusX = (alongX ? length : width) / 2 - 1;
        double radiusZ = (alongX ? depth : length) / 2 - 1;
        // Small circles come out as crosses, so small domes keep more of their corners.
        int corners = Math.min(radiusX, radiusZ) < SMALL_DOME ? 4 : 2;
        for (int x = wing.minX(); x <= wing.maxX(); x++) {
            for (int z = wing.minZ(); z <= wing.maxZ(); z++) {
                int along = alongX ? x - wing.minX() : z - wing.minZ();
                double middle = (Math.floor((along + 0.5) / length) + 0.5) * length - 0.5;
                double fromX = alongX ? along - middle : x - (wing.minX() + wing.maxX()) / 2D;
                double fromZ = alongX ? z - (wing.minZ() + wing.maxZ()) / 2D : along - middle;
                double outward = Math.pow(Math.pow(Math.abs(fromX) / radiusX, corners) + Math.pow(Math.abs(fromZ) / radiusZ, corners), 1D / corners);
                boolean deck = outward >= 1;
                double height = deck ? 0 : 1 + style.pitch() * Math.min(radiusX, radiusZ) * Math.sqrt(1 - outward * outward);
                raise(x, z, 2 * wing.firstY() + (int) Math.round(2 * height), deck ? null : toward(fromX, fromZ), 0);
                if (Math.abs(fromX) < THIN && Math.abs(fromZ) < THIN && style.ornaments().ribs() > 0) {
                    ribs.add(new RoofRibs(x + 0.5 - fromX, z + 0.5 - fromZ, Math.max(radiusX, radiusZ) + 1, wing.firstY(), 1 + style.pitch() * Math.min(radiusX, radiusZ)));
                }
                if (Math.abs(fromX) < 0.1 && Math.abs(fromZ) < 0.1) {
                    domeTops.add(new int[]{x, z});
                }
            }
        }
    }

    /** The side toward the middle for a column {@code fromX} and {@code fromZ} away from it; null at the middle. */
    private static BlockFace toward(double fromX, double fromZ) {
        if (Math.hypot(fromX, fromZ) < 0.6) {
            return null;
        }
        return Math.abs(fromX) > Math.abs(fromZ) ? fromX < 0 ? BlockFace.EAST : BlockFace.WEST : fromZ < 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    /** A cone, dome or pyramid over an eight-sided or round floor. */
    private void addAngled(RoofWing wing, int reach) {
        double middleX = (wing.minX() + wing.maxX()) / 2D;
        double middleZ = (wing.minZ() + wing.maxZ()) / 2D;
        int columns = (int) Math.ceil((wing.maxX() - wing.minX() + 1) / 2D + reach);
        int[] profile = style.shape() == RoofShape.DOME ? style.domeProfile(columns) : style.profile(columns);
        edgeRise = profile[0];
        int base = 2 * wing.firstY() - (reach == 0 ? 0 : profile[Math.min(reach, profile.length) - 1]);
        for (int x = wing.minX() - reach; x <= wing.maxX() + reach; x++) {
            for (int z = wing.minZ() - reach; z <= wing.maxZ() + reach; z++) {
                double inward = wing.inward(x, z, reach);
                if (inward < 0) {
                    continue;
                }
                int top = style.shape() == RoofShape.DOME ? profile[Math.min((int) Math.floor(inward), columns - 1)] : style.slopeTop(Math.max(0, inward - 0.2));
                boolean edge = wing.inward(x - 1, z, reach) < 0 || wing.inward(x + 1, z, reach) < 0 || wing.inward(x, z - 1, reach) < 0 || wing.inward(x, z + 1, reach) < 0;
                raise(x, z, base + top, toward(x - middleX, z - middleZ), edge ? EDGE : 0);
                if (style.shape() == RoofShape.DOME && x == middleX && z == middleZ) {
                    domeTops.add(new int[]{x, z});
                }
            }
        }
    }

    /** What the roof is painted with where it is neither edge nor wall. */
    private BuildRole paintAt(int x, int y, int z) {
        int count = style.ornaments().ribs();
        if (count == 0 || ribs.isEmpty()) {
            return BuildRole.ROOF;
        }
        RoofRibs nearest = ribs.stream().min(Comparator.comparingDouble(dome -> dome.awayFrom(x, z) / dome.reach())).orElseThrow();
        return nearest.isStripe(x, y, z, count, style.ornaments().twist()) ? BuildRole.SPOT : BuildRole.ROOF;
    }

    private void raise(int x, int z, int top, BlockFace up, int mark) {
        // Where wings are level, the slope that runs on wins over the corner of one that ends.
        boolean runsOn = top == tops.get(x, z) && (marks.get(x, z) & HIP_CORNER) != 0 && (mark & HIP_CORNER) == 0;
        if (top > tops.get(x, z) || runsOn) {
            tops.set(x, z, top);
            uphill.set(x, z, up == null ? FLAT_TOP : up.ordinal());
            marks.set(x, z, mark);
        }
    }

    void draw(Taken taken) {
        draw(taken, (x, y, z) -> false);
    }

    /** Draws it with {@code standing} telling where its eaves run into something, which goes on through them. */
    void draw(Taken taken, Taken standing) {
        drawAround((x, y, z) -> taken.at(x, y, z) || standing.at(x, y, z));
        this.taken = taken;
    }

    private void drawAround(Taken taken) {
        if (volume != null) {
            if (style.isRounded()) {
                drawRounded(taken);
            } else {
                drawSloped(taken);
                drawPosts(taken);
                hangLanterns(taken);
            }
            return;
        }
        tops.each((x, z, top) -> {
            if (top != NONE) {
                drawColumn(x, z, top, taken);
            }
        });
        hangLanterns(taken);
        if (style.shape() == RoofShape.FLAT) {
            drawParapet(taken);
        } else if (style.shape() == RoofShape.DOME) {
            domeTops.forEach(top -> {
                if (style.ornaments().finial() == RoofOrnaments.UNSET) {
                    drawFinial(top[0], top[1], tops.get(top[0], top[1]), taken);
                } else {
                    drawPost(top[0], top[1], BlockShape.facing(BlockForm.WALL, BlockFace.UP), style.ornaments().finial(), taken);
                }
            });
        } else if (style.ornaments().finial() != RoofOrnaments.UNSET || style.ornaments().crest()) {
            drawPosts(taken);
        } else if (style.pitch() >= SPIRE_PITCH) {
            drawFinials(taken);
        }
    }

    private void drawSloped(Taken taken) {
        volume.join();
        volume.eachBlock((x, y, z, shape) -> drawBlock(x, y, z, isTrim(x, y, z) ? BuildRole.TRIM : BuildRole.ROOF, shape, taken));
        tops.each((x, z, top) -> {
            for (int index = 0; top != NONE && index < sloped.size(); index++) {
                if (sloped.get(index).columns().contains(x, 0, z)) {
                    BlockFace up = sloped.get(index).climbsAt(x, z);
                    uphill.set(x, z, up == null ? FLAT_TOP : up.ordinal());
                }
            }
        });
    }

    private boolean isTrim(int x, int y, int z) {
        return !isWithinTop(x, z) && sloped.stream().anyMatch(slopes -> slopes.isTrim(x, y, z) && sloped.stream().noneMatch(other -> other != slopes && other.covers(x, z)));
    }

    private boolean isWithinTop(int x, int z) {
        return sloped.stream().anyMatch(slopes -> slopes.isWithinTop(x, z));
    }

    private void drawRounded(Taken taken) {
        RoundedRoof first = rounded.getFirst();
        Set<List<Integer>> spots = Set.of();
        if (style.shape() == RoofShape.MUSHROOM && style.curves().spots() > 0) {
            List<int[]> skin = new ArrayList<>();
            volume.eachBlock((x, y, z, shape) -> {
                if (volume.isOpenAround(x, y, z) && first.roleOf(y, isUnderBrim(x, y, z)) == BuildRole.ROOF && !taken.at(x, y, z)) {
                    skin.add(new int[]{x, y, z});
                }
            });
            spots = CapSpots.on(skin, style.curves().spots(), first.edge(), style.curves().seed());
        }
        Set<List<Integer>> spotted = spots;
        if (style.shape() != RoofShape.MUSHROOM) {
            rounded.forEach(roof -> ribs.add(roof.ribs(volume.highestY())));
        }
        volume.eachBlock((x, y, z, shape) -> {
            BuildRole role = first.roleOf(y, isUnderBrim(x, y, z));
            boolean between = role == BuildRole.GILL && !first.isGill(x, z);
            BlockShape cut = between ? BlockShape.of(BlockForm.SLAB).onUpperHalf() : style.shape() == RoofShape.MUSHROOM ? BlockShape.FULL : shape;
            drawBlock(x, y, z, spotted.contains(List.of(x, y, z)) ? BuildRole.SPOT : role == BuildRole.ROOF ? paintAt(x, y, z) : role, cut, taken);
        });
        for (RoundedRoof roof : rounded) {
            highestY = Math.max(highestY, roof.tip().draw(mason, taken, style.ornaments().finial()));
            for (BrimTurret turret : roof.turrets()) {
                if (turret.fits(area, taken)) {
                    highestY = Math.max(highestY, turret.draw(mason, style.ornaments().finial() > 0));
                }
            }
        }
    }

    private boolean isUnderBrim(int x, int y, int z) {
        return !volume.isPart(x, y - 1, z) && !volume.isOpenAround(x, y, z);
    }

    private void drawBlock(int x, int y, int z, BuildRole role, BlockShape shape, Taken taken) {
        if (taken.at(x, y, z)) {
            return;
        }
        // Under a block of another roof or a wall the notch would only open what that closes.
        BlockShape cut = !shape.upper() && mason.isUncut(x, y + 1, z) ? BlockShape.FULL : shape;
        mason.put(x, y, z, role, cut);
        lowestY = Math.min(lowestY, y);
        highestY = Math.max(highestY, y);
        if (tops.get(x, z) < 2 * y + 1) {
            stairs.set(x, z, cut.form() == BlockForm.STAIRS && !cut.upper() ? cut.facing().ordinal() + 1 : 0);
        }
        tops.set(x, z, Math.max(tops.get(x, z), cut.form() == BlockForm.SLAB && !cut.upper() ? 2 * y + 1 : 2 * y + 2));
        if (undersides.get(x, z) == NONE || y < undersides.get(x, z)) {
            undersides.set(x, z, y);
            hooks.set(x, z, cut.upper() ? 0 : 1);
        }
    }

    /** A post on every single block a spire ends in, unless two would stand side by side. */
    private void drawFinials(Taken taken) {
        List<int[]> peaks = new ArrayList<>();
        tops.each((x, z, top) -> {
            boolean peak = top != NONE;
            for (BlockFace side : SIDES) {
                peak &= tops.get(x + side.stepX(), z + side.stepZ()) < top;
            }
            if (peak) {
                peaks.add(new int[]{x, z});
            }
        });
        for (int[] peak : peaks) {
            if (peaks.stream().noneMatch(other -> other != peak && Math.max(Math.abs(other[0] - peak[0]), Math.abs(other[1] - peak[1])) < FINIALS_APART)) {
                drawFinial(peak[0], peak[1], tops.get(peak[0], peak[1]), taken);
            }
        }
    }

    /** Posts of the role finial on both ends of every ridge and on the corners of a flat top, with the railing between them. */
    private void drawPosts(Taken taken) {
        for (RoofWing wing : wings) {
            RidgeLine line = RidgeLine.of(style, wing, sloped.isEmpty() ? null : sloped.get(wings.indexOf(wing)));
            if (style.ornaments().crest()) {
                for (int[] column : line.columns()) {
                    drawPost(column[0], column[1], BlockShape.of(BlockForm.FENCE), 1, taken);
                }
            }
            for (int[] end : line.ends()) {
                drawPost(end[0], end[1], BlockShape.facing(BlockForm.WALL, BlockFace.UP), style.ornaments().finial() == RoofOrnaments.UNSET ? style.ornaments().crest() ? CREST_CORNER : 0
                        : style.ornaments().finial(), taken);
            }
        }
    }

    /** A light under every corner of the eaves: one block in from it where there is room before the walls. */
    private void hangLanterns(Taken taken) {
        int reach = style.overhang();
        if (!style.ornaments().lanterns() || reach == 0) {
            return;
        }
        for (RoofWing wing : wings) {
            for (int corner = 0; corner < 4 && wing.shape() == PlanShape.SQUARE; corner++) {
                boolean east = (corner & 1) == 1;
                boolean south = (corner & 2) == 2;
                if (south ? wing.openSouth() : wing.openNorth()) {
                    continue;
                }
                int out = Math.max(1, reach - 1);
                hangLantern(east ? wing.maxX() + out : wing.minX() - out, south ? wing.maxZ() + out : wing.minZ() - out, taken);
            }
        }
    }

    private void hangLantern(int x, int z, Taken taken) {
        int y = undersides.get(x, z) - 1;
        if (undersides.get(x, z) == NONE || taken.at(x, y, z) || mason.has(x, y, z) || wings.stream().anyMatch(wing -> wing.covers(x, z))) {
            return;
        }
        if (hooks.get(x, z) == 0) {
            mason.full(x, y + 1, z, BuildRole.TRIM);
        }
        mason.put(x, y, z, BuildRole.LIGHT, BlockShape.FULL.with("hanging", "true"));
        lowestY = Math.min(lowestY, y);
    }

    private void drawPost(int x, int z, BlockShape shape, int height, Taken taken) {
        int topY = topY(x, z);
        if (topY == NONE || height == 0 || taken.at(x, topY + 1, z) || isWithinTop(x, z)) {
            return;
        }
        mason.full(x, topY, z, isTrim(x, topY, z) || (marks.get(x, z) & (EDGE | VERGE)) != 0 ? BuildRole.TRIM : BuildRole.ROOF);
        for (int y = topY + 1; y <= topY + height; y++) {
            mason.put(x, y, z, BuildRole.FINIAL, shape);
        }
        highestY = Math.max(highestY, topY + height);
    }

    private void drawFinial(int x, int z, int top, Taken taken) {
        int y = Math.floorDiv(top - 1, 2) + 1;
        if (taken.at(x, y, z)) {
            return;
        }
        if (Math.floorMod(top, 2) == 1) {
            mason.full(x, y - 1, z, BuildRole.ROOF);
        }
        mason.put(x, y, z, BuildRole.TRIM, BlockShape.of(BlockForm.WALL));
        highestY = Math.max(highestY, y);
    }

    private void drawColumn(int x, int z, int top, Taken taken) {
        BlockFace up = uphill.get(x, z) == FLAT_TOP ? null : BlockFace.values()[uphill.get(x, z)];
        int lowestBeside = top;
        int lowestAlong = top;
        for (BlockFace side : SIDES) {
            int beside = tops.get(x + side.stepX(), z + side.stepZ());
            if (beside != NONE) {
                lowestBeside = Math.min(lowestBeside, beside);
                lowestAlong = up == null || side == up || side == up.opposite() ? Math.min(lowestAlong, beside) : lowestAlong;
            }
        }
        boolean edge = (marks.get(x, z) & EDGE) != 0;
        boolean verge = (marks.get(x, z) & VERGE) != 0;
        int exposed = edge ? Math.max(edgeRise, top - lowestBeside) : top - lowestBeside;
        // On a round roof the notch of a stair may face the side of the next column, so those reach a block deeper.
        int bottom = top - Math.max(1, exposed) - (!edge && (style.even() || angled && up != null) ? 2 : 0);
        if (angled && up == null && !edge) {
            // The tip has to stand between the blocks around it, not on their edges.
            bottom = Math.min(bottom, lowestBeside - 1);
        }
        // People walk on a flat roof, so it is paved like the edges around it.
        boolean trim = verge || edge || style.shape() == RoofShape.FLAT;
        int topY = Math.floorDiv(top - 1, 2);
        int underside = topY;
        BuildRole role = trim ? BuildRole.TRIM : paintAt(x, topY, z);
        slabs.set(x, z, 0);
        stairs.set(x, z, 0);
        if (!taken.at(x, topY, z)) {
            if (Math.floorMod(top, 2) == 1) {
                mason.slab(x, topY, z, role);
            } else if (exposed >= 2 && up != null) {
                mason.stairs(x, topY, z, role, up);
                stairs.set(x, z, up.ordinal() + 1);
            } else if (exposed == 1 && style.shape() != RoofShape.FLAT) {
                mason.slabUnder(x, topY, z, role);
                slabs.set(x, z, topY - 1 < Math.floorDiv(bottom, 2) ? 1 : 0);
            } else {
                mason.full(x, topY, z, role);
            }
            lowestY = Math.min(lowestY, topY);
            highestY = Math.max(highestY, topY);
        }
        for (int y = topY - 1; y >= Math.floorDiv(bottom, 2); y--) {
            if (!taken.at(x, y, z)) {
                // Where a gable stands behind a lower roof, only its rim is trim.
                mason.full(x, y, z, verge && y < Math.floorDiv(lowestAlong, 2) ? BuildRole.GABLE : trim ? BuildRole.TRIM : paintAt(x, y, z));
            }
            underside = y;
        }
        hooks.set(x, z, underside < topY || !(Math.floorMod(top, 2) == 0 && exposed == 1) ? 1 : 0);
        if (verge && up != null && exposed == 2 && !edge && !taken.at(x, underside - 1, z)) {
            mason.stairsUnder(x, underside - 1, z, role, up.opposite());
            hooks.set(x, z, 0);
        }
        undersides.set(x, z, underside);
    }

    private void drawParapet(Taken taken) {
        List<int[]> rim = new ArrayList<>();
        tops.each((x, z, top) -> {
            if (top != NONE && isRim(x, z)) {
                rim.add(new int[]{x, z});
            }
        });
        double middleX = rim.stream().mapToInt(column -> column[0]).average().orElse(0);
        double middleZ = rim.stream().mapToInt(column -> column[1]).average().orElse(0);
        if (angled) {
            // Merlons take turns along the way around, as the rim runs at an angle to the grid.
            rim.sort(Comparator.comparingDouble(column -> Math.atan2(column[1] - middleZ, column[0] - middleX)));
        }
        for (int index = 0; index < rim.size(); index++) {
            int x = rim.get(index)[0];
            int z = rim.get(index)[1];
            boolean corner = !angled && isCorner(x, z);
            drawParapetColumn(x, z, corner, corner || Math.floorMod(angled ? index : x + z, 2) == 0, taken);
        }
    }

    private void drawParapetColumn(int x, int z, boolean corner, boolean merlon, Taken taken) {
        int deckY = Math.floorDiv(tops.get(x, z) - 1, 2);
        for (int step = 1; step <= style.parapet(); step++) {
            if (!taken.at(x, deckY + step, z)) {
                mason.full(x, deckY + step, z, BuildRole.UPPER);
            }
        }
        int capY = deckY + style.parapet() + 1;
        if (style.parapet() > 0 && !taken.at(x, capY, z)) {
            if (corner && !style.battlements()) {
                mason.full(x, capY, z, BuildRole.UPPER);
                mason.slab(x, capY + 1, z, BuildRole.TRIM);
            } else if (style.battlements() && merlon) {
                mason.full(x, capY, z, BuildRole.UPPER);
            } else if (!mason.isUncut(x, capY, z)) {
                mason.slab(x, capY, z, BuildRole.TRIM);
            }
        }
        highestY = Math.max(highestY, style.parapet() == 0 ? deckY : corner && !style.battlements() ? capY + 1 : capY);
    }

    private boolean isRim(int x, int z) {
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepZ = -1; stepZ <= 1; stepZ++) {
                if ((!angled || stepX == 0 || stepZ == 0) && tops.get(x + stepX, z + stepZ) == NONE) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isCorner(int x, int z) {
        boolean openX = tops.get(x - 1, z) == NONE || tops.get(x + 1, z) == NONE;
        boolean openZ = tops.get(x, z - 1) == NONE || tops.get(x, z + 1) == NONE;
        return openX && openZ;
    }

    /** Fills the wall columns up to the underside of the roof, with posts carried on through the gable. */
    void closeGables(WallColumns walls, int firstY, List<int[]> posts) {
        if (!sloped.isEmpty()) {
            tops.each((x, z, top) -> {
                boolean isEnd = top != NONE && walls.at(x, z) && sloped.stream().anyMatch(slopes -> slopes.isUnderEnd(x, z));
                boolean post = posts.stream().anyMatch(column -> column[0] == x && column[1] == z);
                for (int y = firstY; isEnd && y <= topY(x, z); y++) {
                    if (volume.isUnder(x, y, z)) {
                        drawGable(x, y, z, post);
                    } else if (volume.isOpenBelow(x, y, z) && !taken.at(x, y, z)) {
                        mason.full(x, y, z, isTrim(x, y, z) ? BuildRole.TRIM : BuildRole.ROOF);
                    }
                }
            });
            return;
        }
        undersides.each((x, z, underside) -> {
            if (underside == NONE || !walls.at(x, z)) {
                return;
            }
            boolean post = posts.stream().anyMatch(column -> column[0] == x && column[1] == z);
            for (int y = firstY; y < underside; y++) {
                drawGable(x, y, z, post);
            }
            if (underside >= firstY && slabs.get(x, z) == 1) {
                mason.full(x, underside, z, skinAt(x, underside, z));
            }
        });
    }

    /** Closes the house where it goes up behind the top of a lower roof beside it, also behind the notches of its stairs. */
    void closeSteps(WallColumns house, int firstY) {
        undersides.each((x, z, underside) -> {
            for (int y = firstY; rounded.isEmpty() && house.at(x, z) && y < underside; y++) {
                if (!mason.has(x, y, z) && isOverRoofBeside(x, y, z)) {
                    mason.full(x, y, z, y == underside - 1 ? paintAt(x, y, z) : BuildRole.GABLE);
                }
            }
        });
    }

    /** Closes what stays open where it meets the walls and the other roofs, once all of them stand. */
    void closeNotches(WallColumns house, List<RoofDrawing> roofs) {
        undersides.each((x, z, underside) -> {
            int topY = topY(x, z);
            if (underside != NONE && mason.isUncut(x, topY + 1, z) && mason.has(x, topY, z) && !mason.isUncut(x, topY, z)) {
                fillTop(x, z);
            }
            for (int y = lowestY; house.at(x, z) && y < underside; y++) {
                if (!mason.has(x, y, z) && isBesideNotch(x, y, z, roofs)) {
                    mason.full(x, y, z, BuildRole.GABLE);
                }
            }
        });
    }

    /** Whether a roof this one ends at is open half a block beside the space. */
    private boolean isBesideNotch(int x, int y, int z, List<RoofDrawing> roofs) {
        for (BlockFace side : SIDES) {
            int besideX = x + side.stepX();
            int besideZ = z + side.stepZ();
            if (wings.stream().noneMatch(wing -> wing.covers(besideX, besideZ)) && !mason.has(besideX, y + 1, besideZ)
                    && roofs.stream().anyMatch(other -> other != this && other.isNotched(besideX, y, besideZ, side.opposite()))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a block of it is there, whatever was drawn over it since. */
    boolean isAt(int x, int y, int z) {
        return undersides.get(x, z) != NONE && y >= undersides.get(x, z) && y <= topY(x, z) && mason.has(x, y, z);
    }

    private boolean isOverRoofBeside(int x, int y, int z) {
        for (BlockFace side : SIDES) {
            int besideX = x + side.stepX();
            int besideZ = z + side.stepZ();
            boolean over = undersides.get(besideX, besideZ) != NONE && y > undersides.get(besideX, besideZ) && (y == topY(besideX, besideZ) + 1 || !mason.has(besideX, y, besideZ));
            if ((over || isNotched(besideX, y, besideZ, side.opposite())) && !taken.at(besideX, y, besideZ)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the block is a slab or stairs of the roof whose open upper half is not closed toward {@code side}. */
    private boolean isNotched(int x, int y, int z, BlockFace side) {
        if (volume != null) {
            return volume.isNotched(x, y, z, side);
        }
        int tall = stairs.get(x, z);
        return tops.get(x, z) == 2 * y + 1 || topY(x, z) == y && tall != 0 && tall != side.ordinal() + 1;
    }

    /** Carries walls that end under a leaning roof on up to it, where the space over them is open to the eaves. */
    void raiseWalls(int firstY) {
        for (int y = firstY + 1; !sloped.isEmpty() && style.curves().bend() > 0 && y < highestY; y++) {
            List<int[]> open = new ArrayList<>();
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    if (isAttic(x, y, z) && mason.isUncut(x, y - 1, z) && seesEaves(x, y - 1, z)) {
                        open.add(new int[]{x, z});
                    }
                }
            }
            for (int[] column : open) {
                mason.full(column[0], y, column[1], BuildRole.GABLE);
            }
        }
    }

    private boolean isAttic(int x, int y, int z) {
        return volume.isUnder(x, y, z) && !mason.has(x, y, z);
    }

    /** Whether nothing stands between a wall and the roof on one of its sides. */
    private boolean seesEaves(int x, int y, int z) {
        for (BlockFace side : SIDES) {
            int out = 1;
            while (isAttic(x + out * side.stepX(), y, z + out * side.stepZ())) {
                out++;
            }
            if (out > 1 && volume.isPart(x + out * side.stepX(), y, z + out * side.stepZ())) {
                return true;
            }
        }
        return false;
    }

    private void drawGable(int x, int y, int z, boolean post) {
        if (post) {
            mason.beam(x, y, z, BuildRole.FRAME, BlockFace.UP);
        } else {
            mason.full(x, y, z, BuildRole.GABLE);
        }
    }

    /** The height of the lowest roof block in the column; {@link Integer#MIN_VALUE} where there is no roof. */
    int undersideY(int x, int z) {
        return undersides.get(x, z);
    }

    /** The side the roof climbs toward at the column; null at a ridge and where there is no roof. */
    BlockFace slopeAt(int x, int z) {
        int up = uphill.get(x, z);
        return up == FLAT_TOP ? null : BlockFace.values()[up];
    }

    /** The height of the highest roof block in the column; {@link Integer#MIN_VALUE} where there is no roof. */
    int topY(int x, int z) {
        int top = tops.get(x, z);
        return top == NONE ? NONE : Math.floorDiv(top - 1, 2);
    }

    /** Makes a whole block of the stairs or slab a column ends in, so that nothing stays open under what stands on it. */
    void fillTop(int x, int z) {
        int topY = topY(x, z);
        if (topY != NONE && !taken.at(x, topY, z)) {
            mason.full(x, topY, z, skinAt(x, topY, z));
        }
    }

    private BuildRole skinAt(int x, int y, int z) {
        return isTrim(x, y, z) || (marks.get(x, z) & (EDGE | VERGE)) != 0 ? BuildRole.TRIM : paintAt(x, y, z);
    }

    RoofShape shape() {
        return style.shape();
    }

    int overhang() {
        return style.overhang();
    }

    int lowestY() {
        return lowestY;
    }

    int highestY() {
        return highestY;
    }
}
