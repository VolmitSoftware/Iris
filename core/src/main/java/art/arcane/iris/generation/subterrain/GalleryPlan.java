package art.arcane.iris.generation.subterrain;

import art.arcane.iris.generation.runtime.ThreadSlots;

import static art.arcane.iris.generation.subterrain.IrisGalleryLayout.*;
import static java.lang.Math.*;

/** Local u runs along the gallery, v across it and y starts at the bottom of its envelope. */
final class GalleryPlan {
    @FunctionalInterface
    interface Noise {
        double at(double u, double v, long salt);
    }

    private final SubterrainPlan.Options origin;
    private final SubterrainPlanner.Definition spec;
    private final IrisGalleryLayout layout;
    private final Noise noise;
    private final long seed;
    private final double phase;
    private final int base, length, radius, height, depth;
    private final ThreadSlots<Cache> cache = new ThreadSlots<>(Cache::new);

    GalleryPlan(SubterrainPlan.Options origin, long seed, double phase, Noise noise) {
        this.origin = origin;
        this.seed = seed;
        this.phase = phase;
        this.noise = noise;
        spec = origin.definition();
        layout = spec.layout();
        base = origin.centerY() - spec.height() / 2;
        length = spec.length() / 2;
        radius = spec.radius();
        height = spec.height();
        depth = spec.fluidDepth();
    }

    private SubterrainPosition position(int u, int y, int v) {
        return new SubterrainPosition(origin.centerX() + (origin.rotated() ? v : u), base + y,
                origin.centerZ() + (origin.rotated() ? u : v));
    }

    SubterrainPosition anchor() {
        // Prefer a viewpoint on a protected route, even when the centre is fluid or solid.
        int start = switch (layout) {
            case GEODE, STILLWATER, OASIS, JAWS, FALLEN_COLUMN -> -length * 3 / 4;
            default -> 0;
        };
        for (int i = 0; i <= 2 * radius; i++) {
            int v = column(start, 0).path + alternating(i);
            SubterrainPosition found = landing(start, v);
            if (found != null) return found;
        }
        for (int i = 0; i <= 2 * length; i++) {
            int u = alternating(i);
            for (int v = -radius; v <= radius; v++) {
                Column column = column(u, v);
                if (column.edge <= 0) continue;
                for (int y = column.floor + 1; y < column.roof; y++) {
                    if (column.sample(y).occupied()) return position(u, y, v);
                }
            }
        }
        throw new IllegalStateException("Empty gallery " + origin.id());
    }

    private static int alternating(int i) {
        return (i & 1) == 0 ? i / 2 : -(i + 1) / 2;
    }

    SubterrainPosition landing(int u, int v) {
        if (abs(u) > length || abs(v) > radius) return null;
        Column column = column(u, v);
        if (column.edge <= 0) return null;
        SubterrainPosition fallback = null;
        for (int y = column.roof - 2; y > column.floor; y--) {
            SubterrainCell feet = column.sample(y);
            if (feet.kind() != SubterrainCell.Kind.AIR) continue;
            SubterrainCell support = column.sample(y - 1);
            if (support.solid() && !support.material().startsWith("minecraft:amethyst_cluster")
                    && column.sample(y + 1).kind() == SubterrainCell.Kind.AIR) {
                if (feet.room().reservedPassage()) return position(u, y, v);
                fallback = position(u, y, v);
            }
        }
        return fallback;
    }

    SubterrainCell sample(int u, int worldY, int v) {
        return column(u, v).sample(worldY - base);
    }

    // Fluid checks revisit the four neighbours repeatedly during vertical scans.
    private final class Cache {
        final Column[] columns = new Column[8];
        int next;
    }

    private Column column(int u, int v) {
        Cache local = cache.get();
        for (Column c : local.columns) {
            if (c != null && c.u == u && c.v == v) return c;
        }
        Column c = new Column(u, v);
        local.columns[local.next++ & 7] = c;
        return c;
    }

    private static double sq(double d) {
        return d * d;
    }

    private static double repeat(double x, double step) {
        return x - step * rint(x / step);
    }

    private static double dome(double d) {
        return sqrt(max(0, 1 - d * d));
    }

