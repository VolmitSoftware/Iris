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

import com.google.gson.JsonPrimitive;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.procedural.part.LooseBlocks;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.studio.map.SheetRenderer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Draws variants of a pack's objects to a PNG, to judge them by eye. Reads {@code -D} settings:
 * {@code sheet.pack}, {@code sheet.out}, {@code sheet.keys} (comma separated), {@code sheet.variants}, {@code sheet.params}
 * ({@code width=9,depth=11}), {@code sheet.decay}, {@code sheet.cut} (hides layers above this many blocks over the ground),
 * {@code sheet.from} (hides layers below this many, 0 for everything underground),
 * {@code sheet.themes} (comma separated theme snippets, one column each), {@code sheet.columns}, {@code sheet.size},
 * {@code sheet.yaw}, {@code sheet.pitch}, {@code sheet.registries} and {@code sheet.textures}. Tells which variants have
 * loose blocks; with {@code sheet.check=true} it only does that, for every recipe whose key starts with one of the keys, and
 * tells how many different shapes the variants of each have. With {@code sheet.holes=true} it also tells where the walls,
 * floors and roofs of new buildings are open.
 */
public final class ContactSheet {
    private ContactSheet() {
    }

    public static void main(String[] args) {
        try {
            run();
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    private static void run() throws IOException {
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.errorSink(Throwable::printStackTrace);
        StubPlatform.blocks(BlockTable.read(Path.of(required("sheet.registries"))));
        Path scratch = Path.of(required("sheet.out")).toAbsolutePath().getParent();
        IrisPlatforms.bind(new StubPlatform(scratch.resolve("platform").toFile()));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
        int variants = Integer.getInteger("sheet.variants", 4);
        IrisData pack = IrisData.get(new File(required("sheet.pack")));
        if (Boolean.getBoolean("sheet.check")) {
            for (String prefix : required("sheet.keys").split(",")) {
                check(pack, prefix.trim());
            }
            return;
        }
        List<ProceduralTheme> themes = themes(pack);
        List<SheetRenderer.Cell> cells = new ArrayList<>();
        for (String key : required("sheet.keys").split(",")) {
            for (int index = 0; index < variants; index++) {
                for (ProceduralTheme theme : themes) {
                    String label = key.substring(key.lastIndexOf('/') + 1) + " #" + index + (theme == null ? "" : " " + theme.name());
                    variant(pack, key.trim(), index, inputs(theme)).ifPresentOrElse(object -> {
                        cells.add(new SheetRenderer.Cell(label + " " + object.getW() + "x" + object.getH() + "x" + object.getD(), blocks(object)));
                        LooseBlocks loose = LooseBlocks.in(object);
                        report(label, loose.atEdges(), "step on at an edge or corner");
                        report(label, loose.dangling(), "hold on only by an edge or corner");
                        report(label, loose.apart(), "touch nothing");
                    }, () -> System.out.println("No blocks: " + label));
                }
            }
        }
        int columns = Integer.getInteger("sheet.columns", themes.getFirst() == null ? variants : themes.size());
        SheetRenderer renderer = new SheetRenderer(System.getProperty("sheet.version", "26.3"), Path.of(required("sheet.textures")));
        File out = new File(required("sheet.out"));
        ImageIO.write(renderer.draw(cells, columns, Integer.getInteger("sheet.size", 360), number("sheet.yaw", 43), number("sheet.pitch", 24)),
                "png", out);
        System.out.println(out + " " + cells.size() + " objects");
    }

    private static void report(String label, List<IrisBlockVector> loose, String flaw) {
        if (!loose.isEmpty()) {
            System.out.println("Loose blocks: " + label + ": " + loose.size() + " " + flaw + ", the lowest at " + loose.getFirst());
        }
    }

    private static void check(IrisData pack, String prefix) {
        ProceduralObjectCatalog recipes = ((ObjectResourceLoader) pack.getObjectLoader()).procedural();
        recipes.definitionKeys().stream().filter(key -> key.startsWith(prefix)).sorted().toList().parallelStream()
                .map(key -> checked((ResolvedProceduralObject) recipes.variants(key).orElseThrow())).toList().forEach(System.out::println);
    }

    /** The loose blocks and the number of different shapes among all variants of a recipe. */
    private static String checked(ResolvedProceduralObject recipe) {
        VariantShapes shapes = new VariantShapes();
        try {
            for (int index = 0; index < recipe.variantCount(); index++) {
                shapes.add(index, recipe.previewVariant(index).map(object -> blocks(object).keySet()));
            }
        } catch (RuntimeException failure) {
            return recipe.key() + ": can not be baked, " + failure;
        }
        List<String> lines = new ArrayList<>(LooseBlocks.warnings(recipe));
        if (Boolean.getBoolean("sheet.holes")) {
            lines.addAll(BuildingHoles.warnings(recipe));
        }
        lines.add(shapes.line(recipe.key()));
        return String.join(System.lineSeparator(), lines);
    }

    /** The themes to draw every variant in; a single null when each keeps its own. */
    private static List<ProceduralTheme> themes(IrisData pack) {
        List<ProceduralTheme> themes = new ArrayList<>();
        for (String key : System.getProperty("sheet.themes", "").split(",")) {
            if (!key.isBlank()) {
                ProceduralTheme theme = pack.getGson().fromJson(new JsonPrimitive(key.trim()), ProceduralTheme.class);
                if (theme == null) {
                    throw new IllegalArgumentException("No theme " + key);
                }
                themes.add(theme);
            }
        }
        if (themes.isEmpty()) {
            themes.add(null);
        }
        return themes;
    }

    private static Optional<IrisObject> variant(IrisData pack, String key, int index, ProceduralInputs inputs) {
        if (!ProceduralObjectCatalog.isProceduralKey(key) || !(pack.getObjectLoader() instanceof ObjectResourceLoader objects)) {
            return Optional.ofNullable(pack.getObjectLoader().load(key));
        }
        ProceduralVariants pool = objects.procedural().variants(key).orElseThrow(() -> new IllegalArgumentException("No recipe " + key));
        return index < pool.variantCount() ? pool.variant(index, inputs) : pool.bake(inputs, pool.variantSeed(index));
    }

    private static ProceduralInputs inputs(ProceduralTheme theme) {
        Map<String, Double> params = new HashMap<>();
        for (String entry : System.getProperty("sheet.params", "").split(",")) {
            if (!entry.isBlank()) {
                String[] pair = entry.split("=");
                params.put(pair[0].trim(), Double.parseDouble(pair[1]));
            }
        }
        String decay = System.getProperty("sheet.decay");
        return new ProceduralInputs(params, theme, decay == null ? OptionalDouble.empty() : OptionalDouble.of(Double.parseDouble(decay)));
    }

    private static Map<IrisBlockVector, NativeBlockState> blocks(IrisObject object) {
        ObjectDetails details = object.getDetails();
        int ground = details == null || details.origin() == null ? 0 : details.origin().getBlockY();
        int cut = Integer.getInteger("sheet.cut", Integer.MAX_VALUE);
        int from = Integer.getInteger("sheet.from", Integer.MIN_VALUE);
        Map<IrisBlockVector, NativeBlockState> blocks = new HashMap<>();
        object.getBlocks().forEach((position, state) -> {
            if (!state.isAir() && (cut == Integer.MAX_VALUE || position.getBlockY() - ground < cut) && (from == Integer.MIN_VALUE || position.getBlockY() - ground >= from)) {
                blocks.put(position, state);
            }
        });
        return blocks;
    }

    private static double number(String name, double fallback) {
        String value = System.getProperty(name);
        return value == null ? fallback : Double.parseDouble(value);
    }

    private static String required(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Set -D" + name);
        }
        return value;
    }
}
