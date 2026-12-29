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

import art.arcane.iris.generation.procedural.part.EmbeddedObjects;
import art.arcane.iris.generation.procedural.part.ProceduralChoice;
import art.arcane.iris.generation.procedural.part.ProceduralDecoration;
import art.arcane.iris.generation.procedural.part.ProceduralMaterial;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.iris.pack.PackLimits;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Checks the built parts of a recipe and its wear, saying where in the recipe something is wrong. */
public final class BuiltPartCheck {
    private final Set<String> roles = new HashSet<>();

    private BuiltPartCheck() {
    }

    /** Throws an {@link IllegalArgumentException} that says what is wrong first. */
    public static void run(ProceduralObject recipe) {
        BuiltPartCheck check = new BuiltPartCheck();
        for (BuildRole role : BuildRole.values()) {
            check.roles.add(role.key());
        }
        for (ProceduralMaterial material : recipe.materials()) {
            check.roles.add(material.role());
        }
        for (ProceduralPart root : recipe.parts()) {
            for (ProceduralPart part : ProceduralPart.withAllInside(root)) {
                if (part.object() != null) {
                    check.roles.add(EmbeddedObjects.roleOf(part));
                }
            }
        }
        check.parts(recipe.parts(), "parts");
        if (recipe.wear() != null) {
            recipe.wear().keep().forEach(role -> check.requireRole("wear.keep", role));
            for (ProceduralDecoration grown : recipe.wear().overgrowth()) {
                require(grown != null, "wear.overgrowth has an empty entry");
                grown.on().forEach(role -> check.requireRole("wear.overgrowth", role));
            }
        }
    }

    private void parts(List<ProceduralPart> parts, String path) {
        for (int index = 0; index < parts.size(); index++) {
            part(parts.get(index), path + "[" + index + "]");
        }
    }

    private void part(ProceduralPart part, String path) {
        if (part == null) {
            return;
        }
        if (part.built() instanceof PartBuilding building) {
            building(building, path + ".building");
        } else if (part.built() instanceof PartRoof roof) {
            require(roof.when() == null, path + ".roof.when is for the roofs of a building; use the part's own when");
        } else if (part.built() instanceof PartBlocks single) {
            blocks(single.blocks(), path + ".blocks");
        } else if (part.built() instanceof PartDrawing drawing) {
            drawing(drawing, path + ".drawing");
        }
        if (part.branches() != null) {
            part(part.branches().part(), path + ".branches.part");
        }
        if (part.cluster() != null) {
            part(part.cluster().part(), path + ".cluster.part");
        }
        if (part.colony() != null) {
            part(part.colony().part(), path + ".colony.part");
        }
        if (part.hand() != null) {
            part(part.hand().part(), path + ".hand.part");
        }
        for (ProceduralChoice choice : part.choose()) {
            part(choice == null ? null : choice.part(), path + ".choose.part");
        }
        parts(part.children(), path + ".children");
    }

    private void building(PartBuilding building, String path) {
        String empty = building.emptyChoice();
        require(empty == null, path + "." + empty + " has an empty or unknown entry");
        for (int index = 0; index < building.rooms().size(); index++) {
            BuildingRoom room = building.rooms().get(index);
            require(room != null, path + ".rooms[" + index + "] is empty");
            room(room, path + ".rooms[" + index + "]" + (room.name().isBlank() ? "" : " (" + room.name() + ")"));
        }
    }

    private void room(BuildingRoom room, String path) {
        require(room.least() <= room.most(), path + ": least is more than most");
        require(room.hasSize(), path + ": smallest is more than largest");
        for (int index = 0; index < room.furniture().size(); index++) {
            RoomFurniture piece = room.furniture().get(index);
            String at = path + ".furniture[" + index + "]";
            require(piece != null && !piece.blocks().isEmpty(), at + " has no blocks");
            blocks(piece.blocks(), at);
        }
    }

    private void blocks(List<FurnitureBlock> blocks, String path) {
        for (FurnitureBlock block : blocks) {
            require(block != null, path + " has an empty block");
            requireRole(path, block.role());
        }
    }

    private void drawing(PartDrawing drawing, String path) {
        Set<Character> symbols = new HashSet<>();
        require(!drawing.legend().isEmpty(), path + ".legend is empty");
        for (int index = 0; index < drawing.legend().size(); index++) {
            legend(drawing.legend().get(index), symbols, path + ".legend[" + index + "]");
        }
        require(!drawing.layers().isEmpty(), path + ".layers is empty");
        for (int index = 0; index < drawing.layers().size(); index++) {
            layer(drawing.layers().get(index), symbols, path + ".layers[" + index + "]");
        }
        require(drawing.layers().stream().flatMap(layer -> layer.rows().stream()).anyMatch(row -> !row.isBlank()), path + ".layers place nothing");
        require(drawing.height() <= PackLimits.MAX_DRAWING_SIZE,
                path + ".layers are " + drawing.height() + " blocks high, " + PackLimits.MAX_DRAWING_SIZE + " is the most");
    }

    private void legend(DrawingSymbol symbol, Set<Character> symbols, String path) {
        require(symbol != null, path + " is empty");
        require(symbol.isSound(), path + ": symbol must be 1 character, or 4 for the four turns, and no space");
        for (char character : symbol.symbol().toCharArray()) {
            require(symbols.add(character), path + ": " + character + " stands for two things");
        }
        requireRole(path, symbol.block(0).role());
    }

    private static void layer(DrawingLayer layer, Set<Character> symbols, String path) {
        require(layer != null, path + " is empty");
        require(layer.depth() <= PackLimits.MAX_DRAWING_SIZE,
                path + " has " + layer.depth() + " rows with those left out before them, " + PackLimits.MAX_DRAWING_SIZE + " is the most");
        for (int index = 0; index < layer.rows().size(); index++) {
            String row = layer.rows().get(index);
            if (layer.right() + row.length() > PackLimits.MAX_DRAWING_SIZE) {
                throw new IllegalArgumentException(path + ".rows[" + index + "] reaches " + (layer.right() + row.length())
                        + " blocks to the right, " + PackLimits.MAX_DRAWING_SIZE + " is the most");
            }
            for (int column = 0; column < row.length(); column++) {
                char symbol = row.charAt(column);
                if (symbol != ' ' && !symbols.contains(symbol)) {
                    throw new IllegalArgumentException(path + ".rows[" + index + "]: the legend has no "
                            + symbol + " (character " + (column + 1) + ")");
                }
            }
        }
    }

    private void requireRole(String path, String role) {
        require(roles.contains(role), path + ": unknown role " + role);
    }

    private static void require(boolean holds, String message) {
        if (!holds) {
            throw new IllegalArgumentException(message);
        }
    }
}
