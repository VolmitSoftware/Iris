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

package art.arcane.iris.probe.browser;

/** What keeps a preview from being drawn, for the person who edits the pack. */
public final class PackProblem extends RuntimeException {
    private final Place place;

    private PackProblem(Place place, String message) {
        super(message);
        this.place = place;
    }

    boolean same(PackProblem other) {
        return other != null && place.equals(other.place) && getMessage().equals(other.getMessage());
    }

    /** File, JSON path in it and message, as Studio gets them; null when the action succeeds. */
    public static String[] in(Runnable action) {
        try {
            action.run();
            return null;
        } catch (PackProblem problem) {
            return new String[]{problem.place.file, problem.place.at, problem.getMessage()};
        } catch (RuntimeException failure) {
            return new String[]{"", "", failure.getMessage() == null ? failure.getClass().getName() : failure.getMessage()};
        }
    }

    /** @param at a JSON path, empty for the file as a whole */
    record Place(String file, String at) {
        Place of(String property) {
            return new Place(file, (at.isEmpty() ? "$" : at) + "." + property);
        }

        Place entry(int index) {
            return new Place(file, at + "[" + index + "]");
        }

        PackProblem problem(String message) {
            return new PackProblem(this, message);
        }
    }
}
