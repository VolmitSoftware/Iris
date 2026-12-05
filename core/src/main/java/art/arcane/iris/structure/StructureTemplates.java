package art.arcane.iris.structure;

/**
 * Where structure templates come from: the platform loads a template by its resource location and captures it as an
 * Iris object, names the game version the templates were read from, and reads structure keys the way its registry does.
 */
public interface StructureTemplates {
    boolean isTemplateKey(String templateLocation);

    TemplateLoad load(String templateLocation);

    String sourceVersion();

    /** The key in the platform's own "namespace:path" form, or null when the platform cannot read it as a key. */
    String registryKey(String keyString);

    /** The seed a village import draws its template picks from, so re-importing a structure picks the same templates. */
    int templatePickSeed(String structureKey);

    /** The outcome of loading one structure template and capturing it as an Iris object. */
    sealed interface TemplateLoad {
        record Captured(StructureImporter.CapturedStructure structure) implements TemplateLoad {
        }

        record Unregistered() implements TemplateLoad {
        }

        record LoadFailed(Exception failure) implements TemplateLoad {
        }

        record CaptureFailed(Exception failure) implements TemplateLoad {
        }
    }
}