    private boolean river() {
        return depth > 0 && (layout == ARCHES || layout == GORGE);
    }

    // All columns across a section share one centerline, including its dry bank.
    private double riverBend(int u, double warp) {
        double scale = max(20, radius * 1.55);
        double reach = min(radius * .56, radius - 9);
        return reach * warp * (.76 * noise.at(u / scale, 0, 241)
                + .24 * noise.at(u / (scale * .43), 0, 243));
    }

    private final class Column {
        final int u, v;
        final double along, relief, bend, cross, distance, ripple, radial;
        final double trunk, trunkSize;
        final long hash;
        int floor, roof, head, path, walk;
        double edge;
        boolean child;
        private final SubterrainCell[] cells = new SubterrainCell[5];

        Column(int u, int v) {
            this.u = u;
            this.v = v;
            along = u / (double) length;
            hash = SubterrainPlanner.mix(seed ^ 72871L * u ^ 413087L * v);
            double warp = spec.shapeWarp();
            relief = warp * (noise.at(u / 13., v / 11., 223) + .45 * noise.at(u / 4., v / 5., 227));
            ripple = sin(u * .19 + phase);
            bend = river() ? riverBend(u, warp) : layout == GEODE ? 0 : radius * warp * (.13 * sin(u / 17. + phase) + .04 * ripple);
            cross = v - bend;
            distance = abs(cross);
            radial = sqrt((double) u * u + (double) v * v);
            double width = radius * (.83 + .10 * relief + .05 * ripple)
                    * dome(pow(min(1, abs(along)), 4));
            edge = min(min(radius - abs(v), length - abs(u)), width - distance);
            floor = max(0, (int) round(1 + relief * 1.7));
            roof = (int) round(height * (.46 + .40 * dome(distance / max(1, width)) + .12 * relief));
            head = depth;
            path = (int) round(bend);
            child = along + .14 * relief > .28;

            int spacing = max(6, spec.pillarSpacing());
            int row = (int) round((double) v / spacing);
            int shift = (row & 1) * spacing / 2;
            int col = (int) round((u - shift) / (double) spacing);
            long point = SubterrainPlanner.mix(seed ^ col * 393241L ^ row * 715829L);
            double du = u - shift - col * spacing + ((point & 255) / 255. - .5) * spacing * .34;
            double dv = v - row * spacing + (((point >>> 8) & 255) / 255. - .5) * spacing * .34;
            trunk = sqrt(du * du + dv * dv);
            trunkSize = spacing * (.19 + .11 * ((point >>> 16) & 255) / 255.);
            shape();
            edge = min(edge, min(radius - abs(v), length - abs(u)));
            floor = clamp(floor, 0, height - 4);
            roof = clamp(roof, max(floor, head) + 4, height);
            walk = max(floor, head);
            if (layout == FALLEN_COLUMN || layout == WAVE) walk = deck();
            if (layout == GEODE) walk = (int) round(height * .5 - sphereRadius() * .48 - 2.3);
        }

