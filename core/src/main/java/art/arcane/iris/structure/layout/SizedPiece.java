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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.structure.layout.PieceCatalog.ParamRange;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.function.ToIntFunction;

/**
 * An object with the size its plot was drawn in.
 *
 * @param inputs the site's style, and the width and depth when the recipe has params for them
 */
public record SizedPiece(PieceDraw.Option option, PieceSize size, ProceduralInputs inputs) {
    /** Rolls a width and a depth within the recipe's own params, so objects of one recipe differ in size. */
    public static SizedPiece roll(PieceDraw.Option option, LayoutContext context, RNG rng) {
        return sized(option, context, range -> roll(range, rng));
    }

    /** The object as narrow and shallow as its recipe allows. */
    public static SizedPiece smallest(PieceDraw.Option option, LayoutContext context) {
        return sized(option, context, SizedPiece::lowest);
    }

    private static SizedPiece sized(PieceDraw.Option option, LayoutContext context, ToIntFunction<ParamRange> side) {
        ParamRange width = context.pieces().param(option.key(), ProceduralInputs.WIDTH);
        ParamRange depth = context.pieces().param(option.key(), ProceduralInputs.DEPTH);
        PieceSize size = option.size();
        ProceduralInputs inputs = IrisLayoutField.apply(option.entry().getDistrict(), context.style(), context.data(), context.x(), context.z());
        int narrower = 0;
        int shallower = 0;
        if (width != null) {
            int rolled = side.applyAsInt(width);
            inputs = inputs.with(ProceduralInputs.WIDTH, rolled);
            narrower = (int) Math.ceil(width.max()) - rolled;
        }
        if (depth != null) {
            int rolled = side.applyAsInt(depth);
            inputs = inputs.with(ProceduralInputs.DEPTH, rolled);
            shallower = (int) Math.ceil(depth.max()) - rolled;
        }
        return new SizedPiece(option, new PieceSize(Math.max(1, size.width() - narrower), Math.max(1, size.depth() - shallower), size.height(), size.below()), inputs);
    }

    private static int lowest(ParamRange range) {
        return (int) Math.ceil(range.min());
    }

    private static int roll(ParamRange range, RNG rng) {
        int lowest = lowest(range);
        int highest = Math.max(lowest, (int) Math.floor(range.max()));
        return lowest + rng.nextInt(highest - lowest + 1);
    }
}
