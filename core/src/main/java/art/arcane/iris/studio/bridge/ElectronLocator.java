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

package art.arcane.iris.studio.bridge;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Finds the Electron a studio checkout runs on: the one the settings name, else the checkout's own npm install, else
 * electron on the PATH. Windows' npm shims (.cmd) are left out: the server starts the real binary only.
 */
final class ElectronLocator {
    private static final String COMMAND = "electron";
    private static final String WINDOWS_EXECUTABLE_SUFFIX = ".exe";
    private static final Path INSTALLED_PACKAGE = Path.of("node_modules", "electron");
    /** Written by Electron's npm package: the binary's path inside its dist folder, which differs per platform. */
    private static final String BINARY_PATH_FILE = "path.txt";
    private static final String BINARY_FOLDER = "dist";

    private ElectronLocator() {
    }

    static Optional<Path> locate(Path checkout, String configured, String searchPath, boolean windows) {
        if (configured != null && !configured.isBlank()) {
            return configuredBinary(configured.trim(), searchPath, windows);
        }
        return installedIn(checkout).or(() -> onSearchPath(COMMAND, searchPath, windows));
    }

    private static Optional<Path> configuredBinary(String configured, String searchPath, boolean windows) {
        Path path;
        try {
            path = Path.of(configured);
        } catch (InvalidPathException error) {
            return Optional.empty();
        }
        if (path.isAbsolute() || path.getNameCount() > 1) {
            return executable(path);
        }
        return onSearchPath(configured, searchPath, windows);
    }

    private static Optional<Path> installedIn(Path checkout) {
        Path electronPackage = checkout.resolve(INSTALLED_PACKAGE);
        try {
            String binary = Files.readString(electronPackage.resolve(BINARY_PATH_FILE)).trim();
            return executable(electronPackage.resolve(BINARY_FOLDER).resolve(binary));
        } catch (IOException | InvalidPathException error) {
            return Optional.empty();
        }
    }

    private static Optional<Path> onSearchPath(String command, String searchPath, boolean windows) {
        if (searchPath == null) {
            return Optional.empty();
        }
        List<String> names = windows ? List.of(command, command + WINDOWS_EXECUTABLE_SUFFIX) : List.of(command);
        for (String folder : searchPath.split(File.pathSeparator)) {
            Optional<Path> found = inFolder(folder, names);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private static Optional<Path> inFolder(String folder, List<String> names) {
        if (folder.isBlank()) {
            return Optional.empty();
        }
        try {
            for (String name : names) {
                Optional<Path> found = executable(Path.of(folder, name));
                if (found.isPresent()) {
                    return found;
                }
            }
        } catch (InvalidPathException error) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static Optional<Path> executable(Path path) {
        return Files.isRegularFile(path) && Files.isExecutable(path) ? Optional.of(path) : Optional.empty();
    }
}
