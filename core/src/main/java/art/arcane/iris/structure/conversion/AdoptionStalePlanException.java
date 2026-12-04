package art.arcane.iris.structure.conversion;

import java.io.IOException;

/** A source resource no longer matches what the plan inspected. */
final class AdoptionStalePlanException extends IOException {
    private final String resource;

    AdoptionStalePlanException(String resource, String message) {
        super(message);
        this.resource = resource;
    }

    String resource() {
        return resource;
    }
}
