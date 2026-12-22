package art.arcane.iris.generation.subterrain;

import art.arcane.volmlib.util.documentation.Description;

@Description("Shape of the underground feature and its passages.")
public enum IrisSubterrainFamily {
    @Description("A long, dry, bending passage with tapered walls and stepped side shelves. Needs a length of at least 200.")
    TECTONIC_FAULT,
    @Description("A round chamber with a domed ceiling, a basin and a sloping dry bank. Holds water by default.")
    CENOTE,
    @Description("An arched tube with raised side walkways and two hornito shafts. Holds lava by default.")
    LAVA_TUBE,
    @Description("Stepped basins with curved rims in a vaulted chamber. Holds water by default.")
    TRAVERTINE_TERRACES,
    @Description("A room with the interior selected by layout. Holds water by default.")
    GALLERY
}
