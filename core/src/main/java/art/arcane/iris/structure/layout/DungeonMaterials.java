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
    static final String WATER = "minecraft:water";
    private static final String FIXTURE = "fixture";
    private static final BlockForm[] STONES = {BlockForm.FULL, BlockForm.SLAB, BlockForm.STAIRS, BlockForm.SLAB};

    private final List<ProceduralMaterial> materials = new ArrayList<>();
    private final boolean trodden;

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
        trodden = has(DungeonRole.PATH);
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

    /** Whether the theme says what paths are made of. */
    boolean isTrodden() {
        return trodden;
    }

    /** Whether the theme says what the rock of a cleft is. */
    boolean hasRock() {
        return has(DungeonRole.ROCK);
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

    BuildBlock maze() {
        return of(BlockShape.FULL, DungeonRole.MAZE, DungeonRole.WALL);
    }

    BuildBlock rock() {
        return of(BlockShape.FULL, DungeonRole.ROCK);
    }

    BuildBlock boards() {
        return of(BlockShape.FULL, DungeonRole.BOARDS, DungeonRole.DOOR);
    }

    /** A railing of stone, where wood would catch fire. */
    BuildBlock parapet() {
        return of(BlockShape.of(BlockForm.WALL), DungeonRole.WALL);
    }

    BuildBlock fence() {
        return of(BlockShape.of(BlockForm.FENCE), DungeonRole.FENCE, DungeonRole.FRAME);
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

    /** @param shape how it turns the corner, as the game names it */
    BuildBlock steps(BlockFace uphill, String shape) {
        return of(BlockShape.facing(BlockForm.STAIRS, uphill).with("shape", shape), DungeonRole.STEPS);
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

    /** The same as {@link #cornice} for a band across the ceiling. */
    BuildBlock rib(BlockFace wall, String shape) {
        return of(BlockShape.facing(BlockForm.STAIRS, wall).onUpperHalf().with("shape", shape), DungeonRole.TRIM);
    }

    /** What the end of a beam rests on. */
    BuildBlock bracket(BlockFace wall) {
        return of(BlockShape.facing(BlockForm.STAIRS, wall).onUpperHalf(), DungeonRole.FRAME);
    }

    BuildBlock floorSlab() {
        return of(BlockShape.of(BlockForm.SLAB), DungeonRole.FLOOR);
    }

    /** The thin end of a stone that hangs or stands. */
    BuildBlock tip() {
        return of(BlockShape.of(BlockForm.WALL), DungeonRole.RUBBLE);
    }

    BuildBlock door(BlockFace facing, boolean upper, boolean leftHinge) {
        BlockShape shape = BlockShape.facing(BlockForm.DOOR, facing).with("hinge", leftHinge ? "left" : "right");
        return of(upper ? shape.onUpperHalf() : shape, DungeonRole.DOOR);
    }

    static BuildBlock ladder(BlockFace facing) {
        return BuildBlock.exact(FIXTURE, "minecraft:ladder", BlockShape.facing(BlockForm.FULL, facing));
    }

    static BuildBlock wetLadder(BlockFace facing) {
        return BuildBlock.exact(FIXTURE, "minecraft:ladder", BlockShape.facing(BlockForm.FULL, facing).with("waterlogged", "true"));
    }

    /** @param fluid null for none */
    static boolean isHot(String fluid) {
        return fluid != null && fluid.contains("lava");
    }

    static BuildBlock fluid(String block) {
        return BuildBlock.exact(FIXTURE, block, BlockShape.FULL);
    }

    static BuildBlock chain() {
        return BuildBlock.exact(FIXTURE, "minecraft:iron_chain[axis=y]", BlockShape.FULL);
    }

    static BuildBlock rail(String shape) {
        return BuildBlock.exact(FIXTURE, "minecraft:rail", BlockShape.FULL.with("shape", shape));
    }

    static BuildBlock cobweb() {
        return BuildBlock.exact(FIXTURE, "minecraft:cobweb", BlockShape.FULL);
    }
}
