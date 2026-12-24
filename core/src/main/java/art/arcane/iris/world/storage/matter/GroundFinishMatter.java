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

package art.arcane.iris.world.storage.matter;

import art.arcane.iris.structure.layout.GroundFinish;
import art.arcane.volmlib.util.data.palette.Palette;
import art.arcane.volmlib.util.matter.Sliced;
import art.arcane.volmlib.util.matter.slices.RawMatter;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

@Sliced
public final class GroundFinishMatter extends RawMatter<GroundFinish> {
    private static final GroundFinish[] FINISHES = GroundFinish.values();

    public GroundFinishMatter() {
        this(1, 1, 1);
    }

    public GroundFinishMatter(int width, int height, int depth) {
        super(width, height, depth, GroundFinish.class);
    }

    @Override
    public Palette<GroundFinish> getGlobalPalette() {
        return null;
    }

    @Override
    public void writeNode(GroundFinish finish, DataOutputStream output) throws IOException {
        output.writeByte(finish.ordinal());
    }

    @Override
    public GroundFinish readNode(DataInputStream input) throws IOException {
        int ordinal = input.readUnsignedByte();
        if (ordinal >= FINISHES.length) {
            throw new IOException("Unknown ground finish " + ordinal);
        }
        return FINISHES[ordinal];
    }
}
