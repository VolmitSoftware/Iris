package art.arcane.iris.pack.datapack.export.emit;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.lower.VanillaBounds;
import com.google.gson.JsonObject;

final class DensityFunctionEmitter26_4 extends DensityFunctionEmitter26_3 {
    private static final String LINEAR = "interpolate_linear";

    DensityFunctionEmitter26_4(String namespace, VanillaBounds bounds) {
        super(namespace, DataVersion.V26_4, bounds);
    }

    @Override
    JsonObject grid(Field.Grid grid, FunctionTable table) {
        JsonObject object = unary("upscale", "input", grid.expr(), table);
        object.add("x", axis(grid.cellXZ()));
        object.add("y", axis(grid.cellY()));
        object.add("z", axis(grid.cellXZ()));
        return object;
    }

    private static JsonObject axis(int cellSize) {
        JsonObject axis = new JsonObject();
        axis.addProperty("cell_size", cellSize);
        axis.addProperty("mode", LINEAR);
        return axis;
    }
}