        private void shape() {
            if (river()) {
                double warp = spec.shapeWarp();
                double basin = warp * noise.at(u / 16., 0, 247);
                double bank = max(1.9, 3.55 + 1.5 * basin + .82 * relief);
                double span = (layout == ARCHES ? .69 : .56) * radius;
                double width = max(7.5, span * (1 + basin * .28) + relief);
                // Narrow the outside bank on tight turns instead of clipping it at the box.
                width = min(width, radius - signum(cross) * bend - .55);
                edge = width - distance;
                path = (int) round(bend - 5.5);
                child = distance > bank;
                double rise = max(0, distance - bank);
                floor = distance < bank ? 0 : head + (int) max(0, (rise - 3) * 1.15 + relief);
                if (abs(v - path) <= 1) floor = head;
                roof = (int) round(height * (.29 + .49 * dome(distance / width)
                        + warp * .14 * noise.at(u / 22., 0, 251) + .11 * relief));
                return;
            }
            switch (layout) {
                case STILLWATER -> {
                    path = (int) round(bend - radius * .55 * dome(pow(min(1, abs(along)), 4)));
                    boolean island = hypot((u - .52 * length) * .8, cross - radius * .13) < 4.5 + relief;
                    boolean bank = edge < 2 || abs(v - path) <= 2 || along < -.82;
                    floor = island || bank ? head : (int) clamp(round(.4 + relief), 0, max(0, head - 1));
                    roof = head + 5 + (int) round(clamp(relief * 1.6, -1, 1));
                    if (along < -.81) {
                        edge = min(edge, 3.5 + relief - abs(v - path));
                        roof = head + 4;
                    }
                }
                case SPLIT_BEDS, SEDIMENT -> {
                    roof = height - 1 + (int) round(relief);
                    floor = 0;
                }
                case HANGING_GARDEN -> {
                    floor = max(0, (int) round(.5 + relief));
                    roof -= (int) (max(0, sin(v * .59 + u * .13 + phase)) * (child ? 6 : 3));
                }
                case BROKEN_STAIR, SLABS -> {
                    double side = signum(cross) * sin(u * .11 + phase);
                    double shelf = (distance / radius - .34 + .14 * side + relief * .08) * 4;
                    if (layout == SLABS) {
                        shelf = 2.5 + 2 * sin(u * .12 + phase) + signum(cross);
                        if (abs(cross - .33 * u) < 2.5) shelf = 0;
                    }
                    floor = (int) (max(0, floor(shelf)) * height / 10);
                    path = (int) round(bend + radius * .16 * sin(u * .052 + phase));
                    if (layout == BROKEN_STAIR) roof = max(roof, height * 4 / 5);
                    child = distance > radius * .51;
                }
                case FALLEN_COLUMN -> {
                    path = (int) round(u * radius * .40 / length);
                    if (abs(along) > .59 + .06 * relief) floor = deck();
                    else floor = 0;
                    roof = max(roof, deck() + 6);
                    child = abs(along) > .51;
                }
                case OASIS -> {
                    double basin = hypot(u - .50 * length, cross);
                    double passage = 4 + 1.6 * ripple + relief - distance;
                    edge = max(passage, radius * .75 + relief - basin);
                    child = basin < radius * .78;
                    floor = basin < radius * .38 + relief ? 0 : head + (int) round(max(0, relief));
                    roof = head + 5 + (int) (relief + (height - head - 6) * dome(basin / (.8 * radius)));
                    path += (int) round(radius * .52 * dome((u - .5 * length) / (.71 * radius)));
                }
                case GEODE -> {
                    floor = 0;
                    roof = height;
                    edge = min(radius - abs(v), length - abs(u));
                    child = u > sphereRadius() * .72;
                }
                case RIMSTONE -> {
                    double band = (along + 1) * spec.terraceCount() / 2. + .12 * sin(v * .23 + phase) + .055 * relief;
                    int index = clamp((int) floor(band), 0, spec.terraceCount() - 1);
                    int rise = max(1, (height / 3) / spec.terraceCount());
                    head = min(height - 5, depth + index * rise);
                    path -= (int) round(radius * .51);
                    boolean rim = abs(repeat(band, 1)) < .079 + .025 * relief || edge <= 2 || abs(v - path) <= 2;
                    floor = rim ? head + (relief > .55 && abs(v - path) > 2 ? 1 : 0) : head - depth;
                    roof = max(head + 5, roof - index);
                }
                case WAVE -> {
                    path += (int) round(radius * .18);
                    floor = 0;
                    roof = max(deck() + 6, (int) (height * (.91 + .07 * relief)));
                }
                case JAWS -> {
                    child = along < .04;
                    roof = (int) (height * (.61 + .31 * tanh(6 * along) + .07 * relief));
                }
                case COMPASS -> {
                    child = abs(along) > .56;
                    path += (int) round(6 * dome(u / 10.));
                    edge = min(edge, max(4 + relief, radius - hypot(u * .75, cross)));
                }
                case WINDOWS -> {
                    path = (int) round(bend - radius * .49);
                    child = cross < -radius * .18;
                    boolean lavaSplit = spec.fluid() == IrisSubterrainFluid.LAVA && abs(repeat(u, 21)) < 2;
                    boolean detour = spec.fluid() == IrisSubterrainFluid.LAVA && cross < -radius * .42;
                    floor = child ? head + 1 - (detour ? (int) min(4, max(0, 10 - abs(u) / 3.)) : 0)
                            : lavaSplit ? head : (int) round(max(0, 1 + relief));
                    if (detour) head = floor;
                    roof = max(head + 7, roof);
                }
                case FLUTES, WELLS -> {
                    double shaft = hypot(repeat(u, 17), distance - radius * .26);
                    roof = 6 + (int) ((height - 6) * dome(shaft / (7 + relief)));
                    child = shaft > 5;
                }
                case CHUTES -> {
                    floor = (int) (height * .54 * min(1, sq(along) + .68 * sq(cross / radius)));
                    child = abs(along) < .48;
                }
                case VAULTS, PETALS, HONEYCOMB -> {
                    double lobes = hypot(repeat(u + 2 * relief, layout == HONEYCOMB ? 26 : 22), cross);
                    double room = 12 + relief - lobes;
                    double alcove = hypot(repeat(u + 6 * signum(cross), 11), distance - radius * .55);
                    child = distance > radius * .43;
                    edge = max(room, max(3 - distance, 5 + relief - alcove));
                    roof = 5 + (int) ((height - 5) * dome(lobes / (layout == PETALS ? 11 : 13)));
                    if (child && layout == VAULTS) {
                        floor += (int) (5 * dome(alcove / 6));
                        roof = max(roof, floor + 6);
                    }
                    if (layout == HONEYCOMB) {
                        child = cross > radius * .43;
                        if (child) {
                            edge = radius * .84 + relief - cross;
                            roof = height - 1;
                        }
                    }
                    if (layout == PETALS && child) {
                        double petals = hypot(repeat(u + cross * .42, 10) * 1.35, distance - radius * .60);
                        edge = max(room, 6.3 + relief - petals);
                        roof = max(roof, 4 + (int) (7 * dome(petals / 6.3)));
                    }
                }
                case VEINS, GORGE -> {
                    double curve = .36 * radius * sin(u * .17 + phase);
                    path += (int) round(curve);
                    double cut = abs(cross - curve);
                    double fork = abs(repeat(u + cross * 1.6, 23));
                    child = cut > 3;
                    if (layout == VEINS) {
                        edge = max(3 + relief - cut, min(2.4 - fork, edge));
                        roof = 6 + (int) ((height - 6) * dome(fork / 3) * dome(cut / 5));
                    } else {
                        edge = 5 + relief - cut + 4 * dome(repeat(u, 19) / 5);
                        floor = (int) max(0, cut - 2);
                    }
                }
                default -> { }
            }
        }

