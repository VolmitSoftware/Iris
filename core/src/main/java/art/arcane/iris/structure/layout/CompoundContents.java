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

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The objects a compound is built from, drawn before anything has a place, those that must stand first.
 *
 * @param main               null for none
 * @param center             what stands in the middle of the courtyard; null for nothing
 * @param leastBuildings     how many of the buildings must find room
 * @param wardBuildings      what shares the inner ward with the main building
 * @param leastWardBuildings how many of those must find room
 */
record CompoundContents(PieceDraw.Option main, PieceDraw.Option center, List<PieceDraw.Option> buildings, int leastBuildings,
                        List<PieceDraw.Option> wardBuildings, int leastWardBuildings) {
    private static final long DRAW_SALT = 631L;
    private static final int DOORSTEP = 4;
    private static final int COURT = 13;
    private static final double LOOSE = 1.3D;

    static CompoundContents draw(IrisCompoundLayout settings, LayoutContext context) {
        RNG rng = new RNG(context.seed() + DRAW_SALT);
        PieceDraw.Option main = new PieceDraw(settings.getMain(), context.pieces()).draw(rng, PieceDraw.ANYWHERE);
        PieceDraw.Option center = new PieceDraw(settings.getCenter(), context.pieces()).draw(rng, PieceDraw.ANYWHERE);
        PieceDraw buildings = new PieceDraw(settings.getBuildings(), context.pieces());
        PieceDraw shared = new PieceDraw(settings.getWard() == null ? List.of() : settings.getWard().getBuildings(), context.pieces());
        return new CompoundContents(main, center, draw(buildings, settings.getCount(), rng), buildings.minimum(),
                settings.getWard() == null ? List.of() : draw(shared, settings.getWard().getCount(), rng), shared.minimum());
    }

    private static List<PieceDraw.Option> draw(PieceDraw pieces, ProceduralValue count, RNG rng) {
        int least = pieces.minimum();
        int wanted = Math.max(least, (int) Math.round(Math.clamp(count.sample(rng, 0), PackLimits.MIN_COMPOUND_BUILDINGS, PackLimits.MAX_COMPOUND_BUILDINGS)));
        List<PieceDraw.Option> drawn = new ArrayList<>();
        while (drawn.size() < wanted) {
            PieceDraw.Option option = pieces.draw(rng, PieceDraw.ANYWHERE);
            if (option == null) {
                break;
            }
            pieces.place(option);
            drawn.add(option);
        }
        Comparator<PieceDraw.Option> largest = Comparator.comparingInt(option -> -option.size().width() * option.size().depth());
        drawn.subList(0, Math.min(least, drawn.size())).sort(largest);
        drawn.subList(Math.min(least, drawn.size()), drawn.size()).sort(largest);
        return List.copyOf(drawn);
    }

    boolean isEmpty() {
        return main == null && buildings.isEmpty();
    }

    /** The depth of the deepest building. */
    int deepest() {
        int deepest = main == null ? 0 : main.size().depth();
        for (PieceDraw.Option option : buildings) {
            deepest = Math.max(deepest, option.size().depth());
        }
        return deepest;
    }

    /** About how many columns the inner ward needs. */
    double wardArea(int spacing) {
        return LOOSE * (area(main == null ? List.of() : List.of(main), spacing) + area(wardBuildings, spacing)) + COURT * COURT / 2D;
    }

    /** About how many columns the rest needs, with a yard to walk through. */
    double area(IrisCompoundLayout settings) {
        double court = settings.getCloister() == null ? Math.max(COURT, center == null ? 0 : Math.max(center.size().width(), center.size().depth()) + 2 * DOORSTEP)
                : settings.getCloister().getGarden() + 2 * settings.getCloister().getWalk() + 2;
        List<PieceDraw.Option> all = new ArrayList<>(buildings);
        if (main != null && settings.getWard() == null) {
            all.add(main);
        }
        return LOOSE * area(all, settings.getSpacing()) + 1.5D * court * court;
    }

    private static double area(List<PieceDraw.Option> options, int spacing) {
        double area = 0;
        for (PieceDraw.Option option : options) {
            PieceSize size = option.size();
            area += (size.width() + spacing + 1D) * (size.depth() + DOORSTEP);
        }
        return area;
    }
}
