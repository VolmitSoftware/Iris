/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.studio;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

final class StudioProjectNames {
    private static final Pattern PROJECT_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final int MAX_PROJECT_NAME_LENGTH = 64;

    private StudioProjectNames() {
    }

    static String normalize(String value) throws IOException {
        if (value == null) {
            throw new IOException("Project name cannot be empty.");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()
                || normalized.length() > MAX_PROJECT_NAME_LENGTH
                || !PROJECT_NAME.matcher(normalized).matches()) {
            throw new IOException("Invalid project name '" + value + "' (allowed: lowercase a-z, 0-9, _ and -).");
        }
        return normalized;
    }

    static File requireSafeWorkspace(File workspaceFolder) throws IOException {
        if (workspaceFolder == null) {
            throw new IOException("Pack workspace is unavailable.");
        }
        Path workspace = workspaceFolder.toPath().toAbsolutePath().normalize();
        Files.createDirectories(workspace);
        if (Files.isSymbolicLink(workspace) || !Files.isDirectory(workspace, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack workspace is missing or unsafe: " + workspace);
        }
        return workspace.toFile();
    }

    static String nextAvailable(File workspace, String baseName) throws IOException {
        String normalizedBase = normalize(baseName);
        Path root = requireSafeWorkspace(workspace).toPath();
        String candidate = normalizedBase;
        int suffix = 2;
        while (Files.exists(root.resolve(candidate), LinkOption.NOFOLLOW_LINKS)) {
            candidate = normalizedBase + suffix++;
        }
        return candidate;
    }
}
