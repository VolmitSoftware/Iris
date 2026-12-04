package art.arcane.iris.probe;


import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Two-axis block sheets around the longest stilt runs the probe found, one PNG per run. */
final class CaveStiltRenders {
    private static final int SHEET_HALF = 20;
    private static final int SHEET_UP = 22;
    private static final int SHEET_SCALE = 8;

    private CaveStiltRenders() {
    }

    static void renderSamples(Engine engine, List<CaveStiltProbe.Run> runs, File out, long seed, int images) throws Exception {
        if (images <= 0) {
            return;
        }
        out.mkdirs();
        Map<String, Integer> taken = new HashMap<>();
        List<CaveStiltProbe.Run> ranked = new ArrayList<>();
        for (CaveStiltProbe.Run run : runs) {
            if (!run.kind().equals("other") && !run.source().equals("natural")) {
                ranked.add(run);
            }
        }
        for (CaveStiltProbe.Run run : runs) {
            if (run.kind().equals("ore") && run.length() >= 4) {
                ranked.add(run);
            }
        }
        ranked.sort(Comparator.comparingInt(CaveStiltProbe.Run::length).reversed());
        int written = 0;
        for (CaveStiltProbe.Run run : ranked) {
            String key = run.source() + "/" + run.block();
            if (taken.merge(key, 1, Integer::sum) > 2 || written >= images) {
                continue;
            }
            render(engine, run, new File(out, seed + "-" + run.source() + "-" + run.block().replace(':', '_') + "-" + run.x() + "_" + run.bottom() + "_" + run.z() + ".png"));
            written++;
        }
    }

    static void render(Engine engine, CaveStiltProbe.Run run, File file) throws Exception {
        int y0 = Math.max(0, run.bottom() - 10);
        int y1 = y0 + SHEET_UP * 2;
        int wide = SHEET_HALF * 2 + 1;
        int high = y1 - y0 + 1;
        Map<Long, RealPackProbeSupport.GeneratedChunk> chunks = new HashMap<>();
        BufferedImage image = new BufferedImage((wide * 2 + 2) * SHEET_SCALE, high * SHEET_SCALE + 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(0x101014));
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        for (int view = 0; view < 2; view++) {
            for (int across = -SHEET_HALF; across <= SHEET_HALF; across++) {
                for (int y = y0; y <= y1; y++) {
                    int x = view == 0 ? run.x() + across : run.x();
                    int z = view == 0 ? run.z() : run.z() + across;
                    String name = name(engine, chunks, x, y, z);
                    graphics.setColor(new Color(CaveStiltBlocks.color(name)));
                    int px = (across + SHEET_HALF + view * (wide + 2)) * SHEET_SCALE;
                    int py = (y1 - y) * SHEET_SCALE;
                    graphics.fillRect(px, py, SHEET_SCALE, SHEET_SCALE);
                    if (across == 0 && y >= run.bottom() && y <= run.top()) {
                        graphics.setColor(Color.WHITE);
                        graphics.drawRect(px, py, SHEET_SCALE - 1, SHEET_SCALE - 1);
                    }
                }
            }
        }
        graphics.setColor(Color.WHITE);
        graphics.drawString(run.block() + " x" + run.length() + " at " + run.x() + "," + run.bottom() + ".." + run.top() + "," + run.z() + " " + run.source() + " " + run.object(), 6, high * SHEET_SCALE + 18);
        graphics.drawString("biome " + run.biome() + "  left: x-y slice, right: z-y slice", 6, high * SHEET_SCALE + 38);
        graphics.dispose();
        ImageIO.write(image, "png", file);
    }

    private static String name(Engine engine, Map<Long, RealPackProbeSupport.GeneratedChunk> chunks, int x, int y, int z) {
        long key = CaveStiltProbe.columnKey(x >> 4, z >> 4);
        RealPackProbeSupport.GeneratedChunk chunk = chunks.computeIfAbsent(key, ignored -> RealPackProbeSupport.generateChunk(engine, x >> 4, z >> 4));
        if (y >= chunk.height()) {
            return "minecraft:air";
        }
        NativeBlockState state = chunk.blocks().get(x & 15, y, z & 15);
        return state == null ? "minecraft:air" : IrisProceduralBlocks.materialKey(state);
    }
}
