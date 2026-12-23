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
@Description("The part of a cave wall a decorator grows on, measured in the open column beside the wall")
@Data
public class IrisWallBand {
    public static final int MAX_GAP = 256;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Where the band starts, from 0 at the cave floor to 1 at the ceiling")
    private double from = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Where the band ends, from 0 at the cave floor to 1 at the ceiling")
    private double to = 1;

    @MinNumber(0)
    @MaxNumber(MAX_GAP)
    @Description("How many blocks above the cave floor stay clear")
    private int floorGap = 0;

    @MinNumber(0)
    @MaxNumber(MAX_GAP)
    @Description("How many blocks below the cave ceiling stay clear")
    private int ceilingGap = 0;

    /**
     * @param above  open blocks between this one and the cave floor
     * @param height the open height of the column
     */
    public boolean allows(int above, int height) {
        if (above < floorGap || height - 1 - above < ceilingGap) {
            return false;
        }
        double middle = (above + 0.5D) / height;
        return middle >= from && middle <= to;
    }
}
