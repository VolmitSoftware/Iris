package terrablender.worldgen;

import terrablender.api.Region;

/** Stand-in with the names that {@code LandPlacement} looks for. */
public interface IExtendedParameterList<T> {
    boolean isInitialized();

    int getTreeCount();

    Region getRegion(int uniqueness);
}
