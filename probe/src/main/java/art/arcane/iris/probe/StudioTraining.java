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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Opens a small pack once and asks for every kind of preview, so that Java can note the classes that Iris Studio needs
 * and how their methods run. Its arguments are the pack, its dimension and one of its objects.
 */
public final class StudioTraining {
    private StudioTraining() {
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("iris-training");
        Files.createDirectory(root.resolve("home"));
        StudioFolder folder = new StudioFolder(root);
        Path world = Files.createDirectory(root.resolve("w1"));
        Files.move(RealPackProbeSupport.clonePack(Path.of(args[0]).toFile(), world.toFile()).toPath(), world.resolve("input"));
        try {
            List<String> views = List.of(
                    "terrain 16 16",
                    "region 40 8 8",
                    "chunk 0 0",
                    "map 0 0 BIOME 4 16 false false false PICKS",
                    "model " + encode(args[2]) + " - -");
            BlockingQueue<String> answers = new LinkedBlockingQueue<>();
            StudioServer server = StudioServer.create(folder, answers::add);
            server.accept("open w1 " + encode(args[1]) + " 1337");
            for (int view = 0; view < views.size(); view++) {
                server.accept("run v" + view + " " + views.get(view));
                await("v" + view, server, answers);
            }
        } finally {
            ProbeWorkspaceCleanup.deleteRecursively(root);
        }
        Runtime.getRuntime().halt(0);
    }

    private static String encode(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static void await(String view, StudioServer server, BlockingQueue<String> answers) throws Exception {
        for (String line = answers.take(); !line.equals("STUDIO_READY " + view); line = answers.take()) {
            if (line.equals("STUDIO_PART " + view)) {
                server.accept("more " + view);
            } else if (line.startsWith("STUDIO_FAILED")) {
                throw new IllegalStateException(new String(Base64.getDecoder().decode(line.split(" ")[2]), StandardCharsets.UTF_8));
            }
        }
    }
}
