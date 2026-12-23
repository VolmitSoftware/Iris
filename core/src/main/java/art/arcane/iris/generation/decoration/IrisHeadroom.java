package art.arcane.iris.generation.decoration;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Limits cave placement by the open height between cave floor and ceiling at that spot, counted in blocks. Water and lava count as open, so a pool is measured from its bed.")
@Data
public class IrisHeadroom {
    public static final int MIN = 1;
    public static final int MAX = 256;

    @MinNumber(MIN)
    @MaxNumber(MAX)
    @Description("The lowest open height this can be placed in")
    private int min = MIN;

    @MinNumber(MIN)
    @MaxNumber(MAX)
    @Description("The highest open height this can be placed in. 256 means no upper limit.")
    private int max = MAX;

    public boolean isDefault() {
        return min <= MIN && max >= MAX;
    }

    public boolean allows(int height) {
        return height >= min && (max >= MAX || height <= max);
    }
}
