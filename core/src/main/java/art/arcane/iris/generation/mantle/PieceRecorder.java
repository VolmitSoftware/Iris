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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;

import java.util.HashMap;
import java.util.Map;

/** Takes down what the pieces of a structure write, without a look at any block of the world. */
final class PieceRecorder implements IObjectPlacer {
    private final EngineMantle engineMantle;
    private final RecordedPieces recorded = new RecordedPieces();
    private final Map<BlockPosition, String> markers = new HashMap<>();
    /** Where the next block goes that has to look at what stands there, and how. */
    private BlockPosition expected;
    private int flags;

    PieceRecorder(EngineMantle engineMantle) {
        this.engineMantle = engineMantle;
    }

    RecordedPieces recorded() {
        return recorded.trimmed();
    }

    private void expect(int x, int y, int z, int looks) {
        BlockPosition position = new BlockPosition(x, y, z);
        if (!position.equals(expected)) {
            expected = position;
            flags = 0;
        }
        flags |= looks;
    }

    @Override
    public boolean isFree(int x, int y, int z, boolean entersWater) {
        expected = null;
        expect(x, y, z, RecordedPieces.FREE | (entersWater ? RecordedPieces.ENTERS : 0));
        return true;
    }

    @Override
    public NativeBlockState waterlogged(int x, int y, int z, NativeBlockState state, boolean entersWater) {
        expect(x, y, z, RecordedPieces.SOAKS | (entersWater ? RecordedPieces.SOAKS_DRY : 0));
        return state;
    }

    @Override
    public NativeBlockState emptied(int x, int y, int z) {
        expect(x, y, z, RecordedPieces.EMPTIED);
        return EngineMantle.AIR.get();
    }

    @Override
    public boolean beginTreeCanopy(BlockPosition position) {
        expect(position.getX(), position.getY(), position.getZ(), RecordedPieces.YIELDS);
        return true;
    }

    @Override
    public void set(int x, int y, int z, NativeBlockState state) {
        BlockPosition position = new BlockPosition(x, y, z);
        recorded.add(x, y, z, state, position.equals(expected) ? flags : 0);
        expected = null;
        markers.remove(position);
    }

    @Override
    public void setTile(int x, int y, int z, TileData tile) {
        recorded.add(x, y, z, new TileWrapper(tile), 0);
    }

    @Override
    public <T> void setData(int x, int y, int z, T data) {
        recorded.add(x, y, z, data, 0);
        if (data instanceof String marker) {
            markers.put(new BlockPosition(x, y, z), marker);
        }
    }

    @Override
    public <T> T getData(int x, int y, int z, Class<T> type) {
        if (type != String.class) {
            throw unknown("the " + type.getSimpleName(), x, y, z);
        }
        return type.cast(markers.get(new BlockPosition(x, y, z)));
    }

    @Override
    public NativeBlockState get(int x, int y, int z) {
        throw unknown("the block", x, y, z);
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        throw unknown("a cave", x, y, z);
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        throw unknown("the block", x, y, z);
    }

    private static IllegalStateException unknown(String what, int x, int y, int z) {
        return new IllegalStateException("A structure piece asked for " + what + " at " + x + "," + y + "," + z + " before its chunk is written");
    }

    @Override
    public int getHighest(int x, int z, IrisData data) {
        return engineMantle.getHighest(x, z, data);
    }

    @Override
    public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        return engineMantle.getHighest(x, z, data, ignoreFluid);
    }

    @Override
    public boolean isPreventingDecay() {
        return engineMantle.isPreventingDecay();
    }

    @Override
    public boolean isSurfaceSolid(int x, int y, int z) {
        return getEngine().isTerrainSurfaceSolid(x, y, z);
    }

    @Override
    public boolean isUnderwater(int x, int z) {
        return engineMantle.isUnderwater(x, z);
    }

    @Override
    public int getFluidHeight() {
        return engineMantle.getFluidHeight();
    }

    @Override
    public boolean isDebugSmartBore() {
        return engineMantle.isDebugSmartBore();
    }

    @Override
    public Engine getEngine() {
        return engineMantle.getEngine();
    }
}
