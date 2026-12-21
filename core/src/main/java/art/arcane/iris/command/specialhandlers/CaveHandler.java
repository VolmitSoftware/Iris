package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.locator.CaveTargets;

import java.util.Collection;
import java.util.List;

public final class CaveHandler extends OpenSuggestionHandler {
    @Override
    protected Collection<String> suggestions() {
        var active = engine();
        return active == null ? List.of() : CaveTargets.from(active).suggestions();
    }
}
