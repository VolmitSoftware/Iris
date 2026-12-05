package art.arcane.iris.world;

public enum DatapackPreparation {
    INSTALL_IF_CHANGED(false, false),
    REUSE_LOADED_RUNTIME_IF_READY(true, false),
    FORCE_REUSE_LOADED_RUNTIME(true, true);

    private final boolean reusesLoadedRuntime;
    private final boolean forcesLoadedRuntime;

    DatapackPreparation(boolean reusesLoadedRuntime, boolean forcesLoadedRuntime) {
        this.reusesLoadedRuntime = reusesLoadedRuntime;
        this.forcesLoadedRuntime = forcesLoadedRuntime;
    }

    boolean requiresInstall(boolean runtimeReady) {
        return !forcesLoadedRuntime && (!reusesLoadedRuntime || !runtimeReady);
    }

    public boolean forcesLoadedRuntime() {
        return forcesLoadedRuntime;
    }
}