        private int deck() {
            if (layout == FALLEN_COLUMN) return height / 2 + (int) round(along * 3);
            // Bank ramps let both ends of the sheet meet the lower passage.
            return 1 + (int) round(max(0, min(height * .43 + 1.5 * ripple, (length - abs(u) - 5) * .72)));
        }

        private double sphereRadius() {
            return min(min(height * .46, radius - 2), length * .62);
        }

        // Negative distance is inside either connected shell or the single approach.
        private double shell(int x, int y, int z) {
            double r = sphereRadius();
            double dy = y - height * .5;
            double side = sqrt(sq(x - 1.20 * r) + sq(dy + .18 * r) + sq(z)) - .48 * r;
            double sphere = sqrt(sq(x) + sq(dy) + sq(z)) - r;
            double door = x < 0 ? max(abs(z) - 1.8, abs(dy + .48 * r) - 2.3) : r;
            return min(door, min(side, sphere));
        }

        private String crystal(int y) {
            if (!spec.crystals() || abs(v) < 3 || ((hash + y * 41L) & 7) > 1) return null;
            String facing;
            if (shell(u, y - 1, v) >= 0) facing = "up";
            else if (shell(u, y + 1, v) >= 0) facing = "down";
            else if (shell(u + 1, y, v) >= 0) facing = origin.rotated() ? "north" : "west";
            else if (shell(u - 1, y, v) >= 0) facing = origin.rotated() ? "south" : "east";
            else if (shell(u, y, v + 1) >= 0) facing = origin.rotated() ? "west" : "north";
            else if (shell(u, y, v - 1) >= 0) facing = origin.rotated() ? "east" : "south";
            else return null;
            return "minecraft:amethyst_cluster[facing=" + facing + "]";
        }

