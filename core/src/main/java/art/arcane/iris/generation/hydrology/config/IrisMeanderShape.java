package art.arcane.iris.generation.hydrology.config;

import art.arcane.volmlib.util.documentation.Description;

@Description("The curve a channel's bends follow.")
public enum IrisMeanderShape {
    @Description("A sum of three sine waves along the channel.")
    SINE,
    @Description("The curve real meanders follow: bends that lean downstream and fatten at their apex, each bend a little different from the last. Bends shrink on steep ground.")
    KINOSHITA,
    @Description("The same bends drawn along the whole river instead of one stretch at a time, on a smoothed valley line. Long, wide loops that run on past every side river, for rivers that should look drawn by hand.")
    WINDING
}
