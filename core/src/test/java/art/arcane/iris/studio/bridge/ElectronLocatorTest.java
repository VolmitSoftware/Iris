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

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ElectronLocatorTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void prefersTheCheckoutsOwnElectron() throws IOException {
        Path checkout = folder.newFolder("studio").toPath();
        Path installed = installElectron(checkout);
        Path onPath = executable(folder.newFolder("bin").toPath().resolve("electron"));

        assertEquals(Optional.of(installed), ElectronLocator.locate(checkout, "", onPath.getParent().toString(), false));
    }

    @Test
    public void fallsBackToElectronOnThePath() throws IOException {
        Path checkout = folder.newFolder("studio").toPath();
        Path empty = folder.newFolder("empty").toPath();
        Path onPath = executable(folder.newFolder("bin").toPath().resolve("electron"));
        String searchPath = empty + File.pathSeparator + onPath.getParent();

        assertEquals(Optional.of(onPath), ElectronLocator.locate(checkout, null, searchPath, false));
    }

    @Test
    public void takesTheConfiguredBinaryOverTheCheckouts() throws IOException {
        Path checkout = folder.newFolder("studio").toPath();
        installElectron(checkout);
        Path configured = executable(folder.newFolder("electron-46").toPath().resolve("electron"));

        assertEquals(Optional.of(configured), ElectronLocator.locate(checkout, configured.toString(), null, false));
    }

    @Test
    public void looksUpAConfiguredCommandOnThePath() throws IOException {
        Path checkout = folder.newFolder("studio").toPath();
        installElectron(checkout);
        Path command = executable(folder.newFolder("bin").toPath().resolve("electron45"));

        assertEquals(Optional.of(command), ElectronLocator.locate(checkout, "electron45", command.getParent().toString(), false));
    }

    @Test
    public void findsTheWindowsExecutableByItsPlainName() throws IOException {
        Path checkout = folder.newFolder("studio").toPath();
        Path command = executable(folder.newFolder("bin").toPath().resolve("electron.exe"));

        assertEquals(Optional.of(command), ElectronLocator.locate(checkout, "", command.getParent().toString(), true));
    }

    @Test
    public void findsNothingWhenNoElectronIsInstalled() throws IOException {
        Path checkout = folder.newFolder("studio").toPath();
        Path missing = checkout.resolve("electron-gone").resolve("electron");

        assertTrue(ElectronLocator.locate(checkout, "", folder.getRoot().toString(), false).isEmpty());
        assertTrue(ElectronLocator.locate(checkout, missing.toString(), null, false).isEmpty());
    }

    private static Path installElectron(Path checkout) throws IOException {
        Path electronPackage = Files.createDirectories(checkout.resolve("node_modules").resolve("electron"));
        Files.writeString(electronPackage.resolve("path.txt"), "electron");
        return executable(Files.createDirectories(electronPackage.resolve("dist")).resolve("electron"));
    }

    private static Path executable(Path path) throws IOException {
        Files.writeString(path, "#!/bin/sh\n");
        assertTrue(path.toFile().setExecutable(true));
        return path;
    }
}
