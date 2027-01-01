package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.subterrain.IrisSubterrainFamily;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;

public final class SubterrainFeatureHandler extends OpenSuggestionHandler {
    @Override
    protected Collection<String> suggestions() {
        var options = new LinkedHashSet<>(Arrays.stream(IrisSubterrainFamily.values())
                .map(family -> family.name().toLowerCase(Locale.ROOT))
                .toList());
        var active = engine();
        if (active != null && active.getDimension().getSubterrainFeatures() != null) {
            for (var feature : active.getDimension().getSubterrainFeatures()) {
                if (feature != null && feature.getId() != null && !feature.getId().isBlank()) {
                    options.add(feature.getId());
                }
            }
        }
        return options;
    }
}
