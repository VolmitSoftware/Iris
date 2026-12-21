package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.locator.CaveCatalog;

import java.util.Collection;
import java.util.List;

public final class CaveDesignHandler extends OpenSuggestionHandler {
    @Override
    protected Collection<String> suggestions() {
        var active = engine();
        return active == null ? List.of() : CaveCatalog.designs(active).keySet();
    }
}
