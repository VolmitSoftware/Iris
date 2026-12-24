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

package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CavePillarForm;
import art.arcane.iris.generation.cave.CavePillars;
import art.arcane.iris.generation.cave.CaveValue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Where the pillars of a cavern stand. The world is split into squares the size of the spacing, each with at most one
 * place for pillars, and every room crossing that place gets one that measures its floor and ceiling there. A place
 * depends on nothing but its square, so the chunks a pillar reaches into all see the same one.
 */
final class PillarStands {
    /** A cavern as the pillars see it: above 0 where the room is open, the surface left aside. */
    @FunctionalInterface
    interface Room {
        double at(double x, int y, double z);
    }

    /** The heights the depth range of a cave leaves it at a place, as heights from the dimension's bottom. */
    interface Heights {
        int lowest(double x, double z);

        int highest(double x, double z);

        /** How freely the cave opens at a height between the two, from 0 at the ends to 1. */
        double openness(double x, int y, double z);
    }

    private static final PillarStand[] NONE = new PillarStand[0];
    private static final int CACHED_PLACES = 2048;
    private static final double JITTER = 0.7D;
    private static final double SMALLEST_SQUARE = 6D;
    private static final double SMALLEST_ROOM_BLOCKS = 2D;
    /** A pillar is no thicker than this share of the room's height, so a low room does not fill up. */
    private static final double THICKEST_RADIUS_PER_HEIGHT = 0.55D;
    private static final double UNEVENNESS_BLOCKS = 7D;
    private static final int FORM_ROLL = 7;

    private final Room room;
    private final Heights heights;
    private final ValueField spacing;
    private final ValueField chance;
    private final Form[] forms;
    private final long seed;
    private final double square;
    private final double farthestReach;
    private final Field3 unevenness;
    private final int ring;
    private final boolean painted;
    private final AtomicReferenceArray<Place> places = new AtomicReferenceArray<>(CACHED_PLACES);

    private record Place(int squareX, int squareZ, PillarStand[] stands) {
    }

    private record Form(CavePillarForm settings, Range thickness, Range foot, Range head, Range lean, Range roughness) {
    }

    /** A value each pillar picks for itself, or that a style picks by place. */
    private record Range(ValueField byPlace, double min, double max) {
        static Range of(CaveValue value, CaveNoise noise, String name, double changeBlocks) {
            ValueField byPlace = value.varies() && value.style().isPresent() ? ValueField.inColumns(value, noise, name, changeBlocks) : null;
            return new Range(byPlace, value.min(), value.max());
        }

        double pick(double x, double z, double roll) {
            return byPlace == null ? min + ((max - min) * roll) : byPlace.at(x, z);
        }

        double highest() {
            return Math.max(min, max);
        }
    }

    PillarStands(CaveNoise noise, CavePillars pillars, double changeBlocks, Room room, Heights heights) {
        this.room = room;
        this.heights = heights;
        this.spacing = ValueField.inColumns(pillars.spacing(), noise, "cavern.pillars.spacing", changeBlocks);
        this.chance = ValueField.inColumns(pillars.chance(), noise, "cavern.pillars.chance", changeBlocks);
        this.square = Math.max(SMALLEST_SQUARE, spacing.lowest());
        this.seed = noise.seedOf("cavern.pillars.places");
        this.unevenness = noise.named("cavern.pillars.roughness").smooth(UNEVENNESS_BLOCKS, UNEVENNESS_BLOCKS);
        this.painted = !pillars.biome().isEmpty();
        this.ring = painted ? pillars.ring() : 0;
        this.forms = new Form[pillars.forms().size()];
        double reach = 0D;
        for (int index = 0; index < forms.length; index++) {
            CavePillarForm settings = pillars.forms().get(index);
            String name = "cavern.pillars.forms." + index + ".";
            Form form = new Form(settings,
                    Range.of(settings.thickness().orElse(pillars.thickness()), noise, name + "thickness", changeBlocks),
                    Range.of(settings.foot(), noise, name + "foot", changeBlocks),
                    Range.of(settings.head(), noise, name + "head", changeBlocks),
                    Range.of(settings.lean(), noise, name + "lean", changeBlocks),
                    Range.of(settings.roughness(), noise, name + "roughness", changeBlocks));
            forms[index] = form;
            reach = Math.max(reach, PillarStand.reach(settings.shape(), Math.max(1D, form.thickness().highest() / 2D),
                    form.foot().highest(), form.head().highest(), form.lean().highest()));
        }
        this.farthestReach = reach;
    }

    boolean painted() {
        return painted;
    }

    int ring() {
        return ring;
    }

    /** A smooth noise from -1 to 1 that roughens the pillars. */
    double unevennessAt(double x, double y, double z) {
        return Math.clamp(unevenness.at(x, y, z), -1D, 1D);
    }

