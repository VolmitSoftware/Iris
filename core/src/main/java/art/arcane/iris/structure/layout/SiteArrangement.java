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
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** Where a pattern puts its objects, before the site has found its ground. */
final class SiteArrangement {
    /** Free blocks between the outermost objects and the edge of the site. */
    static final int EDGE = 2;
    /** The same around a center that stands alone. */
    static final int LONE_EDGE = 5;
    private static final int MIN_SCATTER = 6;
    /** Free blocks between the rows of a grid and what its path leads to. */
    private static final int HEAD_GAP = 3;
    private static final double SCATTER_ROOM = 0.7D;
    /** How much of its size the largest object needs to find a place beside the center on most sides. */
    private static final double BESIDE_CENTER = 0.75D;
    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

    private final IrisSiteLayout settings;
    private final LayoutContext context;
    private final PieceDraw objects;
    private final PieceDraw.Option center;
    private final int spacing;
    private final int count;
    private final double radius;
    private final int limit;
    private final List<Spot> spots;
    private SiteArea area;
    /** Where a terrace may end, from the far end to the entrance. */
    private double[] breaks = {};

    /**
     * @param center what the others are arranged around; null for nothing
     * @param radius the radius asked for; 0 makes it as large as the objects need
     * @param limit  how far from its middle the site may reach
     */
    SiteArrangement(IrisSiteLayout settings, LayoutContext context, PieceDraw objects, PieceDraw.Option center, int spacing, int count, double radius, int limit) {
        this.settings = settings;
        this.context = context;
        this.objects = objects;
        this.center = center;
        this.spacing = spacing;
        this.count = count;
        this.radius = radius;
        this.limit = limit;
        this.spots = objects.isEmpty() ? alone() : switch (settings.getPattern()) {
            case RING -> ring();
            case GRID -> grid();
            case AXIS -> axis();
            case SCATTER -> scatter();
        };
    }

    /** The outline around the position the site was asked for at; null when the objects do not fit in its reach. */
    SiteArea area() {
        return area == null || Math.max(area.across(), area.along()) > limit + EDGE ? null : area;
    }

    /** The spots of the objects. A SCATTER site has none of its own, only ones to judge its ground by. */
    List<Spot> spots() {
        return spots;
    }

    double[] breaks() {
        return breaks;
    }

    private List<Spot> alone() {
        int edge = settings.getGround() == SiteGround.KEEP ? EDGE : LONE_EDGE;
        area = new SiteArea(context.x(), context.z(), BlockFace.NORTH, center.size().width() / 2 + edge, center.size().depth() / 2 + edge, false);
        return List.of();
    }

    private List<Spot> ring() {
        int size = Math.max(objects.width(), objects.depth());
        int room = size + spacing;
        double nearest = center == null ? size : centerReach() + spacing + size / 2D + 1;
        double inner = radius <= 0 ? Math.max(nearest, count * room / (2 * Math.PI)) : Math.max(nearest, radius);
        inner = Math.min(inner, limit - EDGE - size / 2D);
        if (inner < nearest) {
            return List.of();
        }
        List<Spot> spots = new ArrayList<>();
        double outer = inner;
        for (int ring = 0; ring < Math.max(1, settings.getRings()); ring++) {
            double reach = inner + ring * room;
            if (reach + size / 2D + EDGE > limit) {
                break;
            }
            outer = reach;
            int around = Math.min((int) Math.round(count * reach / inner), (int) Math.floor(2 * Math.PI * reach / (size + 1)));
            for (int index = 0; index < around; index++) {
                double angle = 2 * Math.PI * (index + 0.5D) / around;
                spots.add(new Spot(Math.sin(angle) * reach, Math.cos(angle) * reach, reach));
            }
        }
        int across = (int) Math.ceil(outer + size / 2D) + EDGE;
        area = new SiteArea(context.x(), context.z(), BlockFace.NORTH, across, across, true);
        double edge = outer;
        return spots.stream().map(spot -> spot.zoned(edge)).toList();
    }

    /** Rows from the entrance on, also on both sides of the center where they pass it. What the last row has too few objects for is left out next to the path. */
    private List<Spot> grid() {
        PieceSize common = objects.common();
        boolean turned = settings.getFacing() != SiteFacing.AXIS;
        int width = turned ? Math.max(common.width(), common.depth()) : common.width();
        int depth = turned ? width : common.depth();
        int aisle = settings.getPath() == null ? 0 : settings.getPathWidth() + 2;
        double cellAcross = width + spacing;
        double cellAlong = depth + spacing;
        int columns = Math.max(1, (int) Math.round(Math.sqrt(count * cellAlong / cellAcross)));
        if (aisle > 0 && columns % 2 != 0) {
            columns++;
        }
        columns = Math.min(columns, (int) Math.floor((2 * (limit - EDGE) - aisle + spacing) / cellAcross));
        if (columns < 1 || aisle > 0 && columns < 2) {
            return List.of();
        }
        int head = center == null ? 0 : center.size().depth() + Math.max(HEAD_GAP, spacing);
        double besideHead = center == null ? 0 : (center.size().width() + width) / 2D + 1;
        int most = (int) Math.floor((2 * (limit - EDGE) + spacing) / cellAlong);
        double half = 0;
        List<Spot> spots = List.of();
        for (int rows = (int) Math.ceil((head + depth + spacing) / cellAlong); rows <= most && spots.size() < count; rows++) {
            half = (rows * cellAlong - spacing) / 2D;
            spots = new ArrayList<>();
            double farthest = Math.hypot(columns * cellAcross + aisle, rows * cellAlong) / 2;
            for (int index = 0; index < rows * columns; index++) {
                int fromEdge = index % columns / 2;
                double sideways = (index % columns % 2 == 0 ? -1 : 1) * (((columns - 1) / 2D - fromEdge) * cellAcross + aisle / 2D);
                double ahead = half - depth / 2D - index / columns * cellAlong;
                if (Math.abs(sideways) >= besideHead || ahead - depth / 2D >= head - half) {
                    spots.add(new Spot(sideways, ahead, Math.hypot(sideways, ahead) / farthest));
                }
            }
        }
        if (spots.isEmpty()) {
            return spots;
        }
        area = new SiteArea(context.x(), context.z(), BlockFace.NORTH,
                (int) Math.ceil(Math.max((columns * cellAcross - spacing + aisle) / 2D, center == null ? 0 : center.size().width() / 2D)) + EDGE,
                (int) Math.ceil(half) + EDGE, false);
        return spots.subList(0, Math.min(count, spots.size()));
    }

