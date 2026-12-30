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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.VillagePoints;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralFixture;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.IntegerOptions;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.documentation.Description;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Description("One block of a piece, placed as seen when looking at its front from the room, or from the south outdoors. Set a fixture for a block of its own, or a role to cut one from a material.")
public final class FurnitureBlock {
    private static final Pattern DIRECTION = Pattern.compile("[\\[,](?:facing=(?=north|east|south|west|up|down)|axis=(?=[xyz]))(\\w+)");

    @MinNumber(-PackLimits.MAX_BUILDING_SIZE)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks to the right of the piece's spot; negative is to the left.")
    private int right = 0;

    @MinNumber(-PackLimits.MAX_BUILDING_SIZE)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks above the floor or the ground. Under the ceiling, blocks below it.")
    private int up = 0;

    @MinNumber(-PackLimits.MAX_BUILDING_SIZE)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks out from the wall, or toward the front.")
    private int out = 0;

    @Description("The block, with what it holds. A bed brings its other half. A direction written on the block counts with its front to the south and turns with the piece.")
    private ProceduralFixture fixture;

    @FreeText
    @Description("The material role the block is cut from when it has no fixture. Unset, it is furniture in a room and the part's own role outdoors.")
    private String role = "";

    @Description("What it is cut to when it has no fixture.")
    private BlockForm form = BlockForm.FULL;

    @IntegerOptions({0, 90, 180, 270})
    @Description("Degrees it is turned clockwise from facing the front.")
    private int turn = 0;

    @Description("If true a slab, stair or trapdoor takes the upper half of its spot.")
    private boolean upper = false;

    @RegistryListResource(IrisMarker.class)
    @Description("The marker placed on it when it has no fixture, such as one that lays a cushion on a chair.")
    private String marker = "";

    /** A block whose spot is told apart from it. */
    static FurnitureBlock of(ProceduralFixture fixture, String role, BlockForm form, int turn, boolean upper, String marker) {
        FurnitureBlock block = new FurnitureBlock();
        block.fixture = fixture;
        block.role = role;
        block.form = form;
        block.turn = turn;
        block.upper = upper;
        block.marker = marker;
        return block;
    }

    int right() {
        return right;
    }

    int up() {
        return up;
    }

    int out() {
        return out;
    }

    String role() {
        return role == null || role.isBlank() ? BuildRole.FURNITURE.key() : role;
    }

    /** Whether it holds loot, a spawner or anything else players come for. */
    boolean holdsSomething() {
        return fixture != null && fixture.held() != null;
    }

    /** Whether people walk up to it: a bed, a workstation or what holds something. */
    boolean isUsed() {
        return isBed() || holdsSomething() || VillagePoints.isStation(written());
    }

    /** Whether it would hide a window it stands before. */
    boolean fillsItsSpot() {
        if (fixture == null) {
            return form == null || form == BlockForm.FULL;
        }
        NativeBlockState state = B.getStateOrNull(written(), false);
        return state != null && BlockForms.fillsBlock(state);
    }

    boolean isBed() {
        return written().contains("_bed");
    }

    /** Whether it is fixed to the wall behind it, like a torch or a ladder. */
    boolean isOnWall() {
        return written().contains("wall_") || written().contains("ladder");
    }

    /** How it is cut and turned when the piece has its back to the side. Stairs and beds face their back, the rest the front. */
    BlockShape shape(BlockFace back) {
        boolean backed = fixture == null ? form == BlockForm.STAIRS : written().contains("_stairs") || isBed();
        BlockFace direction = writtenDirection();
        BlockFace facing = (direction != null ? direction.turned(back.quartersFrom(BlockFace.NORTH)) : backed ? back : back.opposite())
                .turned(Math.floorMod(turn / 90, 4));
        return new BlockShape(fixture == null && form != null ? form : BlockForm.FULL, facing, upper, Map.of());
    }

    /** Where the block's text points it, with the front to the south; null when it does not say. */
    private BlockFace writtenDirection() {
        Matcher direction = DIRECTION.matcher(written());
        if (!direction.find()) {
            return null;
        }
        return switch (direction.group(1)) {
            case "x" -> BlockFace.EAST;
            case "y" -> BlockFace.UP;
            case "z" -> BlockFace.SOUTH;
            default -> BlockFace.valueOf(direction.group(1).toUpperCase(Locale.ROOT));
        };
    }

    /**
     * The block to place, holding its contents where their condition holds.
     *
     * @param unset the role it is cut from when it names none; null for the part's own
     * @param foot  whether it is the second half of a bed
     */
    BuildBlock placed(BuildSite site, BlockShape shape, String unset, boolean foot) {
        if (fixture == null) {
            BuildBlock cut = BuildBlock.of(role == null || role.isBlank() ? unset : role, shape);
            return marker == null || marker.isBlank() ? cut : cut.holding(ObjectFixture.of(List.of(), null, marker, List.of()));
        }
        BuildBlock block = BuildBlock.exact(BuildRole.FURNITURE.key(), fixture.block(), isBed() ? shape.with("part", foot ? "foot" : "head") : shape);
        return foot || !site.holds(fixture.when()) ? block : block.holding(fixture.held());
    }

    private String written() {
        return fixture == null || fixture.block() == null ? "" : fixture.block();
    }
}
