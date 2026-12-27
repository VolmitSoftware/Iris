package art.arcane.iris.structure.object;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.nativelib.terrain.NativeDragonGateway;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.stream.ProceduralStream;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Data
@NoArgsConstructor
@Accessors(chain = true)
@Description("One end gateway at a fixed world position. It opens when the dragon dies for the first time and leads to the outer End, like the gateways of Minecraft.")
public class IrisDragonGateway {
    /** The chunks that Folia runs together with the island of the dragon. The fight cannot open a gateway outside them. */
    public static final int MINIMUM_POSITION = -32 * 16;
    public static final int MAXIMUM_POSITION = 32 * 16 - 1;
    /** The frame reaches this far above and below the gateway, and one block to each side. */
    public static final int FRAME_REACH = 2;

    @Required
    @Description("Absolute world X, Y and Z of the gateway itself. X and Z must be between -512 and 511. When it opens, Minecraft builds the bedrock around it and clears the rest of the box that is 3 blocks wide and reaches from 2 below to 2 above it.")
    private IrisPosition position;
    @Required
    @Description("Absolute world X, Y and Z of the block a player's feet are in after coming back through the gateway. It must be outside the box of the gateway.")
    private IrisPosition returnPosition;
    @ArrayType(type = String.class)
    @RegistryListResource(IrisRegion.class)
    @Description("Region load keys. The gateway exists only when the region at its X and Z is one of these. Empty accepts every region.")
    private KList<String> regions = new KList<>();

    public void validate(int minY, int maxY) {
        IrisStaticObject.validatePosition("position", position, minY + FRAME_REACH, maxY - FRAME_REACH);
        IrisStaticObject.validatePosition("returnPosition", returnPosition, minY, maxY);
        IrisStaticObject.validateRegions(regions);
        if (Math.min(position.getX(), position.getZ()) < MINIMUM_POSITION || Math.max(position.getX(), position.getZ()) > MAXIMUM_POSITION) {
            throw new IllegalArgumentException("position.x and position.z must be between "
                    + MINIMUM_POSITION + " and " + MAXIMUM_POSITION + ".");
        }
        if (isInFrame(returnPosition.getX() - position.getX(), returnPosition.getY() - position.getY(), returnPosition.getZ() - position.getZ())) {
            throw new IllegalArgumentException("returnPosition must be outside the box of the gateway.");
        }
    }

    /** Whether the feet or the head of a player this far from the gateway would be in its frame. */
    public static boolean isInFrame(int x, int y, int z) {
        return Math.abs(x) <= 1 && Math.abs(z) <= 1 && y >= -FRAME_REACH - 1 && y <= FRAME_REACH;
    }

    /** The gateways of the dimension whose region is one of theirs. */
    public static List<NativeDragonGateway> resolve(IrisDimension dimension, ProceduralStream<IrisRegion> regions) {
        List<IrisDragonGateway> entries = Objects.requireNonNull(dimension.getDragonGateways(), "dragonGateways must be a list");
        List<NativeDragonGateway> resolved = new ArrayList<>(entries.size());
        for (int index = 0; index < entries.size(); index++) {
            IrisDragonGateway entry = entries.get(index);
            try {
                Objects.requireNonNull(entry, "entry must not be null");
                entry.validate(dimension.getMinHeight(), dimension.getMaxHeight());
                IrisPosition position = entry.getPosition();
                IrisPosition back = entry.getReturnPosition();
                if (IrisStaticObject.isInRegion(position, entry.getRegions(), regions)) {
                    resolved.add(new NativeDragonGateway(position.getX(), position.getY(), position.getZ(),
                            back.getX(), back.getY(), back.getZ()));
                }
            } catch (RuntimeException failure) {
                throw new IllegalArgumentException("Invalid dragonGateways[" + index + "] in dimension '"
                        + dimension.getLoadKey() + "': " + failure.getMessage(), failure);
            }
        }
        return List.copyOf(resolved);
    }
}