        // Vary the side wall with height while keeping waterlines and routes intact.
        private boolean shoulder(int y) {
            if (edge >= 3 || y <= head || layout == STILLWATER || spec.shapeWarp() == 0) return false;
            double warp = noise.at(u / 9. + y / 8., v / 8. - y / 7., 233)
                    + .38 * noise.at(u / 3. - y / 4., v / 4. + y / 5., 237);
            return edge < spec.shapeWarp() * (1.45 + warp);
        }

        private boolean formation(int y) {
            double t = (y - floor) / (double) (roof - floor);
            double flare = sq(2 * t - 1);
            double skew = cross + 1.2 * sin(y * .31 + u * .13 + phase);
            return switch (layout) {
                case ICE_FOREST -> {
                    boolean clearing = hypot(u + length * .34, cross) < radius * .27;
                    boolean tooth = child && abs(t - .52 - .13 * ripple) < .16;
                    yield !clearing && !tooth && trunk < trunkSize * (1.15 + .70 * flare + .15 * relief);
                }
                case SPLIT_BEDS, SEDIMENT -> {
                    double fold = 1.2 * sin(u / 14. + phase) + relief + (child ? 2 * sin(v * .34 + u * .12) : 0);
                    double band = (y - fold) * 3 / height;
                    boolean link = distance > 3 && abs(repeat(u + v * .57 + y * .65, 31)) < 2.3;
                    yield !link && (abs(repeat(band, 1)) < .16
                            || layout == SEDIMENT && child && abs(repeat(skew, 7)) < 1.2 && t > .18);
                }
                case HANGING_GARDEN -> t > .74 && abs(sin(.35 * u + phase + .16 * v)) < .33 + relief * .18;
                case BROKEN_STAIR -> {
                    // Alternate the projecting lip between the two walls on successive flights.
                    double level = (y + relief + ripple) / (height * .19);
                    double side = (round(level) & 1) == 0 ? cross : -cross;
                    double lip = .22 + .17 * sin(u * .13 + phase + round(level));
                    boolean bypass = side > radius * .54 && abs(sin(u * .13 + y * .18)) < .53;
                    yield !bypass && min(t, 1 - t) > .06 && side > radius * lip && abs(repeat(level, 1)) < .21;
                }
                case SLABS -> false;
                case FALLEN_COLUMN -> {
                    double span = (v - path) / (3.5 + relief);
                    boolean stump = hypot(abs(u) - length * .58, v - path - 4) < 3 + relief && y <= walk + 5;
                    yield stump || y <= walk && sq(span) + sq((y - walk + 1.) / 3) < 1;
                }
                case GILLS -> {
                    double cap = trunk / (trunkSize * 1.8);
                    double lip = .58 + .20 * dome(cap);
                    boolean ribs = child && abs(repeat(skew + .022 * sq(repeat(u, 16)), 4.7)) < .85;
                    yield trunk < trunkSize * (.56 + .49 * flare)
                            || cap < 1 && t <= lip && t > lip - .13
                            || ribs && t > .16 && t < lip;
                }
                case WAVE -> {
                    double side = cross / radius;
                    // Cross section of a breaking wave. The lower tangent continues into the ramp.
                    double r = min(height * .20, radius * .32);
                    double horizontal = (cross + radius * .30) / r;
                    double vertical = (y - walk + 1 - r) / r;
                    boolean slot = abs(repeat(u + y * .46, 22)) < 1.65 && side < -.15;
                    boolean curl = (horizontal <= 0 || vertical > 0 && horizontal < .90)
                            && abs(hypot(horizontal, vertical) - 1) * r < 1.55;
                    boolean bank = side < -.54 && abs(vertical) < .4;
                    yield !slot && (curl || bank || horizontal >= 0 && side < .58 && abs(y - walk + 1) <= 1);
                }
                case JAWS -> {
                    double tooth = max(0, 1 - trunk / (trunkSize * 1.63));
                    double reach = (child ? .49 : .13) * tooth;
                    yield min(t, 1 - t) <= reach;
                }
                case COMPASS -> {
                    double dy = y - height * .46;
                    double ring = atan2(v, u) * 7 + phase;
                    double spoke = abs(sin(ring)) * radial / 6;
                    double taper = min(2.9, (radial - 3) * .225);
                    boolean needle = radial > 5 && spoke < taper
                            && abs(abs(dy) - radial * (.68 + .23 * cos(ring))) < taper;
                    yield needle || sq(radial / 3.4) + sq(dy / 5.) < 1 + .14 * relief;
                }
                case WINDOWS -> {
                    boolean high = abs(repeat(u, 17)) < 3.5 && y > head + 1 && y < head + 6;
                    boolean low = abs(repeat(u + 4, 17)) < 2.5 && y < head - 1 && y > head - 6;
                    if (spec.fluid() == IrisSubterrainFluid.LAVA) {
                        yield abs(cross + radius * .18) < 1.7 && !high;
                    }
                    yield abs(cross + radius * .18) < 1.7 && !high
                            || abs(cross - radius * .36) < 1.8 && !low;
                }
                case SPIRES -> trunk < trunkSize * (1.6 - t * 1.8)
                        || child && trunk < trunkSize * (t - .3) * 1.9;
                case FLUTES -> {
                    double tube = hypot(repeat(u, 17), distance - radius * .26);
                    yield tube > 2 && tube < 4 && abs(repeat(y + u * .1, 8)) > 1.8;
                }
                case ARCHES -> {
                    if (river()) {
                        double warp = spec.shapeWarp();
                        double station = u + warp * (7 * noise.at(u / 28., 0, 257)
                                + cross * .42 * noise.at(u / 24., 0, 259)) + phase * 3;
                        double arch = dome(cross / (radius * .50));
                        double soffit = (height - head) * (.12 + .39 * arch + .06 * relief);
                        yield abs(repeat(station, 21)) < 1.7 + .7 * relief + 1.6 * (1 - arch)
                                && y > head + soffit && y < head + soffit + 3.5 + 2 * (1 - arch);
                    }
                    double arch = dome(repeat(u, 15) / 7.5);
                    yield abs(skew) < 3 && t > arch * .59 && t < .74
                            && !(child && abs(skew) < 1.5 && t < .27);
                }
                case CROSSINGS -> abs(repeat(u + .32 * v + floor(y / 8.) * 5, 16)) < 1.7
                        && y % 8 < 2 && t < .84;
                case FOLDS -> {
                    double fold = distance + 3 * sin(y * .36 + u * .11 + phase);
                    double pocket = sq(repeat(u, 13)) + sq(distance - radius * .58) + sq(repeat(y, 11));
                    yield fold > radius * .42 && !(child && pocket < 11);
                }
                case CHUTES -> child && abs(repeat(skew, 6)) < .9 && t < .64 + relief * .2;
                case ORGAN -> cross > 1 ? abs(repeat(u, 5)) < 1.7 && t < .5 + .34 * sin(round(u / 5.) * 2.1)
                        : trunk < trunkSize * t && t > .42 + .20 * ripple;
                case WELLS -> distance > 2 + 3 * dome(repeat(u, 9) / 4) && t > .62
                        && distance > radius * .31;
                case HONEYCOMB -> child && sq(repeat(u + (floor(y / 6.) % 2) * 3, 7))
                        + sq(repeat(y, 6)) > 6.8;
                case OPEN, STILLWATER, OASIS, GEODE, RIMSTONE, VAULTS, VEINS, PETALS, GORGE -> false;
            };
        }

