package art.arcane.iris.structure.conversion;

import java.time.Instant;
import java.util.UUID;

/** The identity and lifetime of one adoption plan. */
record AdoptionPlanStamp(UUID planId, Instant createdAt, Instant expiresAt) {
}
