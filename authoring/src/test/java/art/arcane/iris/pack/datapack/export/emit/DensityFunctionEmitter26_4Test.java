package art.arcane.iris.pack.datapack.export.emit;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.Axis;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import art.arcane.iris.pack.datapack.export.lower.VanillaBounds;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    public void wideGridsNeverWriteACellTheGameRefuses() {
        for (int cell : List.of(65, 91, 128, 181, 720)) {
            FunctionTable table = new FunctionTable(NAMESPACE);
            Field code = new Field.Shared("lattice/" + cell, new Field.Grid(NOISE_3D, cell, 1));
            JsonElement emitted = emitter().emit(new Field.Grid(code, cell, 1), table);

            List<Integer> cells = new ArrayList<>(cellSizes(emitted));
            table.files().values().forEach(file -> cells.addAll(cellSizes(file)));
            assertFalse(cells.isEmpty());
            assertTrue(cell + " wrote " + cells, cells.stream().allMatch(size -> size >= 1 && size <= 64));
        }
    }

    @Test
    public void warpEmitsADomainWarp() {
        Field.Coord back = new Field.Coord(Axis.X, Field.Tiling.REPEAT, 0.0, 128.0, 0.0, -128.0);
        JsonElement emitted = emit(new Field.Warp(NOISE_3D, back, new Field.Const(0.0)));

        assertEquals(JsonParser.parseString("{\"type\":\"minecraft:domain_warp\",\"input\":" + NOISE_3D_JSON + ","
                + "\"offset_x\":{\"type\":\"minecraft:gradient\",\"axis\":\"x\",\"tiling\":\"repeat\",\"from_coordinate\":0,"
                + "\"to_coordinate\":128,\"from_value\":0.0,\"to_value\":-128.0},\"offset_z\":0.0}"), emitted);
    }

    @Test
    public void nonGridNodesMatchThe26_3Output() {
        Field field = new Field.Clamp(new Field.Binary(Field.BinaryOp.ADD, NOISE_3D, new Field.Const(0.5)), -1.0, 1.0);
        DensityFunctionEmitter previous = DensityFunctionEmitter.forTarget(ExportCapabilities.forTarget(DataVersion.V26_3), NAMESPACE,
                VanillaBounds.of(NAMESPACE, List.of()));
        assertEquals(previous.emit(field, new FunctionTable(NAMESPACE)), emit(field));
    }

    private static List<Integer> cellSizes(JsonElement element) {
        List<Integer> sizes = new ArrayList<>();
        if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(child -> sizes.addAll(cellSizes(child)));
        } else if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> member : element.getAsJsonObject().entrySet()) {
                if (member.getKey().equals("cell_size")) {
                    sizes.add(member.getValue().getAsInt());
                } else {
                    sizes.addAll(cellSizes(member.getValue()));
                }
            }
        }
        return sizes;
    }

    private static DensityFunctionEmitter emitter() {
        return DensityFunctionEmitter.forTarget(ExportCapabilities.forTarget(DataVersion.V26_4), NAMESPACE, VanillaBounds.of(NAMESPACE, List.of()));
    }

    private static JsonElement emit(Field field) {
        return emitter().emit(field, new FunctionTable(NAMESPACE));
    }
}
