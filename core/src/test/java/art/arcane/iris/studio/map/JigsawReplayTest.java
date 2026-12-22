package art.arcane.iris.studio.map;

import art.arcane.iris.structure.placement.AssemblyReplay;
import art.arcane.iris.structure.placement.AssemblyReplay.Action;
import art.arcane.iris.structure.placement.AssemblyReplay.Step;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.List;

import static org.junit.Assert.*;

public class JigsawReplayTest {
    @Test public void navigatesFailedAttemptsAndClearsPreviousSelectionForAnEmptyResult() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var page = new JigsawReplay(() -> null);
            try {
                var bounds = new AssemblyReplay.Footprint(-2, 0, -2, 2, 4, 2);
                var socket = new AssemblyReplay.Socket(2, 2, 0, "East", "door", "roads");
                var replay = new AssemblyReplay(List.of(
                        new Step(Action.PLACE, "house", "Start", null, bounds),
                        new Step(Action.REJECT, "bridge", "Overlaps", socket, bounds),
                        new Step(Action.END, "roads", "No fit", socket, null)), "FAILED_UNCAPPED · 1 pieces", 0);
                page.display(replay);
                var slider = find(page, JSlider.class, null);
                var detail = find(page, JTextArea.class, null);
                assertEquals(2, slider.getValue());
                find(page, JButton.class, "Next rejection").doClick(0);
                assertTrue(detail.getText().contains("Overlaps"));
                assertTrue(detail.getText().contains("roads → door"));
                assertEquals(1, slider.getValue());
                slider.setValue(0);
                assertTrue(detail.getText().contains("house"));
                page.display(new AssemblyReplay(List.of(), "Empty start", 0));
                assertEquals("Empty start", detail.getText());
                assertEquals(0, slider.getMaximum());
            } finally {
                page.close();
            }
        });
    }

    private static <T> T find(Container parent, Class<T> type, String text) {
        for (var component : parent.getComponents()) {
            if (type.isInstance(component) && (text == null || text.equals(((JButton) component).getText())))
                return type.cast(component);
            if (component instanceof Container child) {
                T nested = find(child, type, text);
                if (nested != null) return nested;
            }
        }
        return null;
    }
}
