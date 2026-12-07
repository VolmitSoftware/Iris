package art.arcane.iris.purity;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * A catch whose body is empty says nothing about whether the failure was expected. On world lifecycle,
 * world replacement, runtime control, safeguard, service enable and disable, and generation paths that is
 * the difference between a diagnosable server and a silent one, so these packages carry none: an optional
 * API that is genuinely absent goes through {@code CapabilityProbe}, and everything else reports.
 */
public class SwallowedFailurePolicyTest {
    private static final List<String> PROTECTED_ROOTS = List.of(
            "src/main/java/art/arcane/iris/world/runtime",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/runtime/InPlaceChunkRegenerator.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/runtime/ChunkJobReporter.java",
            "src/main/java/art/arcane/iris/generation/validation",
            "src/main/java/art/arcane/iris/studio/object",
            "src/main/java/art/arcane/iris/studio/StudioOpenCoordinator.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/studio/BukkitStudioWorlds.java",
            "src/main/java/art/arcane/iris/studio/jigsaw",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/studio/jigsaw",
            "src/main/java/art/arcane/iris/world/lifecycle",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/IrisRuntimeStatics.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/BukkitPublicBackend.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/CapabilitySnapshot.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/PaperLikeRuntimeBackend.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldLifecycleBackend.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldLifecycleRequest.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldLifecycleService.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldLifecycleStaging.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldLifecycleSupport.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldUnloadBoundaryRegistry.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/lifecycle/WorldsProviderBackend.java",
            "src/main/java/art/arcane/iris/world/safeguard",
            "src/main/java/art/arcane/iris/integration",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/integration/MultiverseCoreLink.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/integration/ExternalDataService.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/integration/ExternalDataProvider.java",
            "src/main/java/art/arcane/iris/world/tree",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/entity/EntityRiseStamp.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/entity/EntityRiseService.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/studio/StudioService.java",
            "src/main/java/art/arcane/iris/studio/WorldPackPublishing.java",
            "src/main/java/art/arcane/iris/studio/FailureDetail.java",
            "src/main/java/art/arcane/iris/studio/GenerationHistoryPublisher.java",
            "src/main/java/art/arcane/iris/studio/PackMutationLeases.java",
            "src/main/java/art/arcane/iris/studio/PackStaging.java",
            "src/main/java/art/arcane/iris/studio/PublishedPackValidation.java",
            "src/main/java/art/arcane/iris/studio/StudioOpenAdmission.java",
            "src/main/java/art/arcane/iris/studio/StudioPackDownloads.java",
            "src/main/java/art/arcane/iris/studio/StudioProjectCreator.java",
            "src/main/java/art/arcane/iris/studio/StudioProjectNames.java",
            "src/main/java/art/arcane/iris/studio/StudioProjectScaffold.java",
            "src/main/java/art/arcane/iris/studio/StudioProjectSession.java",
            "src/main/java/art/arcane/iris/studio/ServerStudio.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/studio/StudioWorldShutdown.java",
            "src/main/java/art/arcane/iris/studio/WorldPackInstallation.java",
            "src/main/java/art/arcane/iris/studio/PackDownloadProgressReporter.java",
            "src/main/java/art/arcane/iris/generation/runtime/EngineMaintenance.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/generation/runtime/GlobalCacheService.java",
            "src/main/java/art/arcane/iris/generation/runtime/PreservationService.java",
            "src/main/java/art/arcane/iris/diagnostics/LogFilterService.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/platform/bukkit/BoardService.java",
            "src/main/java/art/arcane/iris/localization",
            "src/main/java/art/arcane/iris/structure/authoring",
            "src/main/java/art/arcane/iris/configuration/IrisSettings.java",
            "src/main/java/art/arcane/iris/generation/decoration/DecoratorCore.java",
            "src/main/java/art/arcane/iris/generation/decoration/DecoratorPlatformHooks.java",
            "src/main/java/art/arcane/iris/generation/decoration/FloatingDecorator.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisCeilingDecorator.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisEngineDecorator.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisSeaFloorDecorator.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisSeaSurfaceDecorator.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisShoreLineDecorator.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisSpeleothems.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisSugarCane.java",
            "src/main/java/art/arcane/iris/generation/decoration/IrisSurfaceDecorator.java",
            "src/main/java/art/arcane/iris/world/history",
            "../spi/src/main/java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/Iris.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/IrisRuntime.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/RuntimeStartup.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/RuntimeShutdown.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/RuntimeSession.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/ShutdownProtection.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/GeneratorShutdown.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/StartupWorlds.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/StartupSplash.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/EnableTimings.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/integration/PlaceholderApiHookup.java",
            "../adapters/bukkit/plugin/src/main/java/art/arcane/iris/world/PendingWorldReplacementManager.java"
    );
    private static final List<String> PRODUCTION_ROOTS = List.of(
            "src/main/java",
            "agent/src/main/java",
            "../spi/src/main/java",
            "../probe/src/main/java",
            "../adapters/bukkit/plugin/src/main/java",
            "../adapters/client-common/src/main/java",
            "../adapters/modded-common/src/main/java",
            "../adapters/fabric/src/main/java",
            "../adapters/forge/src/main/java",
            "../adapters/neoforge/src/main/java"
    );
    private static final Set<String> BROAD_FAILURE_TYPES = Set.of("Throwable", "Exception", "Error");
    private static final Pattern IGNORED_CATCH = Pattern.compile("^\\s*}?\\s*catch \\([^)]*\\)\\s*\\{\\s*$");
    private static final Pattern CATCH_DECLARATION = Pattern.compile("catch \\(([^)]*)\\s+(\\w+)\\)");

