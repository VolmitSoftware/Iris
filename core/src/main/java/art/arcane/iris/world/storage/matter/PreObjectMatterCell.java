package art.arcane.iris.world.storage.matter;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.volmlib.util.matter.MatterCavern;

public record PreObjectMatterCell(
        boolean blockCaptured,
        NativeBlockState block,
        boolean stringCaptured,
        String string,
        boolean cavernCaptured,
        MatterCavern cavern,
        boolean hydrologyCaptured,
        HydrologyCaveCell hydrology
) {
    private static final int BLOCK = 1;
    private static final int STRING = 1 << 1;
    private static final int CAVERN = 1 << 2;
    private static final int HYDROLOGY = 1 << 3;
    /** The cells whose captures all hold null, by what they captured. Index 0 is unused. */
    private static final PreObjectMatterCell[] NULL_CAPTURES = nullCaptures();

    public PreObjectMatterCell {
        if (!blockCaptured && block != null) {
            throw new IllegalArgumentException("An uncaptured block cannot have a value");
        }
        if (!stringCaptured && string != null) {
            throw new IllegalArgumentException("An uncaptured string cannot have a value");
        }
        if (!cavernCaptured && cavern != null) {
            throw new IllegalArgumentException("An uncaptured cavern cannot have a value");
        }
        if (!hydrologyCaptured && hydrology != null) {
            throw new IllegalArgumentException("An uncaptured hydrology cell cannot have a value");
        }
        if (!blockCaptured && !stringCaptured && !cavernCaptured && !hydrologyCaptured) {
            throw new IllegalArgumentException("A pre-object cell must capture at least one value");
        }
    }

    private static PreObjectMatterCell[] nullCaptures() {
        PreObjectMatterCell[] cells = new PreObjectMatterCell[1 << 4];
        for (int captures = 1; captures < cells.length; captures++) {
            cells[captures] = new PreObjectMatterCell((captures & BLOCK) != 0, null, (captures & STRING) != 0, null,
                    (captures & CAVERN) != 0, null, (captures & HYDROLOGY) != 0, null);
        }
        return cells;
    }

    /**
     * The shared cell when every capture holds null, otherwise a new cell that keeps the given references.
     */
    static PreObjectMatterCell of(boolean blockCaptured, NativeBlockState block, boolean stringCaptured, String string,
                                  boolean cavernCaptured, MatterCavern cavern, boolean hydrologyCaptured, HydrologyCaveCell hydrology) {
        if (block == null && string == null && cavern == null && hydrology == null) {
            int captures = (blockCaptured ? BLOCK : 0) | (stringCaptured ? STRING : 0)
                    | (cavernCaptured ? CAVERN : 0) | (hydrologyCaptured ? HYDROLOGY : 0);
            if (captures != 0) {
                return NULL_CAPTURES[captures];
            }
        }
        return new PreObjectMatterCell(blockCaptured, block, stringCaptured, string, cavernCaptured, cavern, hydrologyCaptured, hydrology);
    }

    public static PreObjectMatterCell block(NativeBlockState value) {
        return of(true, value, false, null, false, null, false, null);
    }

    public static PreObjectMatterCell string(String value) {
        return of(false, null, true, value, false, null, false, null);
    }

    public static PreObjectMatterCell cavern(MatterCavern value) {
        return of(false, null, false, null, true, value, false, null);
    }

    public PreObjectMatterCell captureBlock(NativeBlockState value) {
        if (blockCaptured) {
            return this;
        }
        return of(true, value, stringCaptured, string, cavernCaptured, cavern, hydrologyCaptured, hydrology);
    }

    public PreObjectMatterCell captureString(String value) {
        if (stringCaptured) {
            return this;
        }
        return of(blockCaptured, block, true, value, cavernCaptured, cavern, hydrologyCaptured, hydrology);
    }

    public PreObjectMatterCell captureCavern(MatterCavern value) {
        if (cavernCaptured) {
            return this;
        }
        return of(blockCaptured, block, stringCaptured, string, true, value, hydrologyCaptured, hydrology);
    }

    public static PreObjectMatterCell hydrology(HydrologyCaveCell value) {
        return of(false, null, false, null, false, null, true, value);
    }

    public PreObjectMatterCell captureHydrology(HydrologyCaveCell value) {
        return hydrologyCaptured ? this : of(blockCaptured, block,
                stringCaptured, string, cavernCaptured, cavern, true, value);
    }

    public boolean captures(Class<?> type) {
        if (type == HydrologyCaveCell.class) {
            return hydrologyCaptured;
        }
        if (type == NativeBlockState.class) {
            return blockCaptured;
        }
        if (type == String.class) {
            return stringCaptured;
        }
        if (type == MatterCavern.class) {
            return cavernCaptured;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public <T> T original(Class<T> type) {
        if (!captures(type)) {
            throw new IllegalArgumentException("Unsupported or uncaptured pre-object type " + type.getCanonicalName());
        }
        if (type == NativeBlockState.class) {
            return (T) block;
        }
        if (type == String.class) {
            return (T) string;
        }
        return type == HydrologyCaveCell.class ? (T) hydrology : (T) cavern;
    }
}
