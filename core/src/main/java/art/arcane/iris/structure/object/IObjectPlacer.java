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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.StructurePlacementMarker;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;
import org.jetbrains.annotations.Nullable;

public interface IObjectPlacer {
    int getHighest(int x, int z, IrisData data);

    int getHighest(int x, int z, IrisData data, boolean ignoreFluid);

    void set(int x, int y, int z, NativeBlockState d);

    NativeBlockState get(int x, int y, int z);

    /**
     * The terrain block at this position, ignoring anything objects have written. Live-world placers read the
     * world; generation placers answer from the terrain model because terrain is written after objects.
     * Null means this placer cannot tell.
     */
    default @Nullable NativeBlockState getTerrain(int x, int y, int z) {
        return get(x, y, z);
    }

    default boolean beginTreeCanopy(BlockPosition position) {
        NativeBlockState existing = get(position.getX(), position.getY(), position.getZ());
        return existing == null || !existing.isSolid();
    }

    default void endTreeCanopy() {
    }

    /** Whether a block that is held by others may take this position: nothing stands there, or only water that it may stand in. */
    default boolean isFree(int x, int y, int z, boolean entersWater) {
        NativeBlockState existing = get(x, y, z);
        return existing == null || B.isAir(existing) || entersWater && B.isWater(existing);
    }

    /**
     * The state with the water of this position. Generation keeps it as drawn, because the terrain is not there yet, see
     * {@link art.arcane.iris.generation.decoration.StandingWater}.
     */
    default NativeBlockState waterlogged(int x, int y, int z, NativeBlockState state) {
        return IrisProceduralBlocks.normalizeWaterlogging(state, get(x, y, z), true);
    }

    /** What stays where an object empties this position and lets the sea in: water or lava where it stands, air everywhere else. */
    default NativeBlockState emptied(int x, int y, int z) {
        if (B.isWater(get(x, y, z))) {
            return ObjectBlockPass.WATER.get();
        }
        if (!isUnderwater(x, z) || y > getFluidHeight(x, z)) {
            return ObjectBlockPass.AIR.get();
        }
        NativeBlockState fluid = getTerrain(x, getFluidHeight(x, z), z);
        return B.isFluid(fluid) ? fluid : ObjectBlockPass.WATER.get();
    }

    boolean isPreventingDecay();

    boolean isCarved(int x, int y, int z);

    /**
     * Whether the block at this position is real, solid ground. Only live-world placers can answer this;
     * at mantle time terrain has not been written yet, so the height stream is the authority.
     */
    default boolean isSurfaceSolid(int x, int y, int z) {
        return true;
    }

    boolean isSolid(int x, int y, int z);

    default @Nullable CaveCell caveCell(int x, int y, int z) {
        return null;
    }

    enum CaveCell {
        OPEN,
        GROUND,
        FLUID
    }

    boolean isUnderwater(int x, int z);

    int getFluidHeight();

    default int getFluidHeight(int x, int z) {
        Engine engine = getEngine();
        if (engine == null || engine.getComplex() == null) {
            return getFluidHeight();
        }
        int coordinateShift = getFluidHeight() - engine.getDimension().getFluidHeight();
        return coordinateShift + (int) Math.round(
                engine.getComplex().getWaterHeadStream().get(x, z)
        );
    }

    boolean isDebugSmartBore();

    void setTile(int xx, int yy, int zz, TileData tile);

    <T> void setData(int xx, int yy, int zz, T data);

    /**
     * Gives the chest or barrel just placed here the loot of {@code table} and nothing else. Generation leaves it in
     * the placement marker for when the chunk loads; placers of a live world fill the container at once.
     */
    default void setLoot(int x, int y, int z, String objectKey, String table, IrisData data) {
        setData(x, y, z, StructurePlacementMarker.withLoot(getData(x, y, z, String.class), objectKey, table));
    }

    <T> @Nullable T getData(int xx, int yy, int zz, Class<T> t);

    Engine getEngine();
}
