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
package art.arcane.iris.structure.jigsaw.scene;

import art.arcane.iris.studio.scene.SceneBlocks;
import art.arcane.iris.studio.scene.SceneMark;
import art.arcane.iris.studio.scene.ScenePart;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Blocks drawn one over another, as placing them into a world would: the last block drawn at a position is the one kept. */
final class SceneCanvas {
    private final Map<Position, Block> blocks = new LinkedHashMap<>();
    private final List<SceneMark> marks = new ArrayList<>();
    private final Map<Integer, ScenePart> parts = new LinkedHashMap<>();

    void draw(int x, int y, int z, String state, int part) {
        blocks.put(new Position(x, y, z), new Block(state, part));
    }

    void mark(SceneMark mark) {
        marks.add(mark);
    }

    void describe(int part, ScenePart about) {
        parts.put(part, about);
    }

    SceneBlocks toScene() {
        SceneBlocks scene = new SceneBlocks();
        blocks.forEach((position, block) -> scene.add(position.x(), position.y(), position.z(), block.state(), block.part()));
        marks.forEach(scene::mark);
        parts.forEach(scene::describe);
        return scene;
    }

    private record Position(int x, int y, int z) {
    }

    private record Block(String state, int part) {
    }
}
