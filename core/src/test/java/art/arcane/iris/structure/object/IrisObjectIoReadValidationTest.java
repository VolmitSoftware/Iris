package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.AxisAlignedBB;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.util.collection.KMap;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

public class IrisObjectIoReadValidationTest {
    private static final IrisBlockVector RETAINED_POSITION = new IrisBlockVector(3, 2, -1);
    private static final TypeToken<KMap<String, Object>> TILE_PROPERTIES = new TypeToken<>() { };

    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private TileData.TileReader previousReader;

    @Before
    public void bindStatesAndTiles() {
        when(platform.registries().blockOrNull(anyString(), eq(false)))
                .thenAnswer(invocation -> new KeyedBlockState(invocation.getArgument(0)));
        Gson gson = new Gson();
        previousReader = TileData.bindPlatformReader(input -> new TileData(input.readUTF(),
                gson.fromJson(input.readUTF(), TILE_PROPERTIES)));
    }

    @After
    public void restoreTileReader() {
        TileData.restorePlatformReader(previousReader);
    }

    @Test
    public void negativeCountsFailWithoutReplacingPriorObjectContents() throws IOException {
        assertRejected(emptyFixture(new Counts(0, -1, 0)));
        assertRejected(emptyFixture(new Counts(0, 0, -1)));
        assertRejected(emptyFixture(new Counts(-1, 0, 0)));
    }

    @Test
    public void invalidDimensionsFailWithoutReplacingPriorObjectContents() throws IOException {
        for (int offset : new int[]{0, 4, 8}) {
            for (int dimension : new int[]{0, -1}) {
                byte[] fixture = emptyFixture(new Counts(0, 0, 0));
                ByteBuffer.wrap(fixture).putInt(offset, dimension);
                assertRejected(fixture);
            }
        }
    }

    @Test
    public void everyTruncatedReadRetainsPriorContents() throws IOException {
        byte[] complete = fixture();
        for (int length = 0; length < complete.length; length++) {
            assertRejected(Arrays.copyOf(complete, length));
        }
    }

