package art.arcane.iris.studio.editor;

import art.arcane.iris.generation.terrain.transform.TerrainTransformProvider;
import art.arcane.iris.generation.terrain.transform.TerrainTransformer;

import java.util.Map;

/** A terrain transform provider that the test classpath installs in two versions. */
public class RidgeTransform implements TerrainTransformProvider {
    @Override
    public String id() {
        return "test:ridge";
    }

    @Override
    public String version() {
        return "1";
    }

    @Override
    public TerrainTransformer create(Map<String, String> settings) {
        throw new UnsupportedOperationException("The catalog only lists providers");
    }

    public static final class Next extends RidgeTransform {
        @Override
        public String version() {
            return "2";
        }
    }
}
