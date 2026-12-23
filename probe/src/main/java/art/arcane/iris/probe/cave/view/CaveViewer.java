package art.arcane.iris.probe.cave.view;

import art.arcane.iris.probe.cave.CaveBlocks;
import art.arcane.iris.probe.cave.CaveVolume;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.function.IntPredicate;

/** Writes pictures of generated caves with the block textures of a Minecraft client jar. */
public final class CaveViewer implements AutoCloseable {
    private final BlockAssets assets;
    private final Path output;

    public CaveViewer(Path clientJar, Path output) throws IOException {
        this.assets = new BlockAssets(clientJar);
        this.output = output;
    }

    /**
     * Writes interior views, a section and a floor plan, all named after {@code name}. Returns no files when nobody can stand in the target.
     *
     * @param target the cells of the volume that belong to the cave to show
     */
    public List<Path> draw(String name, String title, CaveVolume volume, CaveBlocks blocks, IntPredicate target, int count) throws IOException {
        CaveScene scene = new CaveScene(volume, blocks, assets);
        List<CaveVantage.View> views = new CaveVantage(scene, target).choose(count);
        List<Path> files = new ArrayList<>();
        if (views.isEmpty()) {
            return files;
        }
        CavePainter painter = new CavePainter(scene, target, title);
        for (int number = 1; number <= views.size(); number++) {
            files.add(write(name + "-view" + number, painter.view(views.get(number - 1), number)));
        }
        files.add(write(name + "-section", painter.section(views.getFirst())));
        files.add(write(name + "-plan", painter.plan(views)));
        return files;
    }

    public SortedSet<String> unmodelled() {
        return assets.unmodelled();
    }

    private Path write(String name, BufferedImage image) throws IOException {
        Path file = output.resolve(name + ".png");
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    @Override
    public void close() throws IOException {
        assets.close();
    }
}