    @Test
    public void fileWithoutTheObjectHeaderIsRefused() throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            writeDimensions(output);
            output.writeInt(1);
            writePosition(output, 0);
            output.writeUTF("minecraft:stone");
        }
        File file = temporary.newFile("headerless.iob");
        Files.write(file.toPath(), encoded.toByteArray());
        IrisObject object = retainedObject();

        IOException refused = assertThrows(IOException.class, () -> IrisObjectIO.read(object, file));

        assertTrue(refused.getMessage(), refused.getMessage().contains("Invalid object header"));
        assertRetained(object);
    }

    @Test
    public void askedPositionsAreFilledOnlyWhereABlockStands() throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            writeDimensions(output);
            output.writeUTF("Iris V2 IOB;");
            output.writeShort(2);
            output.writeUTF("minecraft:stone_slab[type=top]");
            output.writeUTF("minecraft:cave_air");
            output.writeInt(3);
            for (int index = 0; index < 3; index++) {
                writePosition(output, index - 1);
                output.writeShort(index % 2);
            }
        }
        File file = temporary.newFile("asked.iob");
        Files.write(file.toPath(), encoded.toByteArray());
        IrisBlockVector filled = new IrisBlockVector(-1, 0, 0);
        IrisBlockVector air = new IrisBlockVector(0, 0, 0);
        IrisBlockVector absent = new IrisBlockVector(0, 1, 0);

        assertEquals(Set.of(filled), IrisObjectIO.readFilled(file, Set.of(filled, air, absent)));
        assertEquals(Set.of(), IrisObjectIO.readFilled(file, Set.of()));
    }

    @Test
    public void matchingAllRequestedBlocksDoesNotHideCorruptionLaterInTheFile() throws IOException {
        File file = temporary.newFile("bad-tail.iob");
        try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(file.toPath()))) {
            writeDimensions(output);
            output.writeUTF("Iris V2 IOB;");
            output.writeShort(1);
            output.writeUTF("minecraft:stone");
            output.writeInt(2);
            for (int index = 0; index < 2; index++) {
                writePosition(output, index);
                output.writeShort(index);
            }
        }
        assertThrows(IOException.class, () -> IrisObjectIO.readFilled(file, Set.of(new IrisBlockVector())));
        assertThrows(IOException.class, () -> IrisObjectIO.readFilled(file, Set.of()));
    }

    @Test
    public void malformedFileReportsPaletteFailure() throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            writeDimensions(output);
            output.writeUTF("Iris V2 IOB;");
            output.writeShort(0);
            output.writeInt(1);
            writePosition(output, 0);
            output.writeShort(0);
            output.writeInt(0);
        }
        File file = temporary.newFile("invalid-palette.iob");
        Files.write(file.toPath(), encoded.toByteArray());
        IrisObject object = retainedObject();

        try {
            IrisObjectIO.read(object, file);
            fail("expected invalid palette reference");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("palette index"));
        }

        assertRetained(object);
    }

    @Test
    public void successfulReadReplacesPriorContentsAndInvalidatesDerivedBounds() throws IOException {
        IrisObject object = retainedObject();
        AxisAlignedBB previousBounds = object.getAABB();
        CallerStream input = new CallerStream(fixture());

        IrisObjectIO.read(object, input);

        assertEquals(3, object.getW());
        assertEquals(3, object.getH());
        assertEquals(3, object.getD());
        assertEquals(2, object.getBlocks().size());
        assertEquals(1, object.getStates().size());
        assertFalse(object.getBlocks().containsKey(RETAINED_POSITION));
        assertFalse(object.isSmartBored());
        assertNotSame(previousBounds, object.getAABB());
        assertFalse(input.closed);
    }

    private static void assertRejected(byte[] fixture) throws IOException {
        IrisObject object = retainedObject();
        AxisAlignedBB bounds = object.getAABB();
        try {
            IrisObjectIO.read(object, new ByteArrayInputStream(fixture));
            fail("expected malformed object to fail");
        } catch (IOException expected) {
        }
        assertRetained(object);
        assertSame(bounds, object.getAABB());
    }

    private static IrisObject retainedObject() {
        IrisObject object = new IrisObject(7, 9, 11);
        object.getBlocks().put(RETAINED_POSITION, new KeyedBlockState("minecraft:chest"));
        KMap<String, Object> properties = new KMap<>();
        properties.put("payload", "previous");
        object.getStates().put(RETAINED_POSITION, new TileData("minecraft:chest", properties));
        object.setSmartBored(true);
        return object;
    }

    private static void assertRetained(IrisObject object) {
        assertEquals(7, object.getW());
        assertEquals(9, object.getH());
        assertEquals(11, object.getD());
        assertEquals(1, object.getBlocks().size());
        assertEquals("minecraft:chest", object.getBlocks().get(RETAINED_POSITION).key());
        assertEquals(1, object.getStates().size());
        assertEquals("previous", object.getStates().get(RETAINED_POSITION).getProperties().get("payload"));
        assertTrue(object.isSmartBored());
    }

    private static byte[] emptyFixture(Counts counts) throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            writeDimensions(output);
            output.writeUTF("Iris V2 IOB;");
            output.writeShort(counts.palette());
            output.writeInt(counts.blocks());
            output.writeInt(counts.tiles());
        }
        return encoded.toByteArray();
    }

    private static byte[] fixture() throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            writeDimensions(output);
            output.writeUTF("Iris V2 IOB;");
            output.writeShort(2);
            output.writeUTF("minecraft:chest");
            output.writeUTF("minecraft:stone");
            output.writeInt(2);
            for (int index = 0; index < 2; index++) {
                writePosition(output, index - 1);
                output.writeShort(index);
            }
            output.writeInt(1);
            writePosition(output, -1);
            output.writeUTF("minecraft:chest");
            output.writeUTF("{\"payload\":\"kept\"}");
        }
        return encoded.toByteArray();
    }

    private static void writeDimensions(DataOutputStream output) throws IOException {
        output.writeInt(3);
        output.writeInt(3);
        output.writeInt(3);
    }

    private static void writePosition(DataOutputStream output, int x) throws IOException {
        output.writeShort(x);
        output.writeShort(0);
        output.writeShort(0);
    }

    private record Counts(int palette, int blocks, int tiles) {
    }

    private static final class CallerStream extends ByteArrayInputStream {
        private boolean closed;

        private CallerStream(byte[] bytes) {
            super(bytes);
        }

        @Override
        public int available() {
            return 0;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
