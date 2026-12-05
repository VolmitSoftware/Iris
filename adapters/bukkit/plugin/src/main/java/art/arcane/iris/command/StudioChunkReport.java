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

package art.arcane.iris.command;

import art.arcane.iris.Iris;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.math.M;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Objects;
import java.util.function.Supplier;

/** Writes the chunk report of a world: server details, world size and age, and the biomes and objects in the chunks. */
final class StudioChunkReport {
    private static final int BIOME_SAMPLE_SPACING_BLOCKS = 3;

    private final VolmitSender sender;
    private final Supplier<Engine> engine;

    StudioChunkReport(VolmitSender sender, Supplier<Engine> engine) {
        this.sender = sender;
        this.engine = engine;
    }

    static String hrf(Duration duration) {
        return duration.toString().substring(2).replaceAll("(\\d[HMS])(?!$)", "$1 ").toLowerCase();
    }

    void write(World world, KList<Chunk> chunks) {
        sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_CAPTURING_IGENDATA_FROM_NEARBY_CHUNKS, MessageArgument.untrusted("value", chunks.size())));
        File ff = Iris.instance.getDataFile("reports/" + M.ms() + ".txt");
        try (PrintWriter pw = new PrintWriter(ff)) {
            writeGeneralInfo(pw, chunks);
            long size = regionBytes(world);
            String age = worldAge(world);

            KList<String> biomes = new KList<>();
            KList<String> caveBiomes = new KList<>();
            KMap<String, KMap<String, KList<String>>> objects = new KMap<>();
            collectBiomesAndObjects(chunks, biomes, caveBiomes, objects);

            String[] regionFiles = new File(world.getWorldFolder(), "region").list();
            int regions = regionFiles == null ? 0 : regionFiles.length;

            writeWorldInfo(pw, world, age, regions, size);
            writeBiomeInfo(pw, biomes);
            writeObjectInfo(pw, objects);

            sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_REPORTED, MessageArgument.untrusted("value", ff.getPath())));
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
    }

    private static void writeGeneralInfo(PrintWriter pw, KList<Chunk> chunks) {
        pw.println("=== Iris Chunk Report ===");
        pw.println("== General Info ==");
        pw.println("Iris Version: " + VolmitPlugin.versionOf(Iris.instance));
        pw.println("Bukkit Version: " + Bukkit.getBukkitVersion());
        pw.println("MC Version: " + Bukkit.getVersion());
        pw.println("PaperSpigot: " + (BukkitPlatform.isPaperServer() ? "Yup!" : "Nope!"));
        pw.println("Report Captured At: " + new Date());
        pw.println("Chunks: (" + chunks.size() + "): ");

        for (Chunk i : chunks) {
            pw.println("- [" + i.getX() + ", " + i.getZ() + "]");
        }
    }

    private static long regionBytes(World world) {
        long size = 0;
        try {
            for (File i : Objects.requireNonNull(new File(world.getWorldFolder(), "region").listFiles())) {
                if (i.isFile()) {
                    size += i.length();
                }
            }
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
        return size;
    }

    private static String worldAge(World world) {
        try {
            FileTime creationTime = (FileTime) Files.getAttribute(world.getWorldFolder().toPath(), "creationTime");
            return hrf(Duration.of(M.ms() - creationTime.toMillis(), ChronoUnit.MILLIS));
        } catch (IOException e) {
            IrisLogging.reportError(e);
            return "No idea...";
        }
    }

    private void collectBiomesAndObjects(
            KList<Chunk> chunks,
            KList<String> biomes,
            KList<String> caveBiomes,
            KMap<String, KMap<String, KList<String>>> objects
    ) {
        for (Chunk i : chunks) {
            for (int j = 0; j < 16; j += BIOME_SAMPLE_SPACING_BLOCKS) {

                for (int k = 0; k < 16; k += BIOME_SAMPLE_SPACING_BLOCKS) {

                    assert engine.get() != null;
                    IrisBiome bb = engine.get().getSurfaceBiome((i.getX() * 16) + j, (i.getZ() * 16) + k);
                    IrisBiome bxf = engine.get().getCaveBiome((i.getX() * 16) + j, (i.getZ() * 16) + k);
                    biomes.addIfMissing(bb.getName() + " [" + Form.capitalize(bb.getInferredType().name().toLowerCase()) + "] " + " (" + bb.getLoadFile().getName() + ")");
                    caveBiomes.addIfMissing(bxf.getName() + " (" + bxf.getLoadFile().getName() + ")");
                    exportObjects(bb, engine.get(), objects);
                    exportObjects(bxf, engine.get(), objects);
                }
            }
        }
    }

    private static void writeWorldInfo(PrintWriter pw, World world, String age, int regions, long size) {
        pw.println();
        pw.println("== World Info ==");
        pw.println("World Name: " + world.getName());
        pw.println("Age: " + age);
        pw.println("Folder: " + world.getWorldFolder().getPath());
        pw.println("Regions: " + Form.f(regions));
        pw.println("Chunks: max. " + Form.f(regions * 32 * 32));
        pw.println("World Size: min. " + Form.fileSize(size));
        pw.println();
    }

    private static void writeBiomeInfo(PrintWriter pw, KList<String> biomes) {
        pw.println("== Biome Info ==");
        pw.println("Found " + biomes.size() + " Biome(s): ");

        for (String i : biomes) {
            pw.println("- " + i);
        }
        pw.println();
    }

    private static void writeObjectInfo(PrintWriter pw, KMap<String, KMap<String, KList<String>>> objects) {
        pw.println("== Object Info ==");

        for (String i : objects.k()) {
            pw.println("- " + i);

            for (String j : objects.get(i).k()) {
                pw.println("  @ " + j);

                for (String k : objects.get(i).get(j)) {
                    pw.println("    * " + k);
                }
            }
        }

        pw.println();
    }

    private static void exportObjects(IrisBiome bb, Engine g, KMap<String, KMap<String, KList<String>>> objects) {
        String n1 = bb.getName() + " [" + Form.capitalize(bb.getInferredType().name().toLowerCase()) + "] " + " (" + bb.getLoadFile().getName() + ")";
        int m = 0;
        KSet<String> stop = new KSet<>();
        for (IrisObjectPlacement f : bb.getObjects()) {
            m++;
            String n2 = "Placement #" + m + " (" + f.getPlace().size() + " possible objects)";

            for (String i : f.getPlace()) {
                String nn3 = i + ": [ERROR] Failed to find object!";

                try {
                    if (stop.contains(i)) {
                        continue;
                    }

                    File ff = g.getData().getObjectLoader().findFile(i);
                    art.arcane.iris.generation.geometry.IrisBlockVector sz = IrisObject.sampleSize(ff);
                    nn3 = i + ": size=[" + sz.getBlockX() + "," + sz.getBlockY() + "," + sz.getBlockZ() + "] location=[" + ff.getPath() + "]";
                    stop.add(i);
                } catch (Exception e) {
                    IrisLogging.reportError(e);
                }

                String n3 = nn3;
                objects.computeIfAbsent(n1, (k1) -> new KMap<>())
                        .computeIfAbsent(n2, (k) -> new KList<>()).addIfMissing(n3);
            }
        }
    }
}
