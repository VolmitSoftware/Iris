package art.arcane.iris.studio.map;

import org.junit.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LoadingAnimationTest {
    private static final long LOAD_START_MILLIS = 50_000L;
    private static final int CANVAS_SIZE = 96;
    private static final double BLOCK_SIZE = 12D;
    private static final long FIRST_BLOCK_FALLING_MILLIS = 0L;
    private static final long CUBE_BUILT_MILLIS = 1_500L;
    private static final long CUBE_FADING_MILLIS = 1_850L;
    private static final long ONE_CYCLE_MILLIS = 2_010L;

    @Test
    public void aLoadIsDueOnlyOnceItHasTakenTheShowDelay() {
        assertFalse(LoadingAnimation.isDue(LOAD_START_MILLIS, LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS - 1));
        assertTrue(LoadingAnimation.isDue(LOAD_START_MILLIS, LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS));
    }

    @Test
    public void aShownAnimationStaysUpForItsMinimumTime() {
        long dueAt = LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS;

        assertEquals(0L, LoadingAnimation.remainingShowMillis(LOAD_START_MILLIS, dueAt - 1));
        assertEquals(LoadingAnimation.SHOW_AT_LEAST_MILLIS, LoadingAnimation.remainingShowMillis(LOAD_START_MILLIS, dueAt));
        assertEquals(200L, LoadingAnimation.remainingShowMillis(LOAD_START_MILLIS, dueAt + 500));
        assertEquals(0L, LoadingAnimation.remainingShowMillis(LOAD_START_MILLIS, dueAt + LoadingAnimation.SHOW_AT_LEAST_MILLIS + 1));
    }

    @Test
    public void theCubeBuildsUpBlockByBlock() {
        int falling = paintedPixels(paintAt(FIRST_BLOCK_FALLING_MILLIS));
        int built = paintedPixels(paintAt(CUBE_BUILT_MILLIS));

        assertTrue("the first block shows as it drops", falling > 0);
        assertTrue("the built cube covers more than one block", built > falling * 3);
    }

    @Test
    public void theBuiltCubeFadesBeforeTheAnimationStartsOver() {
        BufferedImage built = paintAt(CUBE_BUILT_MILLIS);
        BufferedImage fading = paintAt(CUBE_FADING_MILLIS);
        int center = CANVAS_SIZE / 2;

        assertTrue("the fading cube is dimmer than the built one",
                brightness(fading.getRGB(center, center)) < brightness(built.getRGB(center, center)));
        assertTrue("the fading cube still shows", brightness(fading.getRGB(center, center)) > 0);
    }

    @Test
    public void theAnimationRepeatsEveryCycle() {
        assertArrayEquals(pixels(paintAt(CUBE_BUILT_MILLIS)), pixels(paintAt(CUBE_BUILT_MILLIS + ONE_CYCLE_MILLIS)));
        assertArrayEquals(pixels(paintAt(CUBE_FADING_MILLIS)), pixels(paintAt(CUBE_FADING_MILLIS + ONE_CYCLE_MILLIS)));
    }

    private static BufferedImage paintAt(long elapsedMillis) {
        BufferedImage image = new BufferedImage(CANVAS_SIZE, CANVAS_SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            LoadingAnimation.paint(graphics, CANVAS_SIZE / 2D, CANVAS_SIZE / 2D, BLOCK_SIZE, elapsedMillis);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int paintedPixels(BufferedImage image) {
        int painted = 0;
        for (int pixel : pixels(image)) {
            if ((pixel & 0xFFFFFF) != 0) {
                painted++;
            }
        }
        return painted;
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static int brightness(int rgb) {
        Color color = new Color(rgb);
        return color.getRed() + color.getGreen() + color.getBlue();
    }
}
