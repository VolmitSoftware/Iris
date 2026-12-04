package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureBackend;
import art.arcane.iris.structure.authoring.StructureCapability;
import art.arcane.iris.structure.authoring.StructureHash;
import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureOwnershipManifest;
import art.arcane.iris.structure.authoring.StructureSource;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Inspect diagnostics and apply outcomes, each from the smallest pack that provokes them. */
public class IrisStructureAdoptionScenarioTest {
    private static final int RESOURCES = 1_000;
    private static final long TOTAL_BYTES = 16L * 1024L * 1024L;
    private static final int STRUCTURES_SCANNED = 1_000;
    private static final int ACTIVE_PLANS = 100;
    private static final String SOURCE_POOL = "jigsaw-pools/village/start.json";
    private static final String SOURCE_OBJECT = "objects/village/house.iob";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void exclusiveGraphOffersAnInPlaceClaim() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = inspect(root, IrisStructureAdoptionRequest.unowned("village"));

        assertEquals(IrisStructureAdoptionDisposition.IN_PLACE, plan.disposition());
        assertHas(plan, IrisStructureAdoptionDiagnostic.Code.IN_PLACE_AVAILABLE, "iris:village");
    }

    @Test
    public void activePlanLimitBlocksFurtherInspection() throws Exception {
        Path root = villagePack();
        IrisStructureAdoptionService service = service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, 1);

        IrisStructureAdoptionPlan first = service.inspect(IrisStructureAdoptionRequest.unowned("village"));
        IrisStructureAdoptionPlan second = service.inspect(IrisStructureAdoptionRequest.unowned("village"));

        assertTrue(first.canApply());
        assertBlockedBy(second, IrisStructureAdoptionDiagnostic.Code.PLAN_BLOCKED, "");
        assertEquals(List.of(first.planId()), service.activePlanIds());
    }

    @Test
    public void targetOutsideTheIrisNamespaceIsRefused() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = inspect(root,
                IrisStructureAdoptionRequest.cloneTo("village", new StructureKey("minecraft", "village")));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.TARGET_NAMESPACE_UNSUPPORTED, "minecraft:village");
    }

    @Test
    public void sourceClosureMayFillTheByteLimitExactly() throws Exception {
        Path root = villagePack();
        long closureBytes = closureBytes(root);

        IrisStructureAdoptionPlan atLimit = service(root, RESOURCES, closureBytes, STRUCTURES_SCANNED, ACTIVE_PLANS)
                .inspect(IrisStructureAdoptionRequest.unowned("village"));
        IrisStructureAdoptionPlan overLimit = service(root, RESOURCES, closureBytes - 1, STRUCTURES_SCANNED, ACTIVE_PLANS)
                .inspect(IrisStructureAdoptionRequest.unowned("village"));

        assertTrue(atLimit.summaryLines().toString(), atLimit.canApply());
        assertEquals(closureBytes, atLimit.totalSourceBytes());
        assertBlockedBy(overLimit, IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_LIMIT, null);
    }

    @Test
    public void sourceClosureWithTooManyResourcesIsALimitNotABrokenGraph() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = service(root, 2, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS)
                .inspect(IrisStructureAdoptionRequest.unowned("village"));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_LIMIT, "village");
        assertFalse(has(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_GRAPH_INVALID));
    }

    @Test
    public void symlinkedSourceResourceIsUnsafe() throws Exception {
        Path root = villagePack();
        Path outside = temporaryFolder.newFile("outside.iob").toPath();
        Files.delete(root.resolve(SOURCE_OBJECT));
        Files.createSymbolicLink(root.resolve(SOURCE_OBJECT), outside);

        IrisStructureAdoptionPlan plan = inspect(root, IrisStructureAdoptionRequest.unowned("village"));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_UNSAFE, SOURCE_OBJECT);
    }

    @Test
    public void ownedSourceIsRefusedForUnownedAdoption() throws Exception {
        Path root = villagePack();
        writeSourceManifest(root, "village", true);

        IrisStructureAdoptionPlan plan = inspect(root, IrisStructureAdoptionRequest.unowned("village"));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED, manifestPath("village"));
    }

    @Test
    public void managedManifestForAnotherStructureIsRefused() throws Exception {
        Path root = villagePack();
        writeGraph(root, "outpost", "outpost/start", "outpost/house", "outpost/house");
        writeSourceManifest(root, "outpost", true);
        Files.createDirectories(root.resolve(manifestPath("village")).getParent());
        Files.copy(root.resolve(manifestPath("outpost")), root.resolve(manifestPath("village")));

        IrisStructureAdoptionPlan plan = inspect(root, managed(IrisStructureAdoptionStrategy.AUTO));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED, manifestPath("village"));
        assertTrue(detail(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED).contains("does not identify"));
    }

    @Test
    public void managedSourceChangedSinceImportIsRefused() throws Exception {
        Path root = villagePack();
        writeSourceManifest(root, "village", true);
        write(root, SOURCE_POOL, "{\"pieces\":[{\"piece\":\"village/house\",\"weight\":4}]}");

        IrisStructureAdoptionPlan plan = inspect(root, managed(IrisStructureAdoptionStrategy.AUTO));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_CHANGED, manifestPath("village"));
    }

    @Test
    public void unreadableManagedManifestIsRefused() throws Exception {
        Path root = villagePack();
        write(root, manifestPath("village"), "not json");

        IrisStructureAdoptionPlan plan = inspect(root, managed(IrisStructureAdoptionStrategy.AUTO));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED, manifestPath("village"));
        assertTrue(detail(plan, IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED).startsWith("Cannot verify"));
    }

    @Test
    public void managedInputCannotBeAdoptedInPlace() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = inspect(root, managed(IrisStructureAdoptionStrategy.IN_PLACE));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.MANAGED_INPUT_REQUIRES_CLONE, "village");
    }

    @Test
    public void inPlaceAdoptionCannotRenameTheStructure() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = inspect(root, new IrisStructureAdoptionRequest("village",
                Optional.of(new StructureKey("iris", "renamed")), IrisStructureAdoptionStrategy.IN_PLACE,
                IrisStructureAdoptionInputKind.UNOWNED_IRIS));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.TARGET_REQUIRED_FOR_CLONE, "iris:renamed");
    }

    @Test
    public void autoAdoptionWithADifferentTargetClones() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = inspect(root, new IrisStructureAdoptionRequest("village",
                Optional.of(new StructureKey("iris", "renamed")), IrisStructureAdoptionStrategy.AUTO,
                IrisStructureAdoptionInputKind.UNOWNED_IRIS));

        assertEquals(IrisStructureAdoptionDisposition.CLONE_REQUIRED, plan.disposition());
        assertHas(plan, IrisStructureAdoptionDiagnostic.Code.CLONE_SELECTED, "iris:renamed");
    }

    @Test
    public void cloneCannotOverwriteItsOwnSource() throws Exception {
        Path root = villagePack();

        IrisStructureAdoptionPlan plan = inspect(root,
                IrisStructureAdoptionRequest.cloneTo("village", new StructureKey("iris", "village")));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.TARGET_REQUIRED_FOR_CLONE, "iris:village");
    }

    @Test
    public void explicitCloneTargetThatExistsIsRefused() throws Exception {
        Path root = villagePack();
        write(root, "structures/copy.json", "{}");

        IrisStructureAdoptionPlan plan = inspect(root,
                IrisStructureAdoptionRequest.cloneTo("village", new StructureKey("iris", "copy")));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.TARGET_RESOURCE_EXISTS, "structures/copy.json");
    }

    @Test
    public void automaticCloneTargetSkipsOccupiedNames() throws Exception {
        Path root = villagePack();
        write(root, "structures/village-studio.json", "{}");
        write(root, manifestPath("village-studio-2"), "{}");

        IrisStructureAdoptionPlan plan = inspect(root, managed(IrisStructureAdoptionStrategy.AUTO));

        assertEquals(new StructureKey("iris", "village-studio-3"), plan.targetStructure());
    }

    @Test
    public void sharedGraphBlocksAnExplicitInPlaceClaim() throws Exception {
        Path root = villagePack();
        write(root, "structures/outpost.json", "{\"startPool\":\"village/start\"}");

        IrisStructureAdoptionPlan plan = inspect(root, new IrisStructureAdoptionRequest("village", Optional.empty(),
                IrisStructureAdoptionStrategy.IN_PLACE, IrisStructureAdoptionInputKind.UNOWNED_IRIS));

        assertBlockedBy(plan, IrisStructureAdoptionDiagnostic.Code.SHARED_DEPENDENCY, SOURCE_POOL);
    }

    @Test
    public void poolFallbackIntoTheSourceGraphIsShared() throws Exception {
        Path root = villagePack();
        write(root, "jigsaw-pools/other.json", "{\"fallback\":\"village/start\",\"pieces\":[]}");

        assertSharedThroughAutoClone(root, SOURCE_POOL);
    }

    @Test
    public void connectorIntoTheSourceGraphIsShared() throws Exception {
        Path root = villagePack();
        write(root, "jigsaw-pieces/other.json",
                "{\"object\":\"other\",\"connectors\":[{\"pool\":\"village/start\"}]}");

        assertSharedThroughAutoClone(root, SOURCE_POOL);
    }

    @Test
    public void pieceUsingTheSourceObjectIsShared() throws Exception {
        Path root = villagePack();
        write(root, "jigsaw-pieces/other.json", "{\"object\":\"village/house\"}");

        assertSharedThroughAutoClone(root, SOURCE_OBJECT);
    }

    @Test
    public void structureLootSharedWithTheSourceGraphIsShared() throws Exception {
        Path root = villagePack();
        write(root, "structures/village.json", "{\"startPool\":\"village/start\",\"loot\":[\"chests/village\"]}");
        write(root, "loot/chests/village.json", "{}");
        write(root, "structures/outpost.json", "{\"loot\":[\"chests/village\"]}");

        assertSharedThroughAutoClone(root, "loot/chests/village.json");
    }

    @Test
    public void ownedStructureClaimingSourceResourcesIsShared() throws Exception {
        Path root = villagePack();
        writeGraph(root, "outpost", "outpost/start", "outpost/house", "outpost/house");
        writeSourceManifest(root, "outpost", false,
                Map.of(SOURCE_POOL, StructureHash.sha256(Files.readAllBytes(root.resolve(SOURCE_POOL)))));

        assertSharedThroughAutoClone(root, SOURCE_POOL);
    }

    @Test
    public void invalidOwnershipManifestLeavesExclusivityUnproven() throws Exception {
        Path root = villagePack();
        write(root, manifestPath("outpost"), "not json");

        assertUnprovenThroughAutoClone(root, manifestPath("outpost"));
    }

    @Test
    public void tooManyStructureRootsLeaveExclusivityUnproven() throws Exception {
        Path root = villagePack();
        write(root, "structures/outpost.json", "{}");

        IrisStructureAdoptionPlan plan = service(root, RESOURCES, TOTAL_BYTES, 1, ACTIVE_PLANS)
                .inspect(IrisStructureAdoptionRequest.unowned("village"));

        assertEquals(IrisStructureAdoptionDisposition.CLONE_REQUIRED, plan.disposition());
        assertHas(plan, IrisStructureAdoptionDiagnostic.Code.EXCLUSIVITY_UNPROVEN, "structures");
    }

    @Test
    public void symlinkInsideAScannedFolderLeavesExclusivityUnproven() throws Exception {
        Path root = villagePack();
        Files.createSymbolicLink(root.resolve("structures/linked.json"), root.resolve("structures/village.json"));

        assertUnprovenThroughAutoClone(root, "");
    }

    @Test
    public void malformedNeighbourGraphLeavesExclusivityUnproven() throws Exception {
        for (String[] neighbour : new String[][]{
                {"jigsaw-pools/other.json", "{}"},
                {"jigsaw-pools/other.json", "{\"fallback\":3,\"pieces\":[]}"},
                {"jigsaw-pieces/other.json", "{\"object\":\"other\",\"connectors\":[3]}"},
                {"structures/other.json", "{\"loot\":[3]}"}}) {
            Path root = villagePack();
            write(root, neighbour[0], neighbour[1]);

            assertUnprovenThroughAutoClone(root, "");
        }
    }

    @Test
    public void unrelatedNeighboursKeepTheGraphExclusive() throws Exception {
        Path root = villagePack();
        writeGraph(root, "outpost", "outpost/start", "outpost/house", "outpost/house");
        write(root, "jigsaw-pools/outpost/blank.json", "{\"fallback\":\"\",\"pieces\":[\"not-an-object\",{\"weight\":1}]}");
        write(root, "structures/readme.txt", "notes");

        IrisStructureAdoptionPlan plan = inspect(root, IrisStructureAdoptionRequest.unowned("village"));

        assertEquals(plan.summaryLines().toString(), IrisStructureAdoptionDisposition.IN_PLACE, plan.disposition());
    }

    @Test
    public void cloneRewritesEveryReferenceIntoTheTarget() throws Exception {
        Path root = villagePack();
        write(root, "structures/village.json", "{\"startPool\":\"village/start\",\"loot\":[\"chests/village\"]}");
        write(root, "loot/chests/village.json", "{}");
        write(root, SOURCE_POOL, "{\"fallback\":\"village/fallback\",\"pieces\":[{\"piece\":\"village/house\",\"weight\":3}]}");
        write(root, "jigsaw-pools/village/fallback.json", "{\"fallback\":\"\",\"pieces\":[]}");
        write(root, "jigsaw-pieces/village/house.json",
                "{\"object\":\"village/house\",\"connectors\":[{\"pool\":\"village/fallback\"}]}");
        IrisStructureAdoptionService service = service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS);
        IrisStructureAdoptionPlan plan = service.inspect(IrisStructureAdoptionRequest.cloneTo("village", new StructureKey("iris", "copy")));

        IrisStructureAdoptionResult result = service.apply(plan);

        assertEquals(result.diagnostics().toString(), IrisStructureAdoptionResult.Status.APPLIED, result.status());
        JsonObject structure = json(root, "structures/copy.json");
        assertClonedReference(root, "jigsaw-pools", structure.get("startPool").getAsString(), ".json");
        assertClonedReference(root, "loot", structure.getAsJsonArray("loot").get(0).getAsString(), ".json");
        JsonObject pool = json(root, "jigsaw-pools/" + structure.get("startPool").getAsString() + ".json");
        assertClonedReference(root, "jigsaw-pools", pool.get("fallback").getAsString(), ".json");
        String piecePath = pool.getAsJsonArray("pieces").get(0).getAsJsonObject().get("piece").getAsString();
        assertClonedReference(root, "jigsaw-pieces", piecePath, ".json");
        JsonObject piece = json(root, "jigsaw-pieces/" + piecePath + ".json");
        assertClonedReference(root, "objects", piece.get("object").getAsString(), ".iob");
        assertClonedReference(root, "jigsaw-pools",
                piece.getAsJsonArray("connectors").get(0).getAsJsonObject().get("pool").getAsString(), ".json");
        assertEquals("", json(root, "jigsaw-pools/" + pool.get("fallback").getAsString() + ".json").get("fallback").getAsString());
    }

    @Test
    public void cloneSourceChangedAfterInspectionIsStale() throws Exception {
        Path root = villagePack();
        IrisStructureAdoptionService service = service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS);
        IrisStructureAdoptionPlan plan = service.inspect(IrisStructureAdoptionRequest.cloneTo("village", new StructureKey("iris", "copy")));
        write(root, SOURCE_OBJECT, "changed");

        IrisStructureAdoptionResult result = service.apply(plan);

        assertEquals(IrisStructureAdoptionResult.Status.STALE, result.status());
        assertFalse(Files.exists(root.resolve("structures/copy.json")));
    }

    @Test
    public void planIsAppliedAtMostOnce() throws Exception {
        Path root = villagePack();
        IrisStructureAdoptionService service = service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS);
        IrisStructureAdoptionPlan plan = service.inspect(IrisStructureAdoptionRequest.unowned("village"));

        assertEquals(IrisStructureAdoptionResult.Status.APPLIED, service.apply(plan).status());
        assertEquals(IrisStructureAdoptionResult.Status.UNKNOWN_PLAN, service.apply(plan).status());
    }

    @Test
    public void tamperedPlanIsUnknown() throws Exception {
        Path root = villagePack();
        IrisStructureAdoptionService service = service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS);
        IrisStructureAdoptionPlan plan = service.inspect(IrisStructureAdoptionRequest.unowned("village"));
        IrisStructureAdoptionPlan tampered = new IrisStructureAdoptionPlan(plan.planId(), plan.createdAt(), plan.expiresAt(),
                plan.request(), plan.targetStructure(), plan.disposition(), plan.diagnostics(), plan.sourceResourceHashes(),
                plan.sourceToTargetPaths(), plan.readSet(), plan.totalSourceBytes(), plan.sourceClosureHash(),
                StructureHash.sha256("tampered".getBytes(StandardCharsets.UTF_8)));

        assertEquals(IrisStructureAdoptionResult.Status.UNKNOWN_PLAN, service.apply(tampered).status());
        assertFalse(Files.exists(root.resolve(manifestPath("village"))));
    }

    @Test
    public void blockedPlanIsReturnedWithItsDiagnostics() throws Exception {
        Path root = villagePack();
        IrisStructureAdoptionService service = service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS);
        IrisStructureAdoptionPlan plan = service.inspect(
                IrisStructureAdoptionRequest.cloneTo("village", new StructureKey("iris", "village")));

        IrisStructureAdoptionResult result = service.apply(plan);

        assertEquals(IrisStructureAdoptionResult.Status.BLOCKED, result.status());
        assertEquals(plan.diagnostics(), result.diagnostics());
    }

    @Test
    public void storedPlansAreListedInIdOrderAndExpire() throws Exception {
        Path root = villagePack();
        MovableClock clock = new MovableClock(Instant.parse("2026-08-09T12:00:00Z"));
        IrisStructureAdoptionService service = new IrisStructureAdoptionService(root, new IrisStructureAdoptionLimits(RESOURCES,
                1024 * 1024, 1024 * 1024, TOTAL_BYTES, STRUCTURES_SCANNED, 100, ACTIVE_PLANS, Duration.ofMinutes(1L)), clock);
        List<UUID> inspected = Stream.generate(() -> service.inspect(IrisStructureAdoptionRequest.unowned("village")).planId())
                .limit(6).toList();

        assertEquals(inspected.stream().sorted().toList(), service.activePlanIds());
        assertEquals(inspected.getFirst(), service.plan(inspected.getFirst()).orElseThrow().planId());
        clock.instant = clock.instant.plus(Duration.ofMinutes(2L));
        assertEquals(6, service.pruneExpiredPlans());
        assertEquals(0, service.pruneExpiredPlans());
        assertTrue(service.plan(inspected.getFirst()).isEmpty());
    }

    private static JsonObject json(Path root, String relativePath) throws IOException {
        return JsonParser.parseString(Files.readString(root.resolve(relativePath))).getAsJsonObject();
    }

    private static void assertClonedReference(Path root, String folder, String reference, String extension) {
        assertTrue(reference, reference.startsWith("copy/"));
        assertTrue(reference, Files.exists(root.resolve(folder + "/" + reference + extension)));
    }

    private static final class MovableClock extends Clock {
        private Instant instant;

        private MovableClock(Instant instant) {
            this.instant = instant;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private void assertSharedThroughAutoClone(Path root, String sharedResource) throws IOException {
        IrisStructureAdoptionPlan plan = inspect(root, IrisStructureAdoptionRequest.unowned("village"));

        assertEquals(plan.summaryLines().toString(), IrisStructureAdoptionDisposition.CLONE_REQUIRED, plan.disposition());
        assertHas(plan, IrisStructureAdoptionDiagnostic.Code.SHARED_DEPENDENCY, sharedResource);
    }

    private void assertUnprovenThroughAutoClone(Path root, String resource) throws IOException {
        IrisStructureAdoptionPlan plan = inspect(root, IrisStructureAdoptionRequest.unowned("village"));

        assertEquals(plan.summaryLines().toString(), IrisStructureAdoptionDisposition.CLONE_REQUIRED, plan.disposition());
        assertHas(plan, IrisStructureAdoptionDiagnostic.Code.EXCLUSIVITY_UNPROVEN, resource);
    }

    private static void assertBlockedBy(IrisStructureAdoptionPlan plan, IrisStructureAdoptionDiagnostic.Code code, String resource) {
        assertEquals(plan.summaryLines().toString(), IrisStructureAdoptionDisposition.BLOCKED, plan.disposition());
        assertFalse(plan.canApply());
        assertTrue(plan.summaryLines().toString(), plan.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code() == code
                && diagnostic.severity() == IrisStructureAdoptionDiagnostic.Severity.ERROR
                && (resource == null || diagnostic.resource().equals(resource))));
    }

    private static void assertHas(IrisStructureAdoptionPlan plan, IrisStructureAdoptionDiagnostic.Code code, String resource) {
        assertTrue(plan.summaryLines().toString(), plan.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.code() == code && diagnostic.resource().equals(resource)));
    }

    private static boolean has(IrisStructureAdoptionPlan plan, IrisStructureAdoptionDiagnostic.Code code) {
        return plan.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code() == code);
    }

    private static String detail(IrisStructureAdoptionPlan plan, IrisStructureAdoptionDiagnostic.Code code) {
        return plan.diagnostics().stream().filter(diagnostic -> diagnostic.code() == code).findFirst().orElseThrow().detail();
    }

    private static IrisStructureAdoptionRequest managed(IrisStructureAdoptionStrategy strategy) {
        return new IrisStructureAdoptionRequest("village", Optional.empty(), strategy,
                IrisStructureAdoptionInputKind.MANAGED_DATAPACK);
    }

    private IrisStructureAdoptionPlan inspect(Path root, IrisStructureAdoptionRequest request) {
        return service(root, RESOURCES, TOTAL_BYTES, STRUCTURES_SCANNED, ACTIVE_PLANS).inspect(request);
    }

    private static IrisStructureAdoptionService service(Path root, int maxResources, long maxTotalBytes,
                                                        int maxStructuresScanned, int maxActivePlans) {
        IrisStructureAdoptionLimits limits = new IrisStructureAdoptionLimits(maxResources, 1024 * 1024, 1024 * 1024,
                maxTotalBytes, maxStructuresScanned, 100, maxActivePlans, Duration.ofMinutes(15L));
        return new IrisStructureAdoptionService(root, limits, Clock.fixed(Instant.parse("2026-08-09T12:00:00Z"), ZoneOffset.UTC));
    }

    private Path villagePack() throws IOException {
        Path root = temporaryFolder.newFolder().toPath();
        writeGraph(root, "village", "village/start", "village/house", "village/house");
        return root;
    }

    private static long closureBytes(Path root) throws IOException {
        long total = 0L;
        for (String path : List.of("structures/village.json", SOURCE_POOL, "jigsaw-pieces/village/house.json", SOURCE_OBJECT)) {
            total += Files.size(root.resolve(path));
        }
        return total;
    }

    private static String manifestPath(String structure) {
        return StructureOwnershipManifest.relativePath(new StructureKey("iris", structure));
    }

    private static void writeGraph(Path root, String structure, String pool, String piece, String object) throws IOException {
        write(root, "structures/" + structure + ".json", "{\"startPool\":\"" + pool + "\"}");
        write(root, "jigsaw-pools/" + pool + ".json", "{\"pieces\":[{\"piece\":\"" + piece + "\",\"weight\":3}]}");
        write(root, "jigsaw-pieces/" + piece + ".json", "{\"object\":\"" + object + "\",\"connectors\":[]}");
        write(root, "objects/" + object + ".iob", "object-" + object);
    }

    private static void writeSourceManifest(Path root, String structure, boolean managed) throws IOException {
        TreeMap<String, String> hashes = new TreeMap<>();
        for (String path : List.of("structures/" + structure + ".json", "jigsaw-pools/" + structure + "/start.json")) {
            hashes.put(path, StructureHash.sha256(Files.readAllBytes(root.resolve(path))));
        }
        writeSourceManifest(root, structure, managed, hashes);
    }

    private static void writeSourceManifest(Path root, String structure, boolean managed, Map<String, String> hashes) throws IOException {
        TreeMap<String, String> mappings = new TreeMap<>();
        hashes.keySet().forEach(path -> mappings.put(path, path));
        StructureOwnershipManifest.Provenance provenance = managed
                ? new StructureOwnershipManifest.Provenance(
                StructureOwnershipManifest.Origin.MANAGED_DATAPACK,
                UUID.randomUUID().toString(),
                StructureHash.sha256("managed-plan".getBytes(StandardCharsets.UTF_8)),
                StructureHash.sha256("managed-source".getBytes(StandardCharsets.UTF_8)),
                1_754_740_800_000L,
                hashes,
                mappings,
                StructureOwnershipManifest.RollbackDisposition.NONE)
                : StructureOwnershipManifest.Provenance.created();
        StructureOwnershipManifest manifest = new StructureOwnershipManifest(
                StructureOwnershipManifest.CURRENT_SCHEMA_VERSION,
                new StructureKey("iris", structure),
                StructureSource.of(StructureSource.Kind.VANILLA, new StructureKey("minecraft", structure)),
                StructureBackend.IRIS_ASSEMBLY,
                List.of(StructureCapability.BLOCKS, StructureCapability.CONNECTORS),
                List.of(),
                Map.copyOf(hashes),
                provenance);
        Path manifestPath = root.resolve(StructureOwnershipManifest.relativePath(manifest.structure()));
        Files.createDirectories(manifestPath.getParent());
        Files.write(manifestPath, manifest.toJson());
    }

    private static void write(Path root, String relativePath, String content) throws IOException {
        Path target = root.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }
}
