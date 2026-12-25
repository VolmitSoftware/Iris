package art.arcane.iris.pack.datapack.export.emit;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.lower.VanillaBounds;
import art.arcane.iris.pack.datapack.export.lower.WideGrids;
import com.google.gson.JsonObject;

final class DensityFunctionEmitter26_4 extends DensityFunctionEmitter26_3 {
    private static final String LINEAR = "interpolate_linear";

    DensityFunctionEmitter26_4(String namespace, VanillaBounds bounds) {
        super(namespace, DataVersion.V26_4, bounds);
    }

    @Override
    JsonObject grid(Field.Grid grid, FunctionTable table) {
        Field.Grid allowed = WideGrids.split(grid);
        JsonObject object = unary("upscale", "input", allowed.expr(), table);
        object.add("x", axis(allowed.cellXZ()));
        object.add("y", axis(allowed.cellY()));
        object.add("z", axis(allowed.cellXZ()));
        return object;
    }

    @Override
    JsonObject warp(Field.Warp warp, FunctionTable table) {
        JsonObject object = unary("domain_warp", "input", warp.expr(), table);
        object.add("offset_x", node(warp.offsetX(), table));
        object.add("offset_z", node(warp.offsetZ(), table));
        return object;
    }

    private static JsonObject axis(int cellSize) {
        JsonObject axis = new JsonObject();
        axis.addProperty("cell_size", cellSize);
        axis.addProperty("mode", LINEAR);
        return axis;
    }
}
