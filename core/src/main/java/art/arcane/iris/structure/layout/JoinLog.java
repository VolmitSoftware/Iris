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

import art.arcane.iris.structure.placement.AssemblyReplay.Door;
import art.arcane.iris.structure.placement.AssemblyReplay.Footprint;
import art.arcane.iris.structure.placement.AssemblyReplay.Refusal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Takes down how hand-built pieces were joined, for a look at it step by step. World generation keeps nothing. */
public final class JoinLog {
    static final JoinLog NONE = new JoinLog(false);

    private final boolean records;
    private Notes notes = new Notes();
    private Notes kept = notes;

    private JoinLog(boolean records) {
        this.records = records;
    }

    public static JoinLog recording() {
        return new JoinLog(true);
    }

    /** Starts another attempt. */
    void begin() {
        if (records) {
            notes = new Notes();
        }
    }

    /** Prefers the current attempt to those before it. */
    void keep() {
        if (records) {
            kept = notes;
        }
    }

    /** What was turned down in the attempt the site was made from, or in the one that came closest. */
    List<Refusal> refusals() {
        return List.copyOf(kept.refusals);
    }

    /** The door an object was joined to; null when there was none. One that follows the ground may have moved a little since. */
    Door door(Footprint bounds) {
        if (kept.doors.containsKey(bounds)) {
            return kept.doors.get(bounds);
        }
        return kept.doors.entrySet().stream().filter(entry -> isOver(entry.getKey(), bounds)).map(Map.Entry::getValue).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static boolean isOver(Footprint one, Footprint other) {
        return one.minX() == other.minX() && one.minZ() == other.minZ() && one.maxX() == other.maxX() && one.maxZ() == other.maxZ()
                && one.minY() <= other.maxY() && other.minY() <= one.maxY();
    }

    /** @param at the door it was joined to; null for the start */
    void place(FittedPiece piece, PieceDoor at) {
        if (records) {
            notes.placed++;
            notes.doors.put(footprint(piece.box()), door(at));
        }
    }

    /**
     * @param at    where it was tried; null for the start
     * @param piece null when it does not depend on where it would have stood
     */
    void refuse(String key, PieceDoor at, FittedPiece piece, JoinRefusal reason) {
        if (records && notes.known.add(new Tried(key, at, reason))) {
            notes.refusals.add(new Refusal(notes.placed, key, reason.text(), door(at), piece == null ? null : footprint(piece.box())));
        }
    }

    private static Door door(PieceDoor at) {
        return at == null ? null : new Door(at.middleX(), at.y(), at.middleZ(), at.side().name(), at.kind(), at.width(), at.length());
    }

    private static Footprint footprint(LayoutBox box) {
        return new Footprint(box.columns().minX(), box.minY(), box.columns().minZ(), box.columns().maxX(), box.maxY(), box.columns().maxZ());
    }

    private record Tried(String key, PieceDoor at, JoinRefusal reason) {
    }

    /** What one attempt left behind. */
    private static final class Notes {
        private final List<Refusal> refusals = new ArrayList<>();
        private final Set<Tried> known = new HashSet<>();
        private final Map<Footprint, Door> doors = new HashMap<>();
        private int placed;
    }
}
