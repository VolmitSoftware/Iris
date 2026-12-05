package art.arcane.iris.localization;

/** How a progress lane looks: a running task pulses, a finished one shows how it ended. */
public enum ProgressLaneStyle {
    PULSING,
    STEADY,
    SUCCESS,
    WARNING,
    FAILURE
}