    /** The pillars whose rock or painted ground may lie in the square of {@code size} blocks from {@code originX}, {@code originZ}. */
    List<PillarStand> near(int originX, int originZ, int size, double margin) {
        double reach = farthestReach + margin;
        int firstX = squareOf(originX - reach);
        int lastX = squareOf(originX + size + reach);
        int firstZ = squareOf(originZ - reach);
        int lastZ = squareOf(originZ + size + reach);
        List<PillarStand> near = new ArrayList<>();
        for (int squareX = firstX; squareX <= lastX; squareX++) {
            for (int squareZ = firstZ; squareZ <= lastZ; squareZ++) {
                for (PillarStand stand : placeOf(squareX, squareZ).stands()) {
                    double offX = Math.max(0D, Math.max(originX - stand.x(), stand.x() - (originX + size)));
                    double offZ = Math.max(0D, Math.max(originZ - stand.z(), stand.z() - (originZ + size)));
                    if (Math.hypot(offX, offZ) <= stand.reach() + margin) {
                        near.add(stand);
                    }
                }
            }
        }
        return near;
    }

    private int squareOf(double block) {
        return (int) Math.floor(block / square);
    }

    private Place placeOf(int squareX, int squareZ) {
        int slot = (int) (PillarStand.Dice.mix((squareX * 341_873_128_712L) + squareZ) & (CACHED_PLACES - 1));
        Place known = places.get(slot);
        if (known != null && known.squareX() == squareX && known.squareZ() == squareZ) {
            return known;
        }
        Place place = new Place(squareX, squareZ, standsIn(squareX, squareZ));
        places.set(slot, place);
        return place;
    }

    private PillarStand[] standsIn(int squareX, int squareZ) {
        long placeSeed = PillarStand.Dice.mix(seed ^ PillarStand.Dice.mix((squareX * 341_873_128_712L) + (squareZ * 132_897_987_541L)));
        PillarStand.Dice dice = new PillarStand.Dice(placeSeed);
        double x = (squareX + 0.5D + ((dice.roll(0) - 0.5D) * JITTER)) * square;
        double z = (squareZ + 0.5D + ((dice.roll(1) - 0.5D) * JITTER)) * square;
        double share = square / spacing.at(x, z);
        if (dice.roll(2) >= share * share * chance.at(x, z)) {
            return NONE;
        }
        List<PillarStand> stands = new ArrayList<>();
        int step = ChunkLattice.CELL_BLOCKS;
        int lowest = heights.lowest(x, z);
        int highest = heights.highest(x, z);
        double previous = -1D;
        double floor = Double.NaN;
        for (int y = Math.floorDiv(lowest, step) * step; y <= highest + step; y += step) {
            double open = y > highest ? -1D : room.at(x, y, z);
            if (open > 0D && previous <= 0D) {
                floor = Math.max(lowest, y - (step * open / (open - previous)));
            } else if (open <= 0D && previous > 0D) {
                double ceiling = Math.min(highest, y - step + (step * previous / (previous - open)));
                stand(stands, x, z, floor, ceiling, placeSeed + (31L * y));
            }
            previous = open;
        }
        return stands.toArray(NONE);
    }

    private void stand(List<PillarStand> stands, double x, double z, double floor, double ceiling, long standSeed) {
        double height = ceiling - floor;
        if (height < SMALLEST_ROOM_BLOCKS) {
            return;
        }
        PillarStand.Dice dice = new PillarStand.Dice(PillarStand.Dice.mix(standSeed));
        Form form = formFor(height, dice.roll(FORM_ROLL));
        if (form == null) {
            return;
        }
        double radius = Math.min(form.thickness().pick(x, z, dice.roll(8)) / 2D, height * THICKEST_RADIUS_PER_HEIGHT);
        PillarStand.Size size = new PillarStand.Size(x, z, floor, height, radius, form.foot().pick(x, z, dice.roll(9)),
                form.head().pick(x, z, dice.roll(10)), form.lean().pick(x, z, dice.roll(11)), form.roughness().pick(x, z, dice.roll(12)));
        stands.add(new PillarStand(form.settings().shape(), size, standSeed));
    }

    private Form formFor(double height, double roll) {
        int weight = 0;
        for (Form form : forms) {
            weight += fits(form, height) ? form.settings().weight() : 0;
        }
        double left = roll * weight;
        for (Form form : forms) {
            if (!fits(form, height)) {
                continue;
            }
            left -= form.settings().weight();
            if (left < 0D) {
                return form;
            }
        }
        return null;
    }

    private static boolean fits(Form form, double height) {
        return height >= form.settings().minHeight() && height <= form.settings().maxHeight();
    }
}
