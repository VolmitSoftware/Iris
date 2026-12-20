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


package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Resolves only local resources. The server never loads client classes or requests assets from players. */
public final class StudioResources {
    private static final Pattern PATH = Pattern.compile("(assets|data)/[a-z0-9_.-]+/(?:[a-z0-9_.-]+/)*[a-z0-9_.-]+[.](?:json|png)");
    static final int MAX_ENTRY_BYTES = 32 * 1024 * 1024;
    private static volatile ClientAssets client;
    private static volatile ServerAssets server;
    private static volatile Path worldPack;
    private static volatile ToIntFunction<NativeBlockState> mapColor;

    @FunctionalInterface
    public interface ClientAssets {
        InputStream open(String namespace, String path) throws IOException;
    }

    @FunctionalInterface
    public interface ServerAssets {
        InputStream open(boolean assets, String namespace, String path) throws IOException;
    }

    private StudioResources() {
    }

    public static void bindClient(ClientAssets provider) {
        client = provider;
        BlockTextures.invalidate();
    }

    public static void bindServer(ServerAssets provider, Path pack, ToIntFunction<NativeBlockState> colors) {
        server = provider;
        worldPack = pack;
        mapColor = colors;
        BlockTextures.invalidate();
    }

    static int mapColor(NativeBlockState state) {
        ToIntFunction<NativeBlockState> colors = mapColor;
        try {
            return colors == null ? -1 : colors.applyAsInt(state);
        } catch (RuntimeException unsupported) {
            // Some modded colours need a level or a block entity.
            return -1;
        }
    }

    static boolean validPath(String path) {
        return !path.contains("..") && !path.contains("/./") && PATH.matcher(path).matches();
    }

    private static InputStream open(String path) {
        if (!validPath(path)) {
            return null;
        }
        String[] parts = path.split("/", 3);
        boolean assets = parts[0].equals("assets");
        ClientAssets active = client;
        if (assets && active != null) {
            try {
                InputStream input = active.open(parts[1], parts[2]);
                if (input != null) {
                    return input;
                }
            } catch (IOException | RuntimeException unavailable) {
                // A resource reload may have closed the old pack.
            }
        }
        if (assets) {
            InputStream input = fromPack(worldPack, path);
            if (input != null) {
                return input;
            }
        }
        IrisPlatform platform = IrisPlatforms.getOrNull();
        StudioTextureImport imported = assets && platform != null ? StudioTextureImport.forPlatform(platform) : null;
        if (platform != null) {
            InputStream input = fromPack(platform.dataFolderNoCreate("studio-resources.zip").toPath(), path);
            if (input == null && imported != null) {
                input = fromPack(imported.pack(), path);
            }
            if (input != null) {
                return input;
            }
        }
        ServerAssets installed = server;
        if (installed != null) {
            try {
                InputStream input = installed.open(assets, parts[1], parts[2]);
                if (input != null) {
                    return input;
                }
            } catch (IOException | RuntimeException unavailable) {
                // A data-only pack may reject client resource requests.
            }
        }
        InputStream bundled = StudioResources.class.getResourceAsStream("/" + path);
        if (bundled == null && imported != null && parts[1].equals("minecraft")) {
            return fromPack(imported.vanilla(), path);
        }
        return bundled;
    }

    private static InputStream fromPack(Path file, String path) {
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null || entry.getSize() < 0 || entry.getSize() > MAX_ENTRY_BYTES) {
                return null;
            }
            try (InputStream input = zip.getInputStream(entry)) {
                return new ByteArrayInputStream(input.readNBytes((int) entry.getSize()));
            }
        } catch (IOException invalidPack) {
            return null;
        }
    }

    static JsonObject readJson(String path) throws IOException {
        try (InputStream input = open(path)) {
            if (input == null) {
                return null;
            }
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static BufferedImage readImage(String path) throws IOException {
        try (InputStream input = open(path)) {
            if (input == null) {
                return null;
            }
            BufferedImage image = ImageIO.read(input);
            return image != null && isGrey(image) ? withGreyKept(image) : image;
        }
    }

    private static boolean isGrey(BufferedImage image) {
        return image.getColorModel().getColorSpace().getType() == ColorSpace.TYPE_GRAY;
    }

    // Java treats grey PNGs, like stone's, as linear light and brightens them when converting to RGB; Minecraft reads
    // the stored values as they are.
    private static BufferedImage withGreyKept(BufferedImage image) {
        Raster raster = image.getRaster();
        boolean hasAlpha = raster.getNumBands() > 1;
        int greyMax = (1 << raster.getSampleModel().getSampleSize(0)) - 1;
        int alphaMax = hasAlpha ? (1 << raster.getSampleModel().getSampleSize(1)) - 1 : 1;
        BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int grey = raster.getSample(x, y, 0) * 255 / greyMax;
                int alpha = hasAlpha ? raster.getSample(x, y, 1) * 255 / alphaMax : 255;
                converted.setRGB(x, y, alpha << 24 | grey << 16 | grey << 8 | grey);
            }
        }
        return converted;
    }
}
