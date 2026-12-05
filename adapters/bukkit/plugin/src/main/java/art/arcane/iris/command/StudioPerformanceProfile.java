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
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.noise.IrisNoiseGenerator;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;

/** Times every noise style and interpolator, then scores a pack's generators and biomes by the parts they use. */
final class StudioPerformanceProfile {
    private static final int WARMUP_ITERATIONS = 3000;
    private static final int MEASURED_ITERATIONS = 100000;

    private final VolmitSender sender;
    private final KList<String> fileText = new KList<>();

    StudioPerformanceProfile(VolmitSender sender) {
        this.sender = sender;
    }

    void profile(IrisDimension dimension) {
        // Todo: Make this more accurate
        File pack = dimension.getLoadFile().getParentFile().getParentFile();
        File report = Iris.instance.getDataFile("profile.txt");
        IrisProject project = new IrisProject(pack);
        IrisData data = IrisData.get(pack);
        applyPregenPerformanceProfile(dimension);

        sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_CALCULATING_PERFORMANCE_METRICS_NOISE_GENERATORS));
        KMap<NoiseStyle, Double> styleTimings = measureNoiseStyles();
        sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_CALCULATING_INTERPOLATOR_TIMINGS));
        KMap<InterpolationMethod, Double> interpolatorTimings = measureInterpolators();
        sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_PROCESSING_GENERATOR_SCORES));
        KMap<String, Double> generatorTimings = scoreGenerators(data, styleTimings, interpolatorTimings);
        KMap<String, Double> biomeTimings = scoreBiomes(data, styleTimings);

        double m = averageScore(biomeTimings, generatorTimings);
        fileText.add("Average Score: " + m);
        sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_SCORE, MessageArgument.untrusted("value", Form.duration(m, 0))));

        try {
            IO.writeAll(report, fileText.toString("\n"));
        } catch (IOException e) {
            IrisLogging.reportError(e);
        }

        sender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_DONE, MessageArgument.untrusted("value", report.getPath())));
    }

    private void applyPregenPerformanceProfile(IrisDimension dimension) {
        PlatformChunkGenerator activeGenerator = resolveProfileGenerator(dimension);
        Engine activeEngine = activeGenerator == null ? null : activeGenerator.getEngine();

        if (activeEngine != null) {
            IrisToolbelt.applyPregenPerformanceProfile(activeEngine);
        } else {
            IrisToolbelt.applyPregenPerformanceProfile();
        }
    }

    private KMap<NoiseStyle, Double> measureNoiseStyles() {
        KMap<NoiseStyle, Double> styleTimings = new KMap<>();
        for (NoiseStyle i : NoiseStyle.values()) {
            CNG c = i.create(new RNG(i.hashCode()));

            for (int j = 0; j < WARMUP_ITERATIONS; j++) {
                c.noise(j, j + 1000, j * j);
                c.noise(j, -j);
            }

            PrecisionStopwatch px = PrecisionStopwatch.start();

            for (int j = 0; j < MEASURED_ITERATIONS; j++) {
                c.noise(j, j + 1000, j * j);
                c.noise(j, -j);
            }

            styleTimings.put(i, px.getMilliseconds());
        }

        fileText.add("Noise Style Performance Impacts: ");

        for (NoiseStyle i : styleTimings.sortKNumber()) {
            fileText.add(i.name() + ": " + styleTimings.get(i));
        }

        fileText.add("");
        return styleTimings;
    }

    private KMap<InterpolationMethod, Double> measureInterpolators() {
        KMap<InterpolationMethod, Double> interpolatorTimings = new KMap<>();
        for (InterpolationMethod i : InterpolationMethod.values()) {
            IrisInterpolator in = new IrisInterpolator();
            in.setFunction(i);
            in.setHorizontalScale(8);

            NoiseProvider np = (x, z) -> Math.random();

            for (int j = 0; j < WARMUP_ITERATIONS; j++) {
                in.interpolate(j, -j, np);
            }

            PrecisionStopwatch px = PrecisionStopwatch.start();

            for (int j = 0; j < MEASURED_ITERATIONS; j++) {
                in.interpolate(j + 10000, -j - 100000, np);
            }

            interpolatorTimings.put(i, px.getMilliseconds());
        }

        fileText.add("Noise Interpolator Performance Impacts: ");

        for (InterpolationMethod i : interpolatorTimings.sortKNumber()) {
            fileText.add(i.name() + ": " + interpolatorTimings.get(i));
        }

        fileText.add("");
        return interpolatorTimings;
    }

    private KMap<String, Double> scoreGenerators(
            IrisData data,
            KMap<NoiseStyle, Double> styleTimings,
            KMap<InterpolationMethod, Double> interpolatorTimings
    ) {
        KMap<String, Double> generatorTimings = new KMap<>();
        KMap<String, KList<String>> btx = new KMap<>();

        for (String i : data.getGeneratorLoader().getPossibleKeys()) {
            KList<String> vv = new KList<>();
            IrisGenerator g = data.getGeneratorLoader().load(i);
            KList<IrisNoiseGenerator> composites = g.getAllComposites();
            double score = 0;
            int m = 0;
            for (IrisNoiseGenerator j : composites) {
                m++;
                score += styleTimings.get(j.getStyle().getStyle());
                vv.add("Composite Noise Style " + m + " " + j.getStyle().getStyle().name() + ": " + styleTimings.get(j.getStyle().getStyle()));
            }

            score += interpolatorTimings.get(g.getInterpolator().getFunction());
            vv.add("Interpolator " + g.getInterpolator().getFunction().name() + ": " + interpolatorTimings.get(g.getInterpolator().getFunction()));
            generatorTimings.put(i, score);
            btx.put(i, vv);
        }

        fileText.add("Project Generator Performance Impacts: ");

        for (String i : generatorTimings.sortKNumber()) {
            fileText.add(i + ": " + generatorTimings.get(i));

            btx.get(i).forEach((ii) -> fileText.add("  " + ii));
        }

        fileText.add("");
        return generatorTimings;
    }

    private KMap<String, Double> scoreBiomes(IrisData data, KMap<NoiseStyle, Double> styleTimings) {
        KMap<String, Double> biomeTimings = new KMap<>();
        KMap<String, KList<String>> bt = new KMap<>();

        for (String i : data.getBiomeLoader().getPossibleKeys()) {
            KList<String> vv = new KList<>();
            IrisBiome b = data.getBiomeLoader().load(i);
            double score = 0;

            int m = 0;
            for (IrisBiomePaletteLayer j : b.getLayers()) {
                m++;
                score += styleTimings.get(j.getStyle().getStyle());
                vv.add("Palette Layer " + m + ": " + styleTimings.get(j.getStyle().getStyle()));
            }

            score += styleTimings.get(b.getBiomeStyle().getStyle());
            vv.add("Biome Style: " + styleTimings.get(b.getBiomeStyle().getStyle()));
            score += styleTimings.get(b.getChildStyle().getStyle());
            vv.add("Child Style: " + styleTimings.get(b.getChildStyle().getStyle()));
            biomeTimings.put(i, score);
            bt.put(i, vv);
        }

        fileText.add("Project Biome Performance Impacts: ");

        for (String i : biomeTimings.sortKNumber()) {
            fileText.add(i + ": " + biomeTimings.get(i));

            bt.get(i).forEach((ff) -> fileText.add("  " + ff));
        }

        fileText.add("");
        return biomeTimings;
    }

    private static double averageScore(KMap<String, Double> biomeTimings, KMap<String, Double> generatorTimings) {
        double m = 0;
        for (double i : biomeTimings.v()) {
            m += i;
        }
        m /= biomeTimings.size();
        double mm = 0;
        for (double i : generatorTimings.v()) {
            mm += i;
        }
        mm /= generatorTimings.size();
        m += mm;
        return m;
    }

    private PlatformChunkGenerator resolveProfileGenerator(IrisDimension dimension) {
        StudioService studioService = Iris.service(StudioService.class);
        if (studioService != null && studioService.isProjectOpen()) {
            IrisProject activeProject = studioService.getActiveProject();
            if (activeProject != null) {
                if (activeProject.getActiveProvider() instanceof PlatformChunkGenerator activeProvider
                        && isGeneratorDimension(activeProvider, dimension)) {
                    return activeProvider;
                }
            }
        }

        if (!sender.isPlayer()) {
            return null;
        }

        Player player = sender.player();
        if (player == null) {
            return null;
        }

        PlatformChunkGenerator worldAccess = IrisToolbelt.access(player.getWorld());
        if (isGeneratorDimension(worldAccess, dimension)) {
            return worldAccess;
        }

        return null;
    }

    private boolean isGeneratorDimension(PlatformChunkGenerator generator, IrisDimension dimension) {
        if (generator == null || generator.getEngine() == null || dimension == null || dimension.getLoadKey() == null) {
            return false;
        }

        IrisDimension engineDimension = generator.getEngine().getDimension();
        if (engineDimension == null || engineDimension.getLoadKey() == null) {
            return false;
        }

        return engineDimension.getLoadKey().equalsIgnoreCase(dimension.getLoadKey());
    }
}
