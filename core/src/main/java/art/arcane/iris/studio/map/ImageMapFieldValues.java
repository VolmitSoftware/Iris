package art.arcane.iris.studio.map;

import javax.swing.JComboBox;
import javax.swing.JTextField;

/** Reads and validates the values typed or picked in the image-map studio editor. */
final class ImageMapFieldValues {
    private ImageMapFieldValues() {
    }

    static double number(JTextField field, String name) {
        double value;
        try {
            value = Double.parseDouble(field.getText().trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " must be a number", exception);
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    static int integer(JTextField field, String name) {
        try {
            return Integer.parseInt(field.getText().trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " must be an integer", exception);
        }
    }

    static String requiredText(JTextField field, String name) {
        String value = field.getText().trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static <T> T selected(JComboBox<T> combo, String name) {
        int index = combo.getSelectedIndex();
        if (index < 0) {
            throw new IllegalArgumentException("A " + name + " is required");
        }
        return combo.getItemAt(index);
    }
}
