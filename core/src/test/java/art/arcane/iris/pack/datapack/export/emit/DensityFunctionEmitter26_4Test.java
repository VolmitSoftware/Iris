package art.arcane.iris.pack.datapack.export.emit;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import art.arcane.iris.pack.datapack.export.lower.VanillaBounds;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DensityFunctionEmitter26_4Test {
    private static final String NAMESPACE = "iris_export";
    private static final Field NOISE_3D = new Field.Noise("iris_export:base", 0.25, 0.5, null, null, null);
    private static final String NOISE_3D_JSON = "{\"type\":\"minecraft:noise\",\"noise\":\"iris_export:base\",\"xz_scale\":0.25,\"y_scale\":0.5}";

    @Test
    public void forTargetSelectsThe26_4Emitter() {
        assertTrue(emitter() instanceof DensityFunctionEmitter26_4);
    }

    @Test
    public void gridEmitsUpscaleWithPerAxisLinearInterpolation() {
        JsonElement emitted = emit(new Field.Grid(NOISE_3D, 8, 4));
        assertEquals(JsonParser.parseString("{\"type\":\"minecraft:upscale\",\"input\":" + NOISE_3D_JSON + ","
                + "\"x\":{\"cell_size\":8,\"mode\":\"interpolate_linear\"},"
                + "\"y\":{\"cell_size\":4,\"mode\":\"interpolate_linear\"},"
                + "\"z\":{\"cell_size\":8,\"mode\":\"interpolate_linear\"}}"), emitted);
    }

    @Test
    public void nonGridNodesMatchThe26_3Output() {
        Field field = new Field.Clamp(new Field.Binary(Field.BinaryOp.ADD, NOISE_3D, new Field.Const(0.5)), -1.0, 1.0);
        DensityFunctionEmitter previous = DensityFunctionEmitter.forTarget(ExportCapabilities.forTarget(DataVersion.V26_3), NAMESPACE,
                VanillaBounds.of(NAMESPACE, List.of()));
        assertEquals(previous.emit(field, new FunctionTable(NAMESPACE)), emit(field));
    }

    private static DensityFunctionEmitter emitter() {
        return DensityFunctionEmitter.forTarget(ExportCapabilities.forTarget(DataVersion.V26_4), NAMESPACE, VanillaBounds.of(NAMESPACE, List.of()));
    }

    private static JsonElement emit(Field field) {
        return emitter().emit(field, new FunctionTable(NAMESPACE));
    }
}
