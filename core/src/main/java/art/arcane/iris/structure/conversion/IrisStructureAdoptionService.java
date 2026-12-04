package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureTransactionWriter;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

public final class IrisStructureAdoptionService {
    private final IrisStructureAdoptionLimits limits;
    private final Clock clock;
    private final AdoptionInspector inspector;
    private final AdoptionApplier applier;
    private final ConcurrentMap<UUID, IrisStructureAdoptionPlan> plans = new ConcurrentHashMap<>();

    public IrisStructureAdoptionService(Path packRoot) {
        this(packRoot, IrisStructureAdoptionLimits.defaults(), Clock.systemUTC());
    }

    public IrisStructureAdoptionService(
            Path packRoot,
            IrisStructureAdoptionLimits limits,
            Clock clock
    ) {
        this(packRoot, limits, clock, StructureTransactionWriter::new);
    }

    IrisStructureAdoptionService(
            Path packRoot,
            IrisStructureAdoptionLimits limits,
            Clock clock,
            Function<Path, StructureTransactionWriter> writerFactory
    ) {
        Path root = AdoptionPackFiles.canonicalRoot(Objects.requireNonNull(packRoot, "packRoot"));
        this.limits = Objects.requireNonNull(limits, "limits");
        this.clock = Objects.requireNonNull(clock, "clock");
        AdoptionPackFiles files = new AdoptionPackFiles(root, this.limits);
        inspector = new AdoptionInspector(files, this.limits);
        applier = new AdoptionApplier(files, writerFactory.apply(root), this.clock);
    }

    public synchronized IrisStructureAdoptionPlan inspect(IrisStructureAdoptionRequest request) {
        Objects.requireNonNull(request, "request");
        pruneExpiredPlans();
        Instant createdAt = clock.instant();
        AdoptionPlanStamp stamp = new AdoptionPlanStamp(UUID.randomUUID(), createdAt, createdAt.plus(limits.planTtl()));
        AdoptionPlanDiagnostics diagnostics = new AdoptionPlanDiagnostics(limits.maxDiagnostics());
        boolean capacityAvailable = plans.size() < limits.maxActivePlans();
        if (!capacityAvailable) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.PLAN_BLOCKED,
                    "",
                    "The active adoption plan limit of " + limits.maxActivePlans() + " was reached",
                    "Apply or wait for an existing plan to expire.");
        }
        IrisStructureAdoptionPlan plan = inspector.inspect(stamp, request, diagnostics);
        if (capacityAvailable) {
            plans.put(plan.planId(), plan);
        }
        return plan;
    }

    public synchronized IrisStructureAdoptionResult apply(IrisStructureAdoptionPlan plan) {
        Objects.requireNonNull(plan, "plan");
        IrisStructureAdoptionPlan stored = plans.remove(plan.planId());
        if (stored == null || !stored.planHash().equals(plan.planHash())) {
            return AdoptionFailures.result(
                    IrisStructureAdoptionResult.Status.UNKNOWN_PLAN,
                    plan.planId(),
                    IrisStructureAdoptionDiagnostic.Code.PLAN_UNKNOWN,
                    "",
                    "The adoption plan is unknown or has already been consumed",
                    AdoptionFailures.RUN_INSPECT_AGAIN,
                    Optional.empty());
        }
        if (stored.expiredAt(clock.instant())) {
            return AdoptionFailures.result(
                    IrisStructureAdoptionResult.Status.EXPIRED,
                    stored.planId(),
                    IrisStructureAdoptionDiagnostic.Code.PLAN_EXPIRED,
                    "",
                    "The adoption plan expired at " + stored.expiresAt(),
                    AdoptionFailures.RUN_INSPECT_AGAIN,
                    Optional.empty());
        }
        if (!stored.canApply()) {
            return new IrisStructureAdoptionResult(
                    IrisStructureAdoptionResult.Status.BLOCKED,
                    stored.planId(),
                    stored.diagnostics(),
                    Optional.empty(),
                    Optional.empty());
        }
        return applier.apply(stored);
    }

    public synchronized Optional<IrisStructureAdoptionPlan> plan(UUID planId) {
        Objects.requireNonNull(planId, "planId");
        pruneExpiredPlans();
        return Optional.ofNullable(plans.get(planId));
    }

    public synchronized List<UUID> activePlanIds() {
        pruneExpiredPlans();
        ArrayList<UUID> ids = new ArrayList<>(plans.keySet());
        Collections.sort(ids);
        return List.copyOf(ids);
    }

    public synchronized int pruneExpiredPlans() {
        Instant now = clock.instant();
        int removed = 0;
        for (Map.Entry<UUID, IrisStructureAdoptionPlan> entry : plans.entrySet()) {
            if (entry.getValue().expiredAt(now) && plans.remove(entry.getKey(), entry.getValue())) {
                removed++;
            }
        }
        return removed;
    }
}
