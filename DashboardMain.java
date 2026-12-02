package com.nautiguard.dashboard;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Starts the Swing dashboard. The server (com.nautiguard.app.ServerMain) must be running.
 *
 * Optional: -Dnautiguard.rmi.host=IP        connect to a server on another PC
 *           -Dnautiguard.snapshot=file.png  save a screenshot of the window after 8 s and exit
 */
public class DashboardMain {

    public static void main(String[] args) {
        String host = System.getProperty("nautiguard.rmi.host", "127.0.0.1");
        String snapshot = System.getProperty("nautiguard.snapshot");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // default look and feel is fine
            }
            DashboardFrame frame = new DashboardFrame(host);
            frame.setVisible(true);
            if (snapshot != null) {
                Timer t = new Timer(8000, e -> saveSnapshot(frame, new File(snapshot)));
                t.setRepeats(false);
                t.start();
            }
        });
    }

    private static void saveSnapshot(DashboardFrame frame, File file) {
        try {
            var pane = frame.getRootPane();
            BufferedImage img = new BufferedImage(pane.getWidth(), pane.getHeight(), BufferedImage.TYPE_INT_RGB);
            var g = img.createGraphics();
            pane.paint(g);
            g.dispose();
            ImageIO.write(img, "png", file);
            System.out.println("Snapshot saved: " + file.getAbsolutePath());
        } catch (Exception e) {
            System.err.println("Snapshot failed: " + e);
        }
        System.exit(0);
    }
}
