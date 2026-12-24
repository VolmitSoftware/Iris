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
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

@Snippet("procedural-drawing")
@Description("Blocks drawn layer by layer as rows of characters, like a floor plan for every height. It stands centered on its spot like a box, and its front is to the south.")
public final class PartDrawing implements BuiltPart {
    @Required
    @Description("What the characters in the rows stand for.")
    @ArrayType(min = 1, type = DrawingSymbol.class)
    private List<DrawingSymbol> legend = List.of();

    @Required
    @Description("The layers from the bottom to the top.")
    @ArrayType(min = 1, type = DrawingLayer.class)
    private List<DrawingLayer> layers = List.of();

    List<DrawingSymbol> legend() {
        return legend == null ? List.of() : legend;
    }

    List<DrawingLayer> layers() {
        return layers == null ? List.of() : layers;
    }

    int width() {
        return layers().stream().mapToInt(DrawingLayer::width).max().orElse(0);
    }

    int height() {
        return layers().stream().mapToInt(DrawingLayer::height).sum();
    }

    int depth() {
        return layers().stream().mapToInt(DrawingLayer::depth).max().orElse(0);
    }

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        Map<Character, Ink> inks = inks(site);
        BuildBox box = site.standing(width(), height(), depth());
        // A bed's other half may lie on a character that clears, so all of those go first.
        draw(site, box, inks, ink -> ink.block() == null);
        draw(site, box, inks, ink -> ink.block() != null);
        return box;
    }

    private void draw(BuildSite site, BuildBox box, Map<Character, Ink> inks, Predicate<Ink> isDrawn) {
        int y = box.minY();
        for (DrawingLayer layer : layers()) {
            List<String> rows = layer.rows();
            for (int row = 0; row < rows.size(); row++) {
                for (int column = 0; column < rows.get(row).length(); column++) {
                    Ink ink = inks.get(rows.get(row).charAt(column));
                    if (ink == null || !isDrawn.test(ink)) {
                        continue;
                    }
                    for (int up = 0; up < layer.height(); up++) {
                        ink.draw(site, box.minX() + layer.right() + column, y + up, box.minZ() + layer.out() + row);
                    }
                }
            }
            y += layer.height();
        }
    }

    private Map<Character, Ink> inks(BuildSite site) {
        Map<Character, Ink> inks = new HashMap<>();
        for (DrawingSymbol symbol : legend()) {
            for (int character = 0; character < symbol.symbol().length(); character++) {
                inks.put(symbol.symbol().charAt(character), symbol.clear() ? Ink.CLEAR : Ink.of(symbol, character, site));
            }
        }
        return inks;
    }

    /**
     * What one character places.
     *
     * @param block null to take away what is there
     * @param foot  the other half of a bed; null for everything else
     */
    private record Ink(BuildBlock block, BuildBlock foot) {
        private static final Ink CLEAR = new Ink(null, null);

        private static Ink of(DrawingSymbol symbol, int character, BuildSite site) {
            FurnitureBlock block = symbol.block(character);
            BlockShape shape = symbol.shape(character);
            return new Ink(block.placed(site, shape, null, false), block.isBed() ? block.placed(site, shape, null, true) : null);
        }

        private void draw(BuildSite site, int x, int y, int z) {
            if (block == null) {
                site.remove(x, y, z);
                return;
            }
            site.put(x, y, z, block);
            if (foot != null) {
                BlockFace toFoot = foot.shape().facing().opposite();
                site.put(x + toFoot.stepX(), y, z + toFoot.stepZ(), foot);
            }
        }
    }
}
