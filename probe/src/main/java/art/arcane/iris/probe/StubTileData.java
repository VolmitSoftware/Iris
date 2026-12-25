package art.arcane.iris.probe;

import art.arcane.iris.generation.block.TileData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

public final class StubTileData extends TileData {
    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .setStrictness(Strictness.LENIENT)
            .setObjectToNumberStrategy(com.google.gson.ToNumberPolicy.LONG_OR_DOUBLE)
            .create();

    private final String blockKey;
    private final KMap<String, Object> tileProperties;
    private final byte[] binary;

    private StubTileData(String blockKey, KMap<String, Object> tileProperties, byte[] binary) {
        super();
        this.blockKey = normalizeBlockKey(blockKey);
        this.tileProperties = tileProperties.copy();
        this.binary = Arrays.copyOf(binary, binary.length);
    }

    public static StubTileData read(DataInputStream input) throws IOException {
        String blockKey = input.readUTF();
        if (!isResourceKey(blockKey)) {
            throw new IOException("Probe tile data has an invalid block key: " + blockKey);
        }
        KMap<String, Object> properties = properties(input.readUTF());
        if (properties == null) {
            throw new IOException("Probe tile data has invalid properties for " + blockKey);
        }
        return new StubTileData(blockKey, properties, encode(blockKey, properties));
    }

    static StubTileData fromProperties(NativeBlockState state, KMap<String, Object> properties) {
        if (state == null) {
            throw new IllegalArgumentException("Probe tile data requires a block state");
        }
        String blockKey = normalizeBlockKey(state.placementBaseState().key());
        KMap<String, Object> copied = properties == null ? new KMap<>() : properties.copy();
        return new StubTileData(blockKey, copied, encode(blockKey, copied));
    }

    private static byte[] encode(String blockKey, KMap<String, Object> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeUTF(blockKey);
            output.writeUTF(GSON.toJson(properties));
        } catch (IOException error) {
            throw new IllegalStateException("Failed to encode probe tile data for " + blockKey, error);
        }
        return bytes.toByteArray();
    }

    @SuppressWarnings("unchecked")
    private static KMap<String, Object> properties(String json) {
        return GSON.fromJson(json, KMap.class);
    }

    private static boolean isResourceKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        return key.matches("[a-z0-9_.-]+:[a-z0-9/._-]+");
    }

    private static String normalizeBlockKey(String blockKey) {
        int properties = blockKey.indexOf('[');
        return properties < 0 ? blockKey : blockKey.substring(0, properties);
    }

    String blockKey() {
        return blockKey;
    }

    @Override
    public String getMaterialKey() {
        return blockKey;
    }

    @Override
    public KMap<String, Object> getProperties() {
        return tileProperties;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof StubTileData other)) {
            return false;
        }
        return blockKey.equals(other.blockKey) && Arrays.equals(binary, other.binary);
    }

    @Override
    public int hashCode() {
        return 31 * blockKey.hashCode() + Arrays.hashCode(binary);
    }

    @Override
    public void toBinary(DataOutputStream output) throws IOException {
        output.write(binary);
    }

    @Override
    public TileData clone() {
        return new StubTileData(blockKey, tileProperties, binary);
    }

    @Override
    public String toString() {
        return blockKey + GSON.toJson(tileProperties);
    }
}