    private List<Spot> axis() {
        int across = settings.getFacing() == SiteFacing.AXIS ? objects.width() : settings.getFacing() == SiteFacing.RANDOM ? across() : objects.depth();
        int along = settings.getFacing() == SiteFacing.AXIS ? objects.depth() : settings.getFacing() == SiteFacing.RANDOM ? along() : objects.width();
        int step = along + spacing;
        int head = center == null ? 0 : center.size().depth() + spacing;
        int pairs = Math.min(Math.ceilDiv(count, 2), (2 * (limit - EDGE) - head) / step);
        if (pairs < 1) {
            return List.of();
        }
        double half = (pairs * step - spacing + head) / 2D;
        double sideways = settings.getPathWidth() / 2D + 1 + across / 2D;
        List<Spot> spots = new ArrayList<>();
        breaks = new double[center == null ? pairs - 1 : pairs];
        for (int pair = 0; pair < pairs; pair++) {
            double ahead = half - along / 2D - pair * step;
            if (pair < breaks.length) {
                breaks[breaks.length - 1 - pair] = ahead - along / 2D - 1;
            }
            double zone = (pair + 0.5D) / pairs;
            spots.add(new Spot(-sideways, ahead, 1 - zone));
            spots.add(new Spot(sideways, ahead, 1 - zone));
        }
        area = new SiteArea(context.x(), context.z(), BlockFace.NORTH,
                (int) Math.ceil(Math.max(sideways + across / 2D, center == null ? 0 : center.size().width() / 2D)) + EDGE,
                (int) Math.ceil(half) + EDGE, false);
        return spots;
    }

    private List<Spot> scatter() {
        int size = Math.max(objects.width(), objects.depth());
        double needed = radius > 0 ? Math.max(radius, Math.max(size, center == null ? 0 : centerReach() + spacing + size * BESIDE_CENTER))
                : Math.max(MIN_SCATTER, Math.sqrt(count) * (size + spacing) * SCATTER_ROOM + centerReach());
        int across = (int) Math.ceil(Math.min(needed, limit - EDGE)) + EDGE;
        area = across < size + EDGE ? null : new SiteArea(context.x(), context.z(), BlockFace.NORTH, across, across, true);
        List<Spot> judged = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            double zone = Math.sqrt((index + 0.5D) / count);
            judged.add(new Spot(Math.sin(index * GOLDEN_ANGLE) * zone * (across - EDGE), Math.cos(index * GOLDEN_ANGLE) * zone * (across - EDGE), zone));
        }
        return judged;
    }

    /** How much room an object takes from side to side, turned the way the settings turn it. */
    private int across() {
        return settings.getFacing() == SiteFacing.AXIS ? objects.width() : Math.max(objects.width(), objects.depth());
    }

    private int along() {
        return settings.getFacing() == SiteFacing.AXIS ? objects.depth() : Math.max(objects.width(), objects.depth());
    }

    private double centerReach() {
        return center == null ? 0 : Math.max(center.size().width(), center.size().depth()) / 2D;
    }

    /** What an object of common size takes at every spot, after the center when there is one. */
    List<LayoutBounds> plots(SiteArea on) {
        List<LayoutBounds> plots = new ArrayList<>(spots.size() + 1);
        if (center != null) {
            plots.add(plotOfCenter(on));
        }
        int side = (int) Math.round(Math.max(objects.typicalWidth(), objects.typicalDepth()));
        PieceSize size = new PieceSize(side, side, 1, 0);
        for (Spot spot : spots) {
            plots.add(size.footprint(on.worldX(spot.sideways(), spot.ahead()), on.worldZ(spot.sideways(), spot.ahead()), on.front()));
        }
        return plots;
    }

    private LayoutBounds plotOfCenter(SiteArea on) {
        Spot spot = spotOfCenter(on);
        return center.size().footprint(on.worldX(spot.sideways(), spot.ahead()), on.worldZ(spot.sideways(), spot.ahead()), on.front());
    }

    Spot spotOfCenter(SiteArea on) {
        double ahead = settings.getPattern() == SitePattern.AXIS || settings.getPattern() == SitePattern.GRID ? -(on.along() - EDGE - center.size().depth() / 2D) : 0;
        return new Spot(0, ahead, 0);
    }

    record Spot(double sideways, double ahead, double zone) {
        Spot zoned(double edge) {
            return new Spot(sideways, ahead, edge <= 0 ? 0 : zone / edge);
        }
    }
}
