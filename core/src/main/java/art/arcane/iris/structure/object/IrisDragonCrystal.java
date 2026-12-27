package art.arcane.iris.structure.object;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.nativelib.terrain.NativeDragonCrystal;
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
@Description("One end crystal at a fixed world position. It heals the dragon while the dragon is near.")
public class IrisDragonCrystal {
    /** The game keeps nine chunks around the one at 0, 0 loaded for the fight, and no others. */
    public static final int MINIMUM_FIGHT_POSITION = -9 * 16;
    public static final int MAXIMUM_FIGHT_POSITION = 9 * 16 + 15;

    @Required
    @Description("Absolute world X, Y and Z of the block the crystal stands in. No blocks are placed: the pack's objects hold the bedrock below it and the fire around it.")
    private IrisPosition position;
    @ArrayType(type = String.class)
    @RegistryListResource(IrisRegion.class)
    @Description("Region load keys. The crystal exists only when the region at its X and Z is one of these. Empty accepts every region.")
    private KList<String> regions = new KList<>();
    @Description("Count the crystal in the dragon fight and bring it back when players summon the dragon again. X and Z of such a crystal must be between -144 and 159. When false, the crystal heals the dragon until it is destroyed.")
    private boolean fight = true;

    public void validate(int minY, int maxY) {
        IrisStaticObject.validatePosition("position", position, minY, maxY);
        IrisStaticObject.validateRegions(regions);
        if (fight && (Math.min(position.getX(), position.getZ()) < MINIMUM_FIGHT_POSITION
                || Math.max(position.getX(), position.getZ()) > MAXIMUM_FIGHT_POSITION)) {
            throw new IllegalArgumentException("position.x and position.z of a crystal of the fight must be between "
                    + MINIMUM_FIGHT_POSITION + " and " + MAXIMUM_FIGHT_POSITION + ".");
        }
    }

    /** The crystals of the dimension whose region is one of theirs. */
    public static List<NativeDragonCrystal> resolve(IrisDimension dimension, ProceduralStream<IrisRegion> regions) {
        List<IrisDragonCrystal> entries = Objects.requireNonNull(dimension.getDragonCrystals(), "dragonCrystals must be a list");
        List<NativeDragonCrystal> resolved = new ArrayList<>(entries.size());
        for (int index = 0; index < entries.size(); index++) {
            IrisDragonCrystal entry = entries.get(index);
            try {
                Objects.requireNonNull(entry, "entry must not be null");
                entry.validate(dimension.getMinHeight(), dimension.getMaxHeight());
                IrisPosition position = entry.getPosition();
                if (IrisStaticObject.isInRegion(position, entry.getRegions(), regions)) {
                    resolved.add(new NativeDragonCrystal(position.getX(), position.getY(), position.getZ(), entry.isFight()));
                }
            } catch (RuntimeException failure) {
                throw new IllegalArgumentException("Invalid dragonCrystals[" + index + "] in dimension '"
                        + dimension.getLoadKey() + "': " + failure.getMessage(), failure);
            }
        }
        return List.copyOf(resolved);
    }
}