        private boolean route(int y) {
            if (layout == GEODE) return abs(v) <= 2;
            if (layout == STILLWATER && y > head) return true;
            if (layout == WAVE && abs(cross - radius * .38) < 2 && y > 0 && y <= 3 && walk >= 7) return true;
            return abs(v - path) <= 1 && y > walk && y <= walk + 3;
        }

        private boolean highlight(int y, boolean inside) {
            return switch (layout) {
                case COMPASS -> radial < 4 && inside;
                case GEODE -> shell(u, y, v) >= 0 && shell(u, y, v) < .85;
                case OASIS -> child && y == floor && floor >= head && floor <= head + 1;
                case HANGING_GARDEN -> y == floor;
                case STILLWATER -> y == floor && floor == head;
                case PETALS, VAULTS -> child && y == roof;
                case GILLS -> inside && trunk < 2 && y == floor + 2;
                case VEINS -> y == floor && abs(v - path) < 1.5;
                case WELLS -> y == roof && roof > height * .72;
                case GORGE, BROKEN_STAIR, RIMSTONE, SLABS -> y == floor && floor > 1;
                case FALLEN_COLUMN, WAVE -> inside && y == walk;
                case WINDOWS -> y == head + 1 && inside;
                case SPLIT_BEDS -> inside && abs(repeat(u + v * .57 + y * .65, 31)) < 3;
                default -> inside && (hash & 7) < 2;
            };
        }

