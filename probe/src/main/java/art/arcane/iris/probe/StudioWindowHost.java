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

import art.arcane.iris.studio.map.StudioWindow;

import javax.imageio.ImageIO;
import java.io.File;
import java.nio.file.Path;

/**
 * Opens the map window of Iris for the pack in {@code input}.
 */
public final class StudioWindowHost {
    private StudioWindowHost() {
    }

    public static void main(String[] args) {
        int code = 0;
        ImageIO.setUseCache(false);
        try {
            show(args[0], Long.parseLong(args[1]), args);
        } catch (Throwable error) {
            error.printStackTrace();
            code = 1;
        }
        System.exit(code);
    }

    private static void show(String dimension, long seed, String[] args) throws Exception {
        System.out.println("STUDIO_PROGRESS Validating the draft with Iris");
        StudioBlocks.load(Path.of("input"));
        try (RealPackProbeSupport.Workspace workspace =
                     RealPackProbeSupport.openWorkspace(new File("input"), dimension, "[studio]")) {
            System.out.println("STUDIO_PROGRESS Loading " + dimension + " and its generators");
            try (RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "studio")) {
                new StudioWindow(session.engine(), dimension, workspace.pack().toPath())
                        .show(Integer.parseInt(args[2]), Integer.parseInt(args[3]), args[4],
                                Boolean.parseBoolean(args[5]), args.length > 6 && args[6].equals("check"));
            }
        }
    }
}
