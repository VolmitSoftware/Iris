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

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.block.TileData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;

public class HeightmapObjectPlacer implements IObjectPlacer {
    private final long s;
    private final IrisObjectPlacement config;
    private final IObjectPlacer oplacer;
    private final PackRuntime runtime;

    public HeightmapObjectPlacer(RNG rng, int x, int yv, int z, IrisObjectPlacement config, IObjectPlacer oplacer,
                                 PackRuntime runtime) {
        s = rng.nextLong() + yv + z - x;
        this.config = config;
        this.oplacer = oplacer;
        this.runtime = runtime;
    }

    public int getHighest(int param1Int1, int param1Int2, IrisData data) {
        return (int) Math.round(config.getHeightmap().getNoise(this.s, param1Int1, param1Int2, runtime.scopeFor(data)));
    }

    public int getHighest(int param1Int1, int param1Int2, IrisData data, boolean param1Boolean) {
        return (int) Math.round(config.getHeightmap().getNoise(this.s, param1Int1, param1Int2, runtime.scopeFor(data)));
    }

    public void set(int param1Int1, int param1Int2, int param1Int3, NativeBlockState param1BlockData) {
        oplacer.set(param1Int1, param1Int2, param1Int3, param1BlockData);
    }

    @Override
    public boolean beginTreeCanopy(BlockPosition position) {
        return oplacer.beginTreeCanopy(position);
    }

    @Override
    public void endTreeCanopy() {
        oplacer.endTreeCanopy();
    }

    @Override
    public boolean beginCovered(BlockPosition position) {
        return oplacer.beginCovered(position);
    }

    @Override
    public void endCovered() {
        oplacer.endCovered();
    }

    @Override
    public NativeBlockState getTerrain(int x, int y, int z) {
        return oplacer.getTerrain(x, y, z);
    }

    public NativeBlockState get(int param1Int1, int param1Int2, int param1Int3) {
        return oplacer.get(param1Int1, param1Int2, param1Int3);
    }

    public boolean isPreventingDecay() {
        return oplacer.isPreventingDecay();
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        return oplacer.isCarved(x,y,z);
    }

    @Override
    public boolean isSurfaceSolid(int x, int y, int z) {
        return oplacer.isSurfaceSolid(x, y, z);
    }

    public boolean isSolid(int param1Int1, int param1Int2, int param1Int3) {
        return oplacer.isSolid(param1Int1, param1Int2, param1Int3);
    }

    public boolean isUnderwater(int param1Int1, int param1Int2) {
        return oplacer.isUnderwater(param1Int1, param1Int2);
    }

    public int getFluidHeight() {
        return oplacer.getFluidHeight();
    }

    public boolean isDebugSmartBore() {
        return oplacer.isDebugSmartBore();
    }

    public void setTile(int param1Int1, int param1Int2, int param1Int3, TileData param1TileData) {
        oplacer.setTile(param1Int1, param1Int2, param1Int3, param1TileData);
    }

    @Override
    public <T> void setData(int xx, int yy, int zz, T data) {
        oplacer.setData(xx, yy, zz, data);
    }

    @Override
    public void setLoot(int x, int y, int z, String objectKey, String table, IrisData data) {
        oplacer.setLoot(x, y, z, objectKey, table, data);
    }

    @Override
    public <T> T getData(int xx, int yy, int zz, Class<T> t) {
        return oplacer.getData(xx, yy, zz, t);
    }

    @Override
    public Engine getEngine() {
        return oplacer.getEngine();
    }
}
