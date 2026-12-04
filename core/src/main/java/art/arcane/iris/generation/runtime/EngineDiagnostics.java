package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.generation.runtime.IrisEngine.InitializationMode;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.iris.world.IrisWorld;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

final class EngineDiagnostics {
    private final PlatformSource platform;
    private final InitializationMode mode;
    private final IrisWorld world;

    EngineDiagnostics(PlatformSource platform, InitializationMode mode, IrisWorld world) {
        this.platform = platform;
        this.mode = mode;
        this.world = world;
    }

    /**
     * One line per engine naming what this pack cannot generate on the running Minecraft version. The published
     * validation result is complete (validation force-loads the whole pack), so it is preferred; an unvalidated pack
     * falls back to what this engine has gated while building its runtime (dimension, regions, biomes). Never throws:
     * a report failure must not take an otherwise working world down with it.
     */
    void logPackCompatSummary(EngineTarget target) {
        try {
            File folder = target.getData().getDataFolder();
            // Runtime data comes from an immutable snapshot; the dimension key identifies the pack.
            String pack = target.getDimension().getLoadKey();
            String worldName = world.name();
            IrisPlatform running = platform.getOrNull();
            String version = running == null ? null : running.minecraftVersion();
            PackValidationResult published = PackValidationRegistry.get(folder.toPath());
            if (published == null) {
                published = PackValidationRegistry.get(folder.getName());
            }
            PackCompatReport report = published != null && !published.getCompatFindings().isEmpty()
                    ? PackCompatReport.of(published.getCompatFindings())
                    : target.getData().getCompatReport();
            if (!report.isEmpty()) {
                IrisLogging.info("World '" + worldName + "' pack '" + pack + "' " + report.summaryLine(version));
            }
            if (target.getDimension().isCompatExcluded()) {
                IrisLogging.error("World '" + worldName + "' pack '" + pack + "' cannot generate on Minecraft "
                        + (version == null || version.isBlank() ? "unknown" : version));
            }
        } catch (Exception e) {
            IrisLogging.reportError("Failed to report pack compatibility for an Iris world;"
                    + " the world keeps generating and the summary is missing.", e);
        }
    }

    void logStudioInitializationPhase(String phase, long startedAtNanos, boolean skipped) {
        if (!mode.studio()) {
            return;
        }
        IrisLogging.info("[Studio engine timing] world=%s kind=%s phase=%s duration=%dms skipped=%s",
                world.name(),
                mode.name().toLowerCase(Locale.ROOT),
                phase,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos),
                Boolean.toString(skipped));
    }
}