    @Test
    public void noProtectedPathEndsAFailureInAnEmptyCatch() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : sourcesUnder(PROTECTED_ROOTS)) {
            for (EmptyCatch emptyCatch : emptyCatches(file)) {
                offenders.add(emptyCatch.location());
            }
        }

        assertTrue("Empty catch blocks on protected paths: " + String.join("\n", offenders), offenders.isEmpty());
    }

    /**
     * Outside the protected paths an empty catch is allowed only when it says so: the caught type is
     * narrower than {@code Exception} and the parameter is named {@code ignored}.
     */
    @Test
    public void everyProductionEmptyCatchIsNarrowAndNamedIgnored() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : sourcesUnder(PRODUCTION_ROOTS)) {
            for (EmptyCatch emptyCatch : emptyCatches(file)) {
                if (!emptyCatch.isDeclaredIgnorable()) {
                    offenders.add(emptyCatch.location());
                }
            }
        }

        assertTrue("Empty catch blocks that are broad or not named ignored: " + String.join("\n", offenders),
                offenders.isEmpty());
    }

    /**
     * The reporting front door is what makes a failure visible, so a protected path must not print a
     * caught throwable's message on its own and call that handled.
     */
    @Test
    public void theProbeHelperIsTheOnlyQuietFailurePath() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : sourcesUnder(PRODUCTION_ROOTS)) {
            String source = Files.readString(file);
            if (source.contains("catch (Throwable ignored)") || source.contains("catch (Exception ignored)")) {
                offenders.add(file.toString());
            }
        }

        assertTrue("Production sources still ignore a broad caught failure: " + String.join("\n", offenders),
                offenders.isEmpty());
    }

    private static List<EmptyCatch> emptyCatches(Path file) throws IOException {
        List<EmptyCatch> found = new ArrayList<>();
        List<String> lines = Files.readAllLines(file);
        for (int i = 0; i < lines.size() - 1; i++) {
            String line = lines.get(i);
            if (IGNORED_CATCH.matcher(line).matches() && "}".equals(lines.get(i + 1).trim())) {
                found.add(new EmptyCatch(file + ":" + (i + 1) + " " + line.trim(), line));
            }
        }
        return found;
    }

    private static List<Path> sourcesUnder(List<String> roots) throws IOException {
        List<Path> files = new ArrayList<>();
        for (String root : roots) {
            Path path = Path.of(root);
            assertTrue("Source root is missing: " + root, Files.exists(path));
            if (Files.isRegularFile(path)) {
                files.add(path);
                continue;
            }
            try (Stream<Path> walk = Files.walk(path)) {
                walk.filter(candidate -> candidate.toString().endsWith(".java")).forEach(files::add);
            }
        }
        return files;
    }

    private record EmptyCatch(String location, String declaration) {
        boolean isDeclaredIgnorable() {
            Matcher matcher = CATCH_DECLARATION.matcher(declaration);
            if (!matcher.find() || !matcher.group(2).startsWith("ignored")) {
                return false;
            }
            for (String caughtType : matcher.group(1).split("\\|")) {
                if (BROAD_FAILURE_TYPES.contains(caughtType.trim())) {
                    return false;
                }
            }
            return true;
        }
    }
}
