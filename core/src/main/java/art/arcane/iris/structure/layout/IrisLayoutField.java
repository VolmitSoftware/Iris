package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.HashMap;
import java.util.List;

@Data
@Accessors(chain = true)
@Description("A number shared by the procedural objects at a site. Use the same noise and seed across structures for a continuous map.")
public class IrisLayoutField {
    @FreeText
    @Required
    @Description("A param of the procedural objects to set. Plot width, depth and cave room are reserved.")
    private String name = "";

    @Description("Noise sampled at the site center in world coordinates. Without a noise every site takes the low value.")
    private IrisGeneratorStyle noise;

    @MinNumber(Integer.MIN_VALUE)
    @MaxNumber(Integer.MAX_VALUE)
    @Description("A common seed for this map across all sites.")
    private int seed = 0;

    @MinNumber(Integer.MIN_VALUE)
    @MaxNumber(Integer.MAX_VALUE)
    @Description("The value where noise is zero, or the constant when there is no noise.")
    private double low = 0;

    @MinNumber(Integer.MIN_VALUE)
    @MaxNumber(Integer.MAX_VALUE)
    @Description("The value where noise is one.")
    private double high = 1;

    static ProceduralInputs apply(List<IrisLayoutField> fields, ProceduralInputs style, IrisData data, int x, int z) {
        if (fields == null || fields.isEmpty()) return style;
        var values = new HashMap<>(style.params());
        for (IrisLayoutField field : fields) {
            if (field == null || field.name == null || field.name.isBlank() || field.name.equals(ProceduralInputs.WIDTH)
                    || field.name.equals(ProceduralInputs.DEPTH) || field.name.equals(ProceduralInputs.ROOM)) {
                throw new IllegalArgumentException("Missing or reserved layout field name");
            }
            double v = field.low;
            if (field.noise != null) {
                double sample = field.noise.create(field.seed, PackRuntime.forPack(data)).noise(x, z);
                v += (field.high - field.low) * Math.clamp(sample, 0, 1);
            }
            if (!Double.isFinite(v)) throw new IllegalArgumentException("Invalid layout field " + field.name);
            values.put(field.name, v);
        }
        return new ProceduralInputs(values, style.theme(), style.decay());
    }
}
