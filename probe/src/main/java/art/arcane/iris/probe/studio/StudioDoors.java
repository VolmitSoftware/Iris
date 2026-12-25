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
 * Pairs of doors with the verdict of Iris, for the door tool that marks a misplaced one while it is dragged, and for the
 * picture of an assembly. The other door is where a next object would go on from the first.
 */
final class StudioDoors {
    private static final int CASES = 1200;
    private static final String[] SIDES = {"NORTH", "EAST", "SOUTH", "WEST", "UP", "DOWN"};
    private static final String[] KINDS = {"gate", "street", "gate"};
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
            leads(random, first);
            // Of two sizes hardly any pair joins.
            if (random.nextBoolean()) {
                second.add("width", first.get("width"));
                second.add("height", first.get("height"));
            }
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
            verdict.addProperty("joins", other.matches(door));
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
            int far = side.equals("SOUTH") ? size.depth() - 1 : side.equals("EAST") ? size.width() - 1 : side.equals("UP") ? size.height() - 1 : 0;
            position.addProperty(side.equals("UP") || side.equals("DOWN") ? "y" : side.equals("NORTH") || side.equals("SOUTH") ? "z" : "x", far);
        }
        JsonObject door = new JsonObject();
        door.addProperty("side", side);
        door.add("position", position);
        door.addProperty("width", random.nextInt(1, 4));
        door.addProperty("height", random.nextInt(1, 4));
        door.addProperty("kind", KINDS[random.nextInt(KINDS.length)]);
        return door;
    }

    /** Most doors lead to their own kind, as most packs write them. */
    private static void leads(SplittableRandom random, JsonObject door) {
        int leads = random.nextInt(6);
        if (leads < 3) {
            JsonArray kinds = new JsonArray();
            kinds.add(leads == 0 ? IrisObjectDoor.NOWHERE : KINDS[leads]);
            if (leads == 2) {
                kinds.add(KINDS[1]);
            }
            door.add("leadsTo", kinds);
        }
    }
}
