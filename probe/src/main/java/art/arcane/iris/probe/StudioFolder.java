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
package art.arcane.iris.probe;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The folder of one {@link StudioServer}. Iris Studio makes it new, with nothing in it but an empty {@code home} for
 * Java. The server removes its own places in it and nothing else.
 */
final class StudioFolder {
    private static final String HOME = "home";
    private static final Pattern PLACE = Pattern.compile("[vw]\\d+");

    private final Path root;
    private final Set<Path> places = new LinkedHashSet<>();

    StudioFolder(Path root) throws IOException {
        if (!root.isAbsolute() || !holds(root, List.of(HOME)) || !holds(root.resolve(HOME), List.of())) {
            throw new IllegalArgumentException("The server needs a new folder that Iris Studio made, not \"" + root + "\"");
        }
        this.root = root;
    }

    private static boolean holds(Path folder, List<String> names) throws IOException {
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).toList().equals(names);
        }
    }

    Path home() {
        return root.resolve(HOME);
    }

    /** The place of a world or a view, which goes with the server. */
    Path own(String name) {
        if (!PLACE.matcher(name).matches()) {
            throw new IllegalArgumentException("Not the name of a world or a view: " + name);
        }
        Path place = root.resolve(name);
        places.add(place);
        return place;
    }

    void delete() throws IOException {
        for (Path place : places) {
            ProbeWorkspaceCleanup.deleteRecursively(place);
        }
        try {
            ProbeWorkspaceCleanup.deleteRecursively(home());
        } catch (FileSystemException used) {
            // Windows keeps the folder that this process runs in. Studio removes it afterwards.
            if (!holds(home(), List.of())) {
                throw used;
            }
            return;
        }
        try {
            Files.delete(root);
        } catch (DirectoryNotEmptyException foreign) {
            // The files of someone else stay.
        }
    }
}
