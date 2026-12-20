package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisPlatforms;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.TransferHandler;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;

final class StudioTextureDialog extends JDialog {
    private final StudioTextureImport resources;
    private final Runnable refresh;
    private final JButton choose = new JButton("Choose file…");
    private final JButton close = new JButton("Cancel");
    private final JTextArea status = new JTextArea(3, 40);

    static void open(JFrame owner, Runnable refresh) {
        StudioTextureImport resources = StudioTextureImport.forPlatform(IrisPlatforms.get());
        if (resources == null) {
            JOptionPane.showMessageDialog(owner, "Could not identify the Minecraft version.",
                    "Import textures", JOptionPane.ERROR_MESSAGE);
            return;
        }
        new StudioTextureDialog(owner, resources, refresh).setVisible(true);
    }

    private StudioTextureDialog(JFrame owner, StudioTextureImport resources, Runnable refresh) {
        super(owner, "Import textures for Minecraft " + resources.version(), true);
        this.resources = resources;
        this.refresh = refresh;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel panel = new JPanel(new BorderLayout(0, StudioTheme.scale(12)));
        panel.setBorder(StudioTheme.emptyBorder(16, 16, 12, 16));
        JLabel drop = new JLabel(resources.supportsClient()
                ? "Drop a " + resources.version() + " client JAR or resource pack ZIP here"
                : "Drop a resource pack ZIP here", SwingConstants.CENTER);
        drop.setFont(StudioTheme.titleFont());
        drop.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(StudioTheme.CONTROL_BORDER),
                StudioTheme.emptyBorder(24, 12, 24, 12)));
        panel.add(drop, BorderLayout.NORTH);
        status.setEditable(false);
        status.setOpaque(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setFont(StudioTheme.font());
        status.setText("Use files you have permission to use. Studio saves only preview assets on this computer. "
                + "Each import replaces the previous import of the same type for this version.");
        panel.add(status, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, StudioTheme.scale(6), 0));
        close.addActionListener(event -> dispose());
        choose.addActionListener(event -> chooseFile());
        buttons.add(close);
        buttons.add(choose);
        panel.add(buttons, BorderLayout.SOUTH);
        setContentPane(panel);
        getRootPane().setDefaultButton(choose);
        panel.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return choose.isEnabled() && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                try {
                    Object files = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (files instanceof List<?> list && list.size() == 1 && list.getFirst() instanceof File file) {
                        install(file);
                        return true;
                    }
                } catch (IOException | UnsupportedFlavorException ignored) {
                    // Offer the file picker if the desktop cannot provide the dropped file.
                }
                message("Choose one local file at a time.", true);
                return false;
            }
        });
        pack();
        setLocationRelativeTo(owner);
    }

    private void chooseFile() {
        JFileChooser picker = new JFileChooser();
        picker.setAcceptAllFileFilterUsed(false);
        picker.setFileFilter(resources.supportsClient()
                ? new FileNameExtensionFilter("Minecraft client or resource pack", "jar", "zip")
                : new FileNameExtensionFilter("Resource pack", "zip"));
        if (picker.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            install(picker.getSelectedFile());
        }
    }

    private void message(String text, boolean error) {
        status.setForeground(error ? StudioTheme.ERROR : StudioTheme.TEXT);
        status.setText(text);
        status.setCaretPosition(0);
    }

    private void install(File file) {
        choose.setEnabled(false);
        close.setEnabled(false);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        message("Checking " + file.getName() + "…", false);
        new SwingWorker<Integer, Void>() {
            @Override
            protected Integer doInBackground() throws IOException {
                return resources.install(file.toPath());
            }

            @Override
            protected void done() {
                if (!isDisplayable()) {
                    return;
                }
                choose.setEnabled(true);
                close.setEnabled(true);
                setDefaultCloseOperation(DISPOSE_ON_CLOSE);
                try {
                    int count = get();
                    refresh.run();
                    message("Imported " + count + (count == 1 ? " block texture" : " block textures") + " for Minecraft " + resources.version()
                            + ". You can close this window or import another file.", false);
                    close.setText("Done");
                    getRootPane().setDefaultButton(close);
                } catch (ExecutionException failure) {
                    message("Import failed. " + failure.getCause().getMessage(), true);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    message("Import interrupted.", true);
                }
            }
        }.execute();
    }
}
