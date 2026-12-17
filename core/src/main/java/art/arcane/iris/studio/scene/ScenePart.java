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

package art.arcane.iris.studio.scene;

/**
 * What the studio says about one part of a scene: its name, shown when the part is pointed at, and the entry the part
 * opens, such as the piece a placed piece was made from.
 *
 * @param view the scene view of the entry it opens, or null when it opens none
 * @param key  the entry it opens in {@code view}, or null
 */
public record ScenePart(String name, String view, String key) {
    public static ScenePart named(String name) {
        return new ScenePart(name, null, null);
    }

    public static ScenePart opening(String name, String view, String key) {
        return new ScenePart(name, view, key);
    }
}
