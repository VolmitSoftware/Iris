package art.arcane.iris.studio.map;

import org.junit.Test;

import javax.swing.ImageIcon;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.OptionalDouble;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OrbitViewportLoadingTest {
    private static final long LOAD_START_MILLIS = 1_000_000L;
    private static final int VIEW_SIZE = 320;
    private static final long PICTURE_WAIT_MILLIS = TimeUnit.SECONDS.toMillis(10);
    private static final Color SCENE_COLOR = new Color(10, 200, 30);
    private static final Color EMPTY_ICON_COLOR = new Color(200, 20, 180);

    private final AtomicLong clockMillis = new AtomicLong(LOAD_START_MILLIS);

    @Test
    public void aQuickLoadShowsThePictureAndItsFrameRateWithoutTheAnimation() throws Exception {
        OrbitViewport viewport = loadingViewport();
        try {
            showSceneAt(viewport, LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS - 1);

            BufferedImage painted = paint(viewport);
            assertTrue(onSwingThread(() -> frameRateLabel(viewport).isVisible()));
            assertFalse(containsColor(painted, StudioTheme.ACCENT));
            assertTrue(containsColor(painted, SCENE_COLOR));
        } finally {
            SwingUtilities.invokeAndWait(viewport::close);
        }
    }

    @Test
    public void aSlowLoadKeepsTheAnimationOverThePictureUntilItHasShownLongEnough() throws Exception {
        OrbitViewport viewport = loadingViewport();
        try {
            showSceneAt(viewport, LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS + 100);

            BufferedImage painted = paint(viewport);
            assertFalse(onSwingThread(() -> frameRateLabel(viewport).isVisible()));
            assertTrue(containsColor(painted, StudioTheme.ACCENT));
            assertFalse("the picture is dimmed under the animation", containsColor(painted, SCENE_COLOR));
        } finally {
            SwingUtilities.invokeAndWait(viewport::close);
        }
    }

    @Test
    public void aLoadThatOutlastsTheMinimumShowTimeEndsWithThePicture() throws Exception {
        OrbitViewport viewport = loadingViewport();
        try {
            showSceneAt(viewport, LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS + LoadingAnimation.SHOW_AT_LEAST_MILLIS);

            BufferedImage painted = paint(viewport);
            assertTrue(onSwingThread(() -> frameRateLabel(viewport).isVisible()));
            assertFalse(containsColor(painted, StudioTheme.ACCENT));
            assertTrue(containsColor(painted, SCENE_COLOR));
        } finally {
            SwingUtilities.invokeAndWait(viewport::close);
        }
    }

    @Test
    public void anEmptyStateReplacesThePictureAndEndsTheLoad() throws Exception {
        OrbitViewport viewport = loadingViewport();
        try {
            showSceneAt(viewport, LOAD_START_MILLIS + LoadingAnimation.SHOW_AFTER_MILLIS + 100);

            SwingUtilities.invokeAndWait(() -> viewport.showEmptyState(new EmptyState(
                    new ImageIcon(solid(EMPTY_ICON_COLOR, 12, 12)), "No objects yet", "Add one", "objects/", "")));

            BufferedImage painted = paint(viewport);
            assertTrue(containsColor(painted, EMPTY_ICON_COLOR));
            assertFalse(containsColor(painted, SCENE_COLOR));
            assertFalse(containsColor(painted, StudioTheme.ACCENT));
            assertFalse(onSwingThread(() -> frameRateLabel(viewport).isVisible()));
            assertFalse(onSwingThread(viewport::isShowingScene));
        } finally {
            SwingUtilities.invokeAndWait(viewport::close);
        }
    }

    private OrbitViewport loadingViewport() throws Exception {
        return onSwingThread(() -> {
            OrbitViewport viewport = new OrbitViewport("Loading viewport test", "Empty", clockMillis::get);
            viewport.setSize(VIEW_SIZE, VIEW_SIZE);
            viewport.showLoading("Blocks");
            return viewport;
        });
    }

    private void showSceneAt(OrbitViewport viewport, long pictureArrivesAtMillis) throws Exception {
        clockMillis.set(pictureArrivesAtMillis);
        SwingUtilities.invokeAndWait(() -> viewport.show(new SolidScene()));
        awaitPicture(viewport);
    }

    private static void awaitPicture(OrbitViewport viewport) throws Exception {
        long deadline = System.currentTimeMillis() + PICTURE_WAIT_MILLIS;
        AtomicBoolean pictured = new AtomicBoolean();
        while (!pictured.get()) {
            assertTrue("the viewport never took the scene's picture", System.currentTimeMillis() < deadline);
            SwingUtilities.invokeAndWait(() -> pictured.set(readPicture(viewport) != null));
        }
    }

    private static Object readPicture(OrbitViewport viewport) {
        try {
            Field picture = OrbitViewport.class.getDeclaredField("picture");
            picture.setAccessible(true);
            return picture.get(viewport);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static FrameRateLabel frameRateLabel(OrbitViewport viewport) {
        for (Component child : viewport.getComponents()) {
            if (child instanceof FrameRateLabel label) {
                return label;
            }
        }
        throw new AssertionError("the viewport has no frame rate label");
    }

    private static BufferedImage paint(OrbitViewport viewport) throws Exception {
        return onSwingThread(() -> {
            BufferedImage image = new BufferedImage(VIEW_SIZE, VIEW_SIZE, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                viewport.paintComponent(graphics);
            } finally {
                graphics.dispose();
            }
            return image;
        });
    }

    private static BufferedImage solid(Color color, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static boolean containsColor(BufferedImage image, Color color) {
        int wanted = color.getRGB() & 0xFFFFFF;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) == wanted) {
                    return true;
                }
            }
        }
        return false;
    }

    private static <T> T onSwingThread(Supplier<T> work) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> result.set(work.get()));
        return result.get();
    }

    private static final class SolidScene implements OrbitScene {
        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public OrbitPicture render(OrbitCamera camera, int width, int height, int coveredLeftWidth) {
            return OrbitPicture.whole(solid(SCENE_COLOR, width, height), OptionalDouble.empty());
        }

        @Override
        public OrbitProjection projection(OrbitCamera camera, int width, int height, int coveredLeftWidth) {
            return null;
        }
    }
}
