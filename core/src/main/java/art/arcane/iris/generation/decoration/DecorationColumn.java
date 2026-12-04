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

package art.arcane.iris.generation.decoration;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

/**
 * The chunk column a decorator works on: the output it writes, the column's position in that output and its world
 * position. One instance walks a whole chunk through {@link #moveTo} so decoration does not allocate per column, which
 * is why a decorator may read it during its call but must not keep it.
 */
public final class DecorationColumn {
    private final Hunk<NativeBlockState> output;
    private int localX;
    private int localZ;
    private int worldX;
    private int worldZ;

    public DecorationColumn(Hunk<NativeBlockState> output) {
        this.output = output;
    }

    public DecorationColumn moveTo(int localX, int localZ, int worldX, int worldZ) {
        this.localX = localX;
        this.localZ = localZ;
        this.worldX = worldX;
        this.worldZ = worldZ;
        return this;
    }

    public Hunk<NativeBlockState> output() {
        return output;
    }

    public int localX() {
        return localX;
    }

    public int localZ() {
        return localZ;
    }

    public int worldX() {
        return worldX;
    }

    public int worldZ() {
        return worldZ;
    }

    public int height() {
        return output.getHeight();
    }

    public boolean containsY(int y) {
        return y >= 0 && y < output.getHeight();
    }

    public NativeBlockState get(int y) {
        return output.get(localX, y, localZ);
    }

    public void set(int y, NativeBlockState state) {
        output.set(localX, y, localZ, state);
    }

    @Override
    public String toString() {
        return "column " + localX + "," + localZ + " at " + worldX + "," + worldZ;
    }
}
