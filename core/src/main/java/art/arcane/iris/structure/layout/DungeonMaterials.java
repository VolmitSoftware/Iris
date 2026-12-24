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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.part.ProceduralMaterial;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;

import java.util.ArrayList;
import java.util.List;

/** The blocks a dungeon is built from: the theme's, and ones that suit where the theme has none. */
final class DungeonMaterials {
    private static final String FIXTURE = "fixture";
    private static final BlockForm[] STONES = {BlockForm.FULL, BlockForm.SLAB, BlockForm.STAIRS, BlockForm.SLAB};

    private final List<ProceduralMaterial> materials = new ArrayList<>();

    /** @param theme null for none */
    DungeonMaterials(ProceduralTheme theme) {
        if (theme != null) {
            materials.addAll(theme.materials());
        }
        if (!has(DungeonRole.WALL) && !has(DungeonRole.TRIM)) {
            materials.add(ProceduralMaterial.of(DungeonRole.TRIM.key(), "minecraft:polished_andesite"));
        }
        fallBack(DungeonRole.WALL, "minecraft:stone_bricks");
        fallBack(DungeonRole.DOOR, "minecraft:spruce_planks");
        fallBack(DungeonRole.FRAME, "minecraft:oak_log");
        fallBack(DungeonRole.RUBBLE, "minecraft:cobblestone");
        fallBack(DungeonRole.PATH, "minecraft:gravel");
    }

    private void fallBack(DungeonRole role, String block) {
        if (!has(role)) {
            materials.add(ProceduralMaterial.of(role.key(), block));
        }
    }

    List<ProceduralMaterial> all() {
        return materials;
    }

    private boolean has(DungeonRole role) {
        return materials.stream().anyMatch(material -> role.key().equals(material.role()));
    }

    /** The first of the roles that has a material. */
    private BuildBlock of(BlockShape shape, DungeonRole... roles) {
        for (DungeonRole role : roles) {
            if (has(role)) {
                return BuildBlock.of(role.key(), shape);
            }
        }
        return BuildBlock.of(DungeonRole.WALL.key(), shape);
    }

    BuildBlock wall() {
        return of(BlockShape.FULL, DungeonRole.WALL);
    }

    BuildBlock floor() {
        return of(BlockShape.FULL, DungeonRole.FLOOR);
    }

    BuildBlock ceiling() {
        return of(BlockShape.FULL, DungeonRole.CEILING);
    }

    BuildBlock trim() {
        return of(BlockShape.FULL, DungeonRole.TRIM);
    }

    /** The edge of a floor. */
    BuildBlock border() {
        return of(BlockShape.FULL, DungeonRole.TRIM, DungeonRole.FLOOR);
    }

    BuildBlock pillar() {
        return of(BlockShape.facing(BlockForm.FULL, BlockFace.UP), DungeonRole.PILLAR, DungeonRole.TRIM);
    }

    BuildBlock path() {
        return of(BlockShape.FULL, DungeonRole.PATH);
    }

    /** @param roll from 0 to 1, for whole and broken stones */
    BuildBlock rubble(double roll, BlockFace side) {
        BlockForm form = STONES[(int) (roll * STONES.length)];
        return of(BlockShape.facing(form, side), DungeonRole.RUBBLE);
    }

    BuildBlock heap() {
        return of(BlockShape.FULL, DungeonRole.RUBBLE);
    }

    BuildBlock post() {
        return of(BlockShape.of(BlockForm.FENCE), DungeonRole.FRAME);
    }

    /** @param along either side the beam points to */
    BuildBlock beam(BlockFace along) {
        return of(BlockShape.facing(BlockForm.FULL, along), DungeonRole.FRAME);
    }

    static BuildBlock light(boolean hanging) {
        return BuildBlock.of(DungeonRole.LIGHT.key(), BlockShape.FULL.with("hanging", Boolean.toString(hanging)));
    }

    /** @param uphill the side one climbs to */
    BuildBlock steps(BlockFace uphill) {
        return of(BlockShape.facing(BlockForm.STAIRS, uphill), DungeonRole.STEPS);
    }

    /**
     * A stair upside down under the ceiling.
     *
     * @param wall  the side its full half is on
     * @param shape how it turns the corner, as the game names it
     */
    BuildBlock cornice(BlockFace wall, String shape) {
        return of(BlockShape.facing(BlockForm.STAIRS, wall).onUpperHalf().with("shape", shape), DungeonRole.CEILING);
    }

    BuildBlock door(BlockFace facing, boolean upper, boolean leftHinge) {
        BlockShape shape = BlockShape.facing(BlockForm.DOOR, facing).with("hinge", leftHinge ? "left" : "right");
        return of(upper ? shape.onUpperHalf() : shape, DungeonRole.DOOR);
    }

    static BuildBlock ladder(BlockFace facing) {
        return BuildBlock.exact(FIXTURE, "minecraft:ladder", BlockShape.facing(BlockForm.FULL, facing));
    }

    static BuildBlock rail(String shape) {
        return BuildBlock.exact(FIXTURE, "minecraft:rail", BlockShape.FULL.with("shape", shape));
    }

    static BuildBlock cobweb() {
        return BuildBlock.exact(FIXTURE, "minecraft:cobweb", BlockShape.FULL);
    }
}