        SubterrainCell sample(int y) {
            if (edge < -2 || y < floor - 2 || y > roof + 2) return SubterrainCell.OUTSIDE;
            boolean inside = edge > 0 && y > floor && y < roof;
            boolean passage = inside && route(y);
            boolean solid;
            String crystal = null;
            if (layout == GEODE) {
                double shell = shell(u, y, v);
                if (shell > 2 || u < -length) return SubterrainCell.OUTSIDE;
                solid = shell >= 0 || !spec.crystals() && child && abs(v) <= 1 && abs(y - height / 2) <= 1
                        && abs(u - 1.20 * sphereRadius()) < 1.6 || u < 0 && abs(v) <= 2 && y <= walk - max(0, u + (int) (sphereRadius() * .78));
                if (!solid && shell > -1.01) crystal = crystal(y);
                solid |= crystal != null;
            } else {
                // Expose the ends of the route to the surrounding noise caves.
                if (abs(u) >= length && abs(v - path) <= 2 && y > walk && y <= walk + 3) return SubterrainCell.OUTSIDE;
                solid = !inside || !passage && (shoulder(y) || formation(y));
            }
            // Keep magma and other hazardous biome layers off the walkable bank.
            boolean footing = river() && y == floor && abs(v - path) <= 1;
            boolean accent = solid && !footing && !spec.accent().isEmpty() && highlight(y, inside);
            boolean structure = switch (layout) {
                case COMPASS, ICE_FOREST, WAVE, GILLS, FALLEN_COLUMN -> inside && edge > 2;
                case GEODE -> true;
                default -> false;
            };
            boolean fixed = solid && (footing || crystal != null || accent || structure);
            SubterrainCell.Kind kind = solid ? SubterrainCell.Kind.SOLID : y > head ? SubterrainCell.Kind.AIR
                    : spec.fluid() == IrisSubterrainFluid.LAVA ? SubterrainCell.Kind.LAVA : SubterrainCell.Kind.WATER;
            String material = switch (kind) {
                case SOLID -> crystal != null ? crystal : accent ? spec.accent() : spec.solid();
                case WATER -> "minecraft:water";
                case LAVA -> "minecraft:lava";
                default -> "minecraft:cave_air";
            };
            boolean retain = solid && (inside || fixed || layout == STILLWATER
                    || depth > 0 && y <= head + 1 || edge > 0 && (y == floor || y == roof));
            return cell(kind, material, passage && kind == SubterrainCell.Kind.AIR, retain, fixed);
        }

        // A column has only a handful of different cells, which its blocks share.
        private SubterrainCell cell(SubterrainCell.Kind kind, String material, boolean passage, boolean retain, boolean fixed) {
            int slot = switch (kind) {
                case SOLID -> retain ? 0 : 1;
                case AIR -> passage ? 2 : 3;
                default -> 4;
            };
            SubterrainCell last = cells[slot];
            if (last != null && last.fixedMaterial() == fixed && last.material().equals(material)) return last;
            SubterrainRoom room = last != null ? last.room() : new SubterrainRoom(origin.id(), child ? spec.childBiome() : spec.biome(),
                    spec.family(), origin.centerX(), origin.centerY(), origin.centerZ(),
                    origin.centerX() + (origin.rotated() ? path : u), base + walk + 2,
                    origin.centerZ() + (origin.rotated() ? u : path), base + floor, base + roof, edge, base + head,
                    passage, retain, kind);
            return cells[slot] = new SubterrainCell(kind, material, room, fixed);
        }
    }
}
