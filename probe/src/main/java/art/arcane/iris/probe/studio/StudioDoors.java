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

package art.arcane.iris.probe.studio;

import art.arcane.iris.structure.layout.IrisObjectDoor;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.layout.PieceDoor;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.SplittableRandom;

/**
 * Pairs of doors with the verdict of Iris, for the door tool that marks a misplaced one while it is dragged.
 */
final class StudioDoors {
    private static final int CASES = 600;
    private static final String[] SIDES = {"NORTH", "EAST", "SOUTH", "WEST"};
    private static final Gson GSON = new Gson();

    private StudioDoors() {
    }

    static JsonArray golden() {
        JsonArray cases = new JsonArray();
        SplittableRandom random = new SplittableRandom(31);
        for (int number = 0; number < CASES; number++) {
            PieceSize size = new PieceSize(random.nextInt(1, 8), random.nextInt(1, 8), random.nextInt(1, 8), 0);
            String side = SIDES[number % SIDES.length];
            JsonObject first = door(random, size, side);
            // Doors rarely overlap across sides, so half of the pairs share one.
            JsonObject second = door(random, size, random.nextBoolean() ? side : SIDES[random.nextInt(SIDES.length)]);
            PieceDoor door = PieceDoor.of(GSON.fromJson(first, IrisObjectDoor.class), size);
            PieceDoor other = PieceDoor.of(GSON.fromJson(second, IrisObjectDoor.class), size);
            JsonObject verdict = new JsonObject();
            verdict.addProperty("width", size.width());
            verdict.addProperty("height", size.height());
            verdict.addProperty("depth", size.depth());
            verdict.add("door", first);
            verdict.add("other", second);
            verdict.addProperty("inside", door.isInside(size));
            verdict.addProperty("overlaps", door.overlaps(other));
            cases.add(verdict);
        }
        return cases;
    }

    private static JsonObject door(SplittableRandom random, PieceSize size, String side) {
        JsonObject position = new JsonObject();
        position.addProperty("x", random.nextInt(-1, size.width() + 1));
        position.addProperty("y", random.nextInt(-1, size.height() + 1));
        position.addProperty("z", random.nextInt(-1, size.depth() + 1));
        // A free position rarely meets the wall, so most doors start on it.
        if (random.nextInt(4) > 0) {
            boolean alongX = side.equals("NORTH") || side.equals("SOUTH");
            int far = side.equals("SOUTH") ? size.depth() - 1 : side.equals("EAST") ? size.width() - 1 : 0;
            position.addProperty(alongX ? "z" : "x", far);
        }
        JsonObject door = new JsonObject();
        door.addProperty("side", side);
        door.add("position", position);
        door.addProperty("width", random.nextInt(1, 4));
        door.addProperty("height", random.nextInt(1, 4));
        return door;
    }
}
