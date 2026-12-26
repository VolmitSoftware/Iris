package art.arcane.iris.platform.land;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackStack;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.land.LandMissingException;
import art.arcane.iris.generation.land.LandSource;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.iris.studio.land.LandCapture;
import art.arcane.iris.studio.land.LandDimensions;
import art.arcane.iris.world.history.GenerationHistoryPaths;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The dimensions of the running server. A world keeps the files that it was made with, so a new version of a datapack does
 * not change its land. Biomes and what grows in them always are those of the server.
 */
public final class ServerLands implements LandSource {
    private static final String BIOMES = "worldgen/biome";
    private static final String FOLDER = "land";
    private static final String DATAPACK = "file/";
    /** A pack may write anything here, so nothing may lead out of the folder. */
    private static final Pattern DIMENSION = Pattern.compile("(?!.*\\.\\.)[a-z0-9_.-]+:[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*");

    /** The last copy of each dimension. Studio starts a new pack with every save, and reading the server again takes half a second. */
    private static final Map<String, Made> MADE = new ConcurrentHashMap<>();

    private final PlatformLand platform;
    private final Path copies;

    /** Both change when the server would give other files. They can be a whole world, so they are held weakly. */
    private record Made(WeakReference<Object> datapacks, WeakReference<Object> source, Path file) {
    }

    /** @param copies the folder that holds the files a world was made with */
    public ServerLands(PlatformLand platform, Path copies) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.copies = copies.toAbsolutePath().normalize();
    }

    public static ServerLands of(Engine engine) {
        PlatformLand platform = IrisPlatforms.get().land().orElseThrow(
                () -> new IllegalStateException("Iris cannot read the land of other dimensions on this Minecraft version."));
        return new ServerLands(platform, copies(engine));
    }

    /** Beside the pack of the same time, so old chunks keep the land of their time as they keep their pack. */
    static Path copies(Engine engine) {
        Path pack = engine.getData().getDataFolder().toPath().toAbsolutePath().normalize();
        return GenerationHistoryPaths.isEpochPack(pack) ? pack.resolveSibling(FOLDER)
                : engine.getWorld().worldFolder().toPath().resolve(GenerationHistoryPaths.IRIS_DIRECTORY_NAME).resolve(FOLDER);
    }

    @Override
    public DataFiles files(String dimension) {
        String id = DataFiles.fullId(dimension);
        if (!DIMENSION.matcher(id).matches()) {
            throw new LandMissingException(id, List.of());
        }
        LandCopy copy = new LandCopy(copies.resolve(id.replace(':', '/') + ".zip"));
        return new PackStack(List.of(copy.exists() ? kept(id, copy) : taken(id, copy)));
    }

    private PackFiles kept(String id, LandCopy copy) {
        SortedMap<String, String> biomes;
        PackFiles files;
        try {
            biomes = copy.biomes();
            files = copy.read();
        } catch (IOException | RuntimeException broken) {
            throw new IllegalStateException("The land of " + id + " that this world was made with cannot be read from " + copy.file()
                    + ": " + broken.getMessage() + ". Restore the file from a backup. If you delete it, new chunks get the land"
                    + " that the server has now.", broken);
        }
        List<String> gone = gone(biomes);
        if (!gone.isEmpty()) {
            throw new LandMissingException(id, gone);
        }
        return files;
    }

    private PackFiles taken(String id, LandCopy copy) {
        NativeLandDimension found = LandDimensions.find(platform, id).orElseThrow(() -> new LandMissingException(id, List.of()));
        Object datapacks = platform.game().datapacks();
        Made made = MADE.get(id);
        if (made != null && made.datapacks().get() == datapacks && made.source().get() == found.source()) {
            try {
                return copy.take(made.file());
            } catch (IOException deleted) {
                MADE.remove(id, made);
            }
        }
        LandCapture capture = LandCapture.of(platform, found);
        List<LandLoss> lost = capture.lostGround();
        if (!lost.isEmpty()) {
            throw new DatapackException("The land of " + id + " cannot be used. These parts of it exist only as program code: "
                    + lost.stream().map(ServerLands::describe).collect(Collectors.joining("; ")));
        }
        capture.doubts().forEach(doubt -> IrisLogging.warn(id + ": " + doubt));
        SortedMap<String, String> biomes = new TreeMap<>();
        capture.biomes().forEach(biome -> biomes.put(biome, platform.game().datapack(BIOMES, biome)));
        try {
            PackFiles files = copy.write(capture.files(), biomes, read -> check(id, read));
            MADE.put(id, new Made(new WeakReference<>(datapacks), new WeakReference<>(found.source()), copy.file()));
            return files;
        } catch (IOException unwritable) {
            throw new UncheckedIOException("The land of " + id + " cannot be saved in " + copy.file() + ": " + unwritable.getMessage(), unwritable);
        }
    }

    /** The world would refuse the same files at every start, even after their datapack is repaired. */
    private static void check(String id, PackFiles files) {
        try {
            PackStack stack = new PackStack(List.of(files));
            LandBiomes.of(LandDimension.load(stack, id, LandDimension.NORMAL, 0L), stack);
            stack.notes().forEach(note -> IrisLogging.warn(id + ": " + note));
        } catch (DatapackException unreadable) {
            throw new DatapackException("The land of " + id + " cannot be used. " + unreadable.getMessage(), unreadable);
        }
    }

    private List<String> gone(SortedMap<String, String> biomes) {
        Set<String> known = platform.game().keys(BIOMES);
        SortedMap<String, List<String>> gone = new TreeMap<>();
        for (Map.Entry<String, String> biome : biomes.entrySet()) {
            if (!known.contains(biome.getKey())) {
                gone.computeIfAbsent(pack(biome.getKey(), biome.getValue()), pack -> new ArrayList<>()).add(biome.getKey());
            }
        }
        return gone.entrySet().stream().map(pack -> describe(pack.getKey(), pack.getValue())).toList();
    }

    private static String describe(String pack, List<String> biomes) {
        String first = biomes.getFirst();
        return pack + (biomes.size() == 1 ? " (biome " + first + ")" : " (" + biomes.size() + " biomes, such as " + first + ")");
    }

    private static String pack(String biome, String pack) {
        return pack.isEmpty() ? biome.substring(0, biome.indexOf(':'))
                : pack.startsWith(DATAPACK) ? pack.substring(DATAPACK.length()) : pack;
    }

    private static String describe(LandLoss loss) {
        String owner = loss.owner().isEmpty() ? "" : " of " + loss.owner();
        String type = loss.type().isEmpty() ? "" : " (" + loss.type() + ")";
        return loss.part() + owner + type + (loss.reason().isEmpty() ? "" : ": " + loss.reason());
    }
}
