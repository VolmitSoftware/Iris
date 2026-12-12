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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The block models, block states and textures the Iris Studio app draws blocks with, as players on this server see
 * them: the resource packs of the server's plugins over the Minecraft client's own assets. The client's come from the
 * client jar the Swing studio keeps in Iris's cache, fetched from Mojang the first time.
 */
public final class StudioAssets {
    private static final String ASSET_FOLDER = "assets/";
    private static final Map<Path, OpenedPack> openedPacks = new HashMap<>();
    private static CompletableFuture<ZipFile> clientJar;

    private StudioAssets() {
    }

    /**
     * @param path such as {@code assets/minecraft/textures/block/stone.png}; empty when neither a resource pack nor the
     *             client has such a file, or the path leaves the asset folder
     * @throws NotReadyException while the client jar is still being fetched, or when fetching it failed
     */
    public static Optional<Asset> read(String path) throws IOException {
        if (!isAssetPath(path)) {
            return Optional.empty();
        }
        List<Path> packs = ClientLooks.resourcePacks();
        for (Path pack : packs) {
            Optional<byte[]> packed = readEntry(openedPack(pack), path);
            if (packed.isPresent()) {
                return Optional.of(new Asset(packed.get(), false));
            }
        }
        return readEntry(openedJar(), path).map(content -> new Asset(content, packs.isEmpty()));
    }

    private static boolean isAssetPath(String path) {
        return path.startsWith(ASSET_FOLDER) && !path.contains("..") && !path.contains("\\") && !path.contains("//");
    }

    private static Optional<byte[]> readEntry(ZipFile archive, String path) throws IOException {
        ZipEntry entry = archive.getEntry(path);
        if (entry == null || entry.isDirectory()) {
            return Optional.empty();
        }
        try (InputStream content = archive.getInputStream(entry)) {
            return Optional.of(content.readAllBytes());
        }
    }

    // A plugin writes its pack anew when it reloads, so a pack is opened again once its file has changed.
    private static synchronized ZipFile openedPack(Path pack) throws IOException {
        FileTime modified = Files.getLastModifiedTime(pack);
        OpenedPack opened = openedPacks.get(pack);
        if (opened != null && opened.modified().equals(modified)) {
            return opened.archive();
        }
        if (opened != null) {
            opened.archive().close();
        }
        ZipFile archive = new ZipFile(pack.toFile());
        openedPacks.put(pack, new OpenedPack(archive, modified));
        return archive;
    }

    private static synchronized ZipFile openedJar() {
        if (clientJar == null) {
            clientJar = MinecraftClientJar.open();
        }
        if (!clientJar.isDone()) {
            throw new NotReadyException("Fetching the Minecraft client for its textures");
        }
        if (clientJar.isCompletedExceptionally()) {
            clientJar = null;
            throw new NotReadyException("Could not fetch the Minecraft client");
        }
        return clientJar.join();
    }

    /**
     * @param fixed whether the file stays the same for as long as this Minecraft version runs: the client's own files,
     *              when no plugin's resource pack can replace them
     */
    public record Asset(byte[] content, boolean fixed) {
    }

    private record OpenedPack(ZipFile archive, FileTime modified) {
    }

    /** The assets cannot be read yet; the message says why, for the studio to show. */
    public static final class NotReadyException extends RuntimeException {
        NotReadyException(String message) {
            super(message);
        }
    }
}
