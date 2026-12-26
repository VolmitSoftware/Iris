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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.land.LandSource;
import art.arcane.iris.probe.browser.PreviewLand;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * The dimensions that Studio lays into the pack folder of a preview.
 *
 * @param pack the pack folder
 */
public record StudioLands(Path pack) implements LandSource {
    @Override
    public DataFiles files(String dimension) {
        try {
            return PreviewLand.read(dimension, Files.readString(pack.resolve(PreviewLand.path(dimension))));
        } catch (NoSuchFileException missing) {
            throw new DatapackException(PreviewLand.missing(dimension), missing);
        } catch (IOException failure) {
            throw new UncheckedIOException("The land of " + dimension + " cannot be read", failure);
        }
    }
}
