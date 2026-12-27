package art.arcane.iris.world.storage.matter;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.data.palette.Palette;
import art.arcane.volmlib.util.matter.Sliced;
import art.arcane.volmlib.util.matter.slices.RawMatter;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

@Sliced
public final class HydrologyCaveMatter extends RawMatter<HydrologyCaveCell> {
    public HydrologyCaveMatter() {
        this(1, 1, 1);
    }

    public HydrologyCaveMatter(int width, int height, int depth) {
        super(width, height, depth, HydrologyCaveCell.class);
    }

    @Override
    public Palette<HydrologyCaveCell> getGlobalPalette() {
        return null;
    }

    @Override
    public void writeNode(HydrologyCaveCell hydrology, DataOutputStream output) throws IOException {
        output.writeByte(actionCode(hydrology.action()));
        output.writeUTF(hydrology.fluidProfileKey());
        output.writeUTF(hydrology.block() == null ? hydrology.biome() : hydrology.block().key());
    }

    @Override
    public HydrologyCaveCell readNode(DataInputStream input) throws IOException {
        HydrologyCaveAction action = actionFromCode(input.readUnsignedByte());
        String fluidProfileKey = input.readUTF();
        String detail = input.readUTF();
        return action.placesBlock() ? blockCell(action, fluidProfileKey, detail) : new HydrologyCaveCell(action, fluidProfileKey).in(detail);
    }

    private static HydrologyCaveCell blockCell(HydrologyCaveAction action, String fluidProfileKey, String block) {
        NativeBlockState state = IrisPlatforms.get().registries().decodeBlockState(block);
        if (state != null && !state.isAir()) {
            return new HydrologyCaveCell(action, fluidProfileKey, state);
        }
        return new HydrologyCaveCell(switch (action) {
            case POOL_CRUST -> HydrologyCaveAction.POOL_SOURCE;
            case CREVASSE_LID -> HydrologyCaveAction.CREVASSE_AIR;
            default -> HydrologyCaveAction.SEAL_GUARD;
        }, fluidProfileKey);
    }

    private int actionCode(HydrologyCaveAction action) {
        return switch (action) {
            case WET_SOURCE -> 1;
            case DRY_AIR -> 3;
            case SEAL_GUARD -> 4;
            case POOL_SOURCE -> 5;
            case SPRING_SOURCE -> 6;
            case POOL_LINING -> 7;
            case POOL_CRUST -> 8;
            case POOL_AIR -> 9;
            case POOL_RIM -> 10;
            case CREVASSE_SOURCE -> 11;
            case CREVASSE_LID -> 12;
            case CREVASSE_AIR -> 13;
            case CREVASSE_BLOCK -> 14;
            case POOL_FALL -> 15;
            case POOL_LIP -> 16;
        };
    }

    private HydrologyCaveAction actionFromCode(int code) throws IOException {
        return switch (code) {
            case 1, 2 -> HydrologyCaveAction.WET_SOURCE;
            case 3 -> HydrologyCaveAction.DRY_AIR;
            case 4 -> HydrologyCaveAction.SEAL_GUARD;
            case 5 -> HydrologyCaveAction.POOL_SOURCE;
            case 6 -> HydrologyCaveAction.SPRING_SOURCE;
            case 7 -> HydrologyCaveAction.POOL_LINING;
            case 8 -> HydrologyCaveAction.POOL_CRUST;
            case 9 -> HydrologyCaveAction.POOL_AIR;
            case 10 -> HydrologyCaveAction.POOL_RIM;
            case 11 -> HydrologyCaveAction.CREVASSE_SOURCE;
            case 12 -> HydrologyCaveAction.CREVASSE_LID;
            case 13 -> HydrologyCaveAction.CREVASSE_AIR;
            case 14 -> HydrologyCaveAction.CREVASSE_BLOCK;
            case 15 -> HydrologyCaveAction.POOL_FALL;
            case 16 -> HydrologyCaveAction.POOL_LIP;
            default -> throw new IOException("Unknown hydrology cave action code " + code);
        };
    }
}
