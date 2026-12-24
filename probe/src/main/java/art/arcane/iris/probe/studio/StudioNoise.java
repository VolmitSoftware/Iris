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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.probe.StudioPreview;

import javax.imageio.ImageIO;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Samples generators, expressions and image maps of the pack in {@code input} for an Iris Studio field window.
 */
public final class StudioNoise {
    private static final int REQUEST_LENGTH = 8;
    private static final Path RESULT = Path.of("preview.bin");

    private StudioNoise() {
    }

    public static void main(String[] args) {
        int code = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            ImageIO.setUseCache(false);
            StudioPlatform.bind(Path.of(".").toAbsolutePath());
            serve(reader, new File("input").getAbsoluteFile());
        } catch (Throwable error) {
            error.printStackTrace();
            code = 1;
        }
        System.exit(code);
    }

    private static void serve(BufferedReader reader, File pack) throws IOException {
        for (String line = reader.readLine(); line != null && !line.equals("quit"); line = reader.readLine()) {
            String[] request = line.split(" ");
            if (request.length != REQUEST_LENGTH || !request[0].equals("noise")) {
                throw new IllegalArgumentException("Expected a field request");
            }
            // Studio rewrites input files after READY, so no lazy reader may stay open.
            IrisData data = IrisData.openRuntime(pack);
            try {
                Files.write(RESULT, StudioPreview.noise(data, Long.parseLong(request[7]), Integer.parseInt(request[1]),
                        Integer.parseInt(request[2]), request, message -> System.out.println("STUDIO_PROGRESS " + message)));
            } finally {
                data.close();
            }
            System.out.println("STUDIO_READY");
        }
    }
}
