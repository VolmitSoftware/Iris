package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisFluidProfile;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireDecorators;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireWrittenPalette;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.unwritten;

/** Private copies of the pack's fluid palettes, materials and decorators, checked as they are copied. */
final class HydrologyContent {
    private static final Gson PALETTE_JSON = new Gson();

    private HydrologyContent() {
    }

    static Map<String, IrisMaterialPalette> fluids(List<IrisFluidProfile> profiles) {
        Map<String, IrisMaterialPalette> compiled = new LinkedHashMap<>();
        for (int index = 0; index < profiles.size(); index++) {
            IrisFluidProfile profile = profiles.get(index);
            String field = "fluids[" + index + "]";
            if (compiled.containsKey(profile.getName())) {
                throw new IllegalArgumentException("Duplicate hydrology fluid profile '" + profile.getName() + "' in " + field + ".name");
            }
            compiled.put(profile.getName(), requirePalette(profile, field + ".palette"));
        }
        return Collections.unmodifiableMap(compiled);
    }

    static Map<String, String> seams(List<IrisFluidProfile> profiles) {
        Map<String, String> seams = new LinkedHashMap<>();
        for (IrisFluidProfile profile : profiles) {
            if (profile.getSeam() != null && !profile.getSeam().isBlank()) {
                seams.put(profile.getName(), profile.getSeam());
            }
        }
        return Collections.unmodifiableMap(seams);
    }

    static IrisMaterialPalette requirePalette(IrisFluidProfile profile, String field) {
        IrisMaterialPalette palette = profile.getPalette();
        if (palette == null || unwritten(palette)) {
            throw new IllegalArgumentException("Hydrology fluid profile '" + profile.getName() + "' has no blocks in " + field
                    + ": its \"palette\" list is missing, misspelt or empty; write it as a palette object such as"
                    + " {\"palette\": [{\"block\": \"minecraft:water\"}]}");
        }
        return copy(palette, IrisMaterialPalette.class);
    }

    static IrisHydrologyMaterials materials(IrisHydrologyMaterials config, String field) {
        if (config == null) {
            return null;
        }
        requireWrittenPalette(config.getBed(), field + ".bed");
        requireWrittenPalette(config.getShore(), field + ".shore");
        requireWrittenPalette(config.getBank(), field + ".bank");
        return copy(config, IrisHydrologyMaterials.class);
    }

    static List<IrisDecorator> decorators(List<IrisDecorator> configs, String field) {
        requireDecorators(configs, "Hydrology " + field);
        if (configs == null) {
            return List.of();
        }
        List<IrisDecorator> compiled = new ArrayList<>(configs.size());
        for (IrisDecorator decorator : configs) {
            compiled.add(copy(decorator, IrisDecorator.class));
        }
        return List.copyOf(compiled);
    }

    static <T> T copy(T value, Class<T> type) {
        return PALETTE_JSON.fromJson(PALETTE_JSON.toJson(value), type);
    }

    static String json(Object value) {
        return PALETTE_JSON.toJson(value);
    }
}
