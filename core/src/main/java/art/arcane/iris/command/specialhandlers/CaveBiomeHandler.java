package art.arcane.iris.command.specialhandlers;

public final class CaveBiomeHandler extends ReachableBiomeHandler {
    @Override
    protected boolean underground() {
        return true;
    }
}
