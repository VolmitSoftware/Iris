package art.arcane.iris.command.specialhandlers;

import java.util.List;

public final class CaveTypeHandler extends OpenSuggestionHandler {
    @Override
    protected List<String> suggestions() {
        return List.of("auto", "biome", "feature", "design");
    }
}
