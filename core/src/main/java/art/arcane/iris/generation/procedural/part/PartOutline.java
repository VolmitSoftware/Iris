/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
package art.arcane.iris.generation.procedural.part;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * An id for each part of a procedural object, which its choices are drawn by. Ids number the parts in order, so they
 * stay the same across seeds and variants. A part that copies another, like branches, shares its id with the copied
 * part.
 */
final class PartOutline {
    private static final int NO_PART = -1;

    private final Map<ProceduralPart, Integer> idsByPart = new IdentityHashMap<>();
    private final boolean built;
    private final boolean looksAtBlocks;
    private final boolean joinsAnything;
    private int nextId;

    private PartOutline(ProceduralObject definition) {
        numberAll(definition.parts());
        // An outline belongs to one resolved definition, including any parameter substitutions.
        built = definition.hasBuiltParts();
        looksAtBlocks = built || definition.looksAtBlocks();
        joinsAnything = definition.joinsAnything();
    }

    static PartOutline of(ProceduralObject definition) {
        return new PartOutline(definition);
    }

    boolean hasBuiltParts() {
        return built;
    }

    boolean looksAtBlocks() {
        return looksAtBlocks;
    }

    boolean joinsAnything() {
        return joinsAnything;
    }

    int idOf(ProceduralPart part) {
        return idsByPart.getOrDefault(part, NO_PART);
    }

    private void numberAll(List<ProceduralPart> parts) {
        for (ProceduralPart part : parts) {
            if (part != null) {
                number(part);
            }
        }
    }

    // Children follow the order the grower draws them in: the copies' own children first, then the part's.
    private void number(ProceduralPart part) {
        int id = nextId++;
        idsByPart.put(part, id);
        ProceduralPart copied = copiedPart(part);
        if (copied != null && copiedPart(copied) == null) {
            idsByPart.put(copied, id);
            numberInside(copied);
            numberAll(copied.children());
        } else {
            if (copied != null) {
                number(copied);
            }
            numberInside(part);
        }
        numberAll(part.children());
    }

    /** What a shape grows as part of itself: the tips of a colony or a hand, or the alternatives to choose from. */
    private void numberInside(ProceduralPart part) {
        if (part.colony() != null && part.colony().part() != null) {
            number(part.colony().part());
        }
        if (part.hand() != null && part.hand().part() != null) {
            number(part.hand().part());
        }
        for (ProceduralChoice choice : part.choose()) {
            if (choice.part() != null) {
                number(choice.part());
            }
        }
    }

    private static ProceduralPart copiedPart(ProceduralPart part) {
        if (part.branches() != null) {
            return part.branches().part();
        }
        return part.cluster() != null ? part.cluster().part() : null;
    }
}
