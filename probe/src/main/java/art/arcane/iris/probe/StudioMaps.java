/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe;

import art.arcane.iris.generation.mantle.CaveSample;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.probe.browser.Grid;
import art.arcane.iris.probe.browser.PackProblem;
import art.arcane.iris.probe.browser.PreviewNoise;
import art.arcane.iris.probe.browser.PreviewOres;
import art.arcane.iris.probe.browser.PreviewPack;
import art.arcane.iris.probe.browser.PreviewWorld;
import art.arcane.iris.probe.browser.Target;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.DoubleBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Maps and noise from pack files that Iris Studio sends as text, without a world. The browser gets the same answers
 * from the same classes. A request is {@code int pack, byte operation, body}, its answer {@code int pack, byte status,
 * body}: status 0, or 1 with file, JSON path and message of what is wrong. Numbers are little endian, a string is the
 * count of its UTF-8 bytes and those, a list the count of its entries and those. A pack answers in order.
 * <pre>
 * 1 styles                                         list of names
 * 2 files       list of path and text, list of paths to remove
 * 3 open        handle, byte kind, byte content, string, long seed      byte volume
 * 4 fill        handle, grid, byte cut, double y                        floats
 * 5 world       handle, string dimension, long seed                     revision, bottom, top, fluid, bend step, regions, biomes, colors, missing
 * 6 fill world  handle, bits of {@link Target}, grid                    the arrays in the order of the bits
 * 7 close       handle
 * 8 check       string path
 * 9 forget
 * 10 read       handle, list of double x, z, y                         a float for each
 * 11 chests     string table, int from, to, list of slot sizes         entry and amount of 27 slots, chests with each entry
 * 12 cave       handle, string content, key, dimension, long seed, offset, int ground      long seed, byte density, biomes
 * 13 fill cave  handle, box, byte density                              a byte for each block, then a float for each
 * 14 ground     handle, int x, z                                     fluid and blocks of borrowed land, list of names
 * 15 solids     handle, int x, z, width, depth                       ints as {@link PreviewWorld#solids} has them
 * 16 ores       handle, string content, long seed
 * 17 read ores  handle, list of int x, z, height                     an int for each
 * grid          double x, z, step, int column, row, width, from, to
 * box           int x, y, z, width, height, depth, step
 * </pre>
 */
final class StudioMaps {
    private static final byte STYLES = 1;
    private static final byte FILES = 2;
    private static final byte OPEN = 3;
    private static final byte FILL = 4;
    private static final byte WORLD = 5;
    private static final byte FILL_WORLD = 6;
    private static final byte CLOSE = 7;
    private static final byte CHECK = 8;
    private static final byte FORGET = 9;
    private static final byte READ = 10;
    private static final byte CHESTS = 11;
    private static final byte CAVE = 12;
    private static final byte FILL_CAVE = 13;
    private static final byte GROUND = 14;
    private static final byte SOLIDS = 15;
    private static final byte ORES = 16;
    private static final byte READ_ORES = 17;
    // Rows this close share the biomes around them.
    private static final int ROWS_TOGETHER = 4;
    private static final int PLACES_TOGETHER = 512;

    private final Consumer<byte[]> out;
    private final Map<Integer, Pack> packs = new HashMap<>();

    /** @param out takes the answers from several threads */
    StudioMaps(Consumer<byte[]> out) {
        this.out = out;
    }

    static StudioMaps lines(Consumer<String> out) {
        return new StudioMaps(answer -> out.accept("STUDIO_MAPS " + Base64.getEncoder().encodeToString(answer)));
    }

    void accept(byte[] request) {
        ByteBuffer in = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN);
        int number = in.getInt();
        byte operation = in.get();
        Pack pack = packs.computeIfAbsent(number, Pack::new);
        pack.thread.execute(() -> out.accept(pack.answer(operation, in)));
        if (operation == FORGET) {
            packs.remove(number);
            pack.thread.shutdown();
        }
    }

    private static final class Pack {
        private final int number;
        private final ExecutorService thread;
        private final PreviewPack files = new PreviewPack();
        private final Map<Integer, PreviewNoise> noises = new HashMap<>();
        private final Map<Integer, PreviewWorld> worlds = new HashMap<>();
        private final Map<Integer, CaveSample> caves = new HashMap<>();
        private final Map<Integer, PreviewOres> ores = new HashMap<>();

        private Pack(int number) {
            this.number = number;
            thread = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Iris Studio maps " + number).daemon().factory());
        }

        private byte[] answer(byte operation, ByteBuffer in) {
            byte[][] body = new byte[1][];
            String[] problem;
            try {
                problem = PackProblem.in(() -> body[0] = body(operation, in));
            } catch (Error failure) {
                StudioServer.endWithoutMemory(failure);
                failure.printStackTrace();
                problem = PackProblem.unexpected(failure.toString());
            }
            byte[] content = problem == null ? body[0] : written(strings(List.of(problem), false));
            return ByteBuffer.allocate(Integer.BYTES + 1 + content.length).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(number).put((byte) (problem == null ? 0 : 1)).put(content).array();
        }

        private byte[] body(byte operation, ByteBuffer in) {
            switch (operation) {
                case STYLES -> {
                    return written(strings(Stream.of(NoiseStyle.values()).map(NoiseStyle::name).toList(), true));
                }
                case FILES -> {
                    for (int count = in.getInt(); count > 0; count--) {
                        files.put(string(in), string(in));
                    }
                    for (int count = in.getInt(); count > 0; count--) {
                        files.remove(string(in));
                    }
                }
                case OPEN -> {
                    return open(in);
                }
                case FILL -> {
                    return fill(in);
                }
                case WORLD -> {
                    return world(in);
                }
                case FILL_WORLD -> {
                    return fillWorld(in);
                }
                case CLOSE -> close(in.getInt());
                case CHECK -> files.check(string(in));
                case FORGET -> {
                }
                case READ -> {
                    return read(in);
                }
                case CHESTS -> {
                    return chests(in);
                }
                case CAVE -> {
                    return cave(in);
                }
                case FILL_CAVE -> {
                    return fillCave(in);
                }
                case GROUND -> {
                    return written(strings(opened(worlds, in.getInt()).ground(in.getInt(), in.getInt()), true));
                }
                case SOLIDS -> {
                    return solids(in);
                }
                case ORES -> {
                    int handle = in.getInt();
                    close(handle);
                    ores.put(handle, files.ores(string(in), in.getLong()));
                }
                case READ_ORES -> {
                    return readOres(in);
                }
                default -> throw new IllegalArgumentException("Unknown operation " + operation);
            }
            return new byte[0];
        }

        private void close(int handle) {
            noises.remove(handle);
            worlds.remove(handle);
            caves.remove(handle);
            ores.remove(handle);
        }

        private byte[] open(ByteBuffer in) {
            int handle = in.getInt();
            close(handle);
            PreviewPack.Kind kind = PreviewPack.Kind.values()[in.get()];
            boolean content = in.get() != 0;
            PreviewNoise noise = files.open(kind, string(in), content, in.getLong());
            noises.put(handle, noise);
            return new byte[]{(byte) (noise.isVolume() ? 1 : 0)};
        }

        private byte[] fill(ByteBuffer in) {
            PreviewNoise noise = opened(noises, in.getInt());
            Rows rows = Rows.read(in);
            boolean cut = in.get() != 0;
            double y = in.getDouble();
            if (cut && !noise.isVolume()) {
                throw new IllegalArgumentException("Only a style or an expression has a y");
            }
            ByteBuffer values = ByteBuffer.allocate(rows.cells(Float.BYTES)).order(ByteOrder.LITTLE_ENDIAN);
            PreviewNoise.Row write = (row, cells) -> rows.floats(values, 0, row, cells);
            together(rows.from, rows.to, ROWS_TOGETHER, (from, to) -> {
                if (cut) {
                    noise.fillAt(y, rows.grid, from, to, write);
                } else {
                    noise.fill(rows.grid, from, to, write);
                }
            });
            return values.array();
        }

        private byte[] read(ByteBuffer in) {
            PreviewNoise noise = opened(noises, in.getInt());
            int count = in.getInt();
            DoubleBuffer places = in.slice().order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer();
            ByteBuffer values = ByteBuffer.allocate(Math.multiplyExact(count, Float.BYTES)).order(ByteOrder.LITTLE_ENDIAN);
            together(0, count, PLACES_TOGETHER, (from, to) -> {
                double[] asked = new double[(to - from) * PreviewNoise.PLACE];
                places.get(from * PreviewNoise.PLACE, asked);
                double[] read = noise.read(asked);
                for (int index = 0; index < read.length; index++) {
                    values.putFloat((from + index) * Float.BYTES, (float) read[index]);
                }
            });
            return values.array();
        }

        private byte[] world(ByteBuffer in) {
            int handle = in.getInt();
            close(handle);
            PreviewWorld world = files.world(string(in), in.getLong());
            worlds.put(handle, world);
            return written(data -> {
                for (int number : new int[]{world.revision(), world.bottom(), world.top(), world.fluid(), world.bendStep()}) {
                    data.writeInt(Integer.reverseBytes(number));
                }
                for (List<String> names : List.of(world.regions(), world.biomes(), world.colors(), world.missing())) {
                    strings(names, true).write(data);
                }
            });
        }

        private byte[] fillWorld(ByteBuffer in) {
            PreviewWorld world = opened(worlds, in.getInt());
            List<Target> targets = Target.of(in.getInt());
            Rows rows = Rows.read(in);
            int[] starts = new int[Target.values().length];
            int size = 0;
            for (Target target : targets) {
                starts[target.ordinal()] = size;
                size += rows.cells(target == Target.HEIGHT ? Float.BYTES : Short.BYTES);
            }
            ByteBuffer values = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
            together(rows.from, rows.to, ROWS_TOGETHER, (from, to) -> world.fill(targets, rows.grid, from, to, (target, row, cells) -> {
                if (target == Target.HEIGHT) {
                    rows.floats(values, starts[target.ordinal()], row, cells);
                } else {
                    rows.numbers(values, starts[target.ordinal()], row, cells);
                }
            }));
            return values.array();
        }

        private byte[] solids(ByteBuffer in) {
            PreviewWorld world = opened(worlds, in.getInt());
            int x = in.getInt();
            int z = in.getInt();
            int width = in.getInt();
            int depth = in.getInt();
            int[][] pieces = new int[Math.ceilDiv(depth, ROWS_TOGETHER)][];
            together(0, depth, ROWS_TOGETHER, (from, to) -> pieces[from / ROWS_TOGETHER] = world.solids(x, z + from, width, to - from));
            return written(Stream.of(pieces).flatMapToInt(IntStream::of).toArray());
        }

        private byte[] readOres(ByteBuffer in) {
            PreviewOres list = opened(ores, in.getInt());
            int[] places = new int[in.getInt() * PreviewOres.PLACE];
            in.asIntBuffer().get(places);
            int[] found = new int[places.length / PreviewOres.PLACE];
            together(0, found.length, PLACES_TOGETHER, (from, to) -> System.arraycopy(
                    list.read(Arrays.copyOfRange(places, from * PreviewOres.PLACE, to * PreviewOres.PLACE)), 0, found, from, to - from));
            return written(found);
        }

        private byte[] chests(ByteBuffer in) {
            String table = string(in);
            int from = in.getInt();
            int to = in.getInt();
            int[] sizes = new int[in.getInt()];
            in.asIntBuffer().get(sizes);
            return written(files.chests(table, from, to, sizes));
        }

        private byte[] cave(ByteBuffer in) {
            int handle = in.getInt();
            close(handle);
            CaveSample cave = files.cave(string(in), string(in), string(in), in.getLong(), in.getLong(), in.getInt());
            caves.put(handle, cave);
            return written(data -> {
                data.writeLong(Long.reverseBytes(cave.seed()));
                data.writeBoolean(cave.hasDensity());
                strings(cave.biomes(), true).write(data);
            });
        }

        private byte[] fillCave(ByteBuffer in) {
            CaveSample cave = opened(caves, in.getInt());
            CaveSample.Box box = new CaveSample.Box(in.getInt(), in.getInt(), in.getInt(), in.getInt(), in.getInt(), in.getInt(), in.getInt());
            boolean dense = in.get() != 0;
            CaveSample.View view = cave.view(box);
            together(0, view.pieces(), 1, (from, to) -> view.carve(from));
            byte[] cells = view.cells();
            if (!dense) {
                return cells;
            }
            ByteBuffer values = ByteBuffer.allocate(Math.multiplyExact(cells.length, 1 + Float.BYTES)).order(ByteOrder.LITTLE_ENDIAN).put(cells);
            together(0, box.height(), 1, (from, to) -> {
                double[] layer = view.density(from);
                int start = cells.length + from * layer.length * Float.BYTES;
                for (int index = 0; index < layer.length; index++) {
                    values.putFloat(start + index * Float.BYTES, (float) layer[index]);
                }
            });
            return values.array();
        }

        private static <T> T opened(Map<Integer, T> known, int handle) {
            T opened = known.get(handle);
            if (opened == null) {
                throw new IllegalArgumentException("Nothing is open as " + handle);
            }
            return opened;
        }
    }

    private static String string(ByteBuffer in) {
        byte[] text = new byte[in.getInt()];
        in.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }

    private static Body strings(List<String> strings, boolean counted) {
        return data -> {
            if (counted) {
                data.writeInt(Integer.reverseBytes(strings.size()));
            }
            for (String string : strings) {
                byte[] text = string.getBytes(StandardCharsets.UTF_8);
                data.writeInt(Integer.reverseBytes(text.length));
                data.write(text);
            }
        };
    }

    private static byte[] written(int[] numbers) {
        ByteBuffer values = ByteBuffer.allocate(Math.multiplyExact(numbers.length, Integer.BYTES)).order(ByteOrder.LITTLE_ENDIAN);
        values.asIntBuffer().put(numbers);
        return values.array();
    }

    private static byte[] written(Body body) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            body.write(new DataOutputStream(bytes));
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return bytes.toByteArray();
    }

    @FunctionalInterface
    private interface Body {
        void write(DataOutputStream data) throws IOException;
    }

    /** The rows of a grid that one request asks for. */
    private record Rows(Grid grid, int from, int to) {
        private static Rows read(ByteBuffer in) {
            Grid grid = new Grid(in.getDouble(), in.getDouble(), in.getDouble(), in.getInt(), in.getInt(), in.getInt());
            Rows rows = new Rows(grid, in.getInt(), in.getInt());
            if (grid.width() < 1 || rows.to <= rows.from || !Double.isFinite(grid.x() + grid.z() + grid.step())) {
                throw new IllegalArgumentException("The grid has no cells");
            }
            return rows;
        }

        private int cells(int bytes) {
            return Math.multiplyExact(Math.multiplyExact(to - from, grid.width()), bytes);
        }

        private void floats(ByteBuffer values, int start, int row, double[] cells) {
            int at = start + (row - from) * cells.length * Float.BYTES;
            for (int index = 0; index < cells.length; index++) {
                values.putFloat(at + index * Float.BYTES, (float) cells[index]);
            }
        }

        private void numbers(ByteBuffer values, int start, int row, double[] cells) {
            int at = start + (row - from) * cells.length * Short.BYTES;
            for (int index = 0; index < cells.length; index++) {
                values.putShort(at + index * Short.BYTES, (short) (int) cells[index]);
            }
        }
    }

    /** Fills pieces of this size on all processors. */
    private static void together(int from, int to, int size, Piece piece) {
        IntStream.range(0, Math.ceilDiv(to - from, size)).parallel().forEach(index -> {
            int start = from + index * size;
            piece.fill(start, Math.min(to, start + size));
        });
    }

    @FunctionalInterface
    private interface Piece {
        void fill(int from, int to);
    }
}
