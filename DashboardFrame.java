package com.nautiguard.dashboard;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.DeviceSnapshot;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;
import com.nautiguard.rmi.NautiGuardRemote;
import com.nautiguard.service.ClassifierConfig;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * NAUTIGUARD live dashboard. All RMI calls run on a background thread ("rmi-poller");
 * the Swing UI is only touched on the Event Dispatch Thread via render().
 */
public class DashboardFrame extends JFrame {

    private static final int HISTORY = 150;                 // ~5 min at one reading per 2 s
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String host;
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "rmi-poller");
        t.setDaemon(true);
        return t;
    });
    private NautiGuardRemote api;                            // used only on the poller thread
    private ClassifierConfig config;                         // used only on the poller thread

    // --- banner ---
    private final JPanel banner = new JPanel(new BorderLayout(16, 0));
    private final JLabel statusLabel = new JLabel("CONNECTING...");
    private final JLabel reasonLabel = new JLabel(" ");
    private final JLabel alertCountLabel = new JLabel(" ");
    private Color bannerColor = Theme.OFFLINE;
    private Color bannerText = Color.WHITE;
    private boolean flashing;
    private boolean flashPhase;

    // --- tiles / connection ---
    private final ValueTile tempTile = new ValueTile("Temperature");
    private final ValueTile humTile = new ValueTile("Humidity");
    private final ValueTile gasTile = new ValueTile("Gas / smoke (MQ-2)");
    private final ValueTile flameTile = new ValueTile("Flame");
    private final JLabel serverConn = new JLabel();
    private final JLabel espConn = new JLabel();
    private final JLabel espDetail = new JLabel();

    // --- charts / alerts / footer ---
    private final TrendChart gasChart = new TrendChart("Gas / smoke trend (MQ-2 raw)", "raw", 200);
    private final TrendChart tempChart = new TrendChart("Temperature trend", "°C", 4);
    private final FlameStrip flameStrip = new FlameStrip();
    private final AlertTableModel alertModel = new AlertTableModel();
    private final JTable alertTable = new JTable(alertModel);
    private final JButton ackButton = new JButton("Acknowledge selected");
    private final JCheckBox showInfo = new JCheckBox("Show info events", true);
    private final JCheckBox sound = new JCheckBox("Sound on HAZARD/EMERGENCY", true);
    private final JLabel footer = new JLabel(" ");

    private Status lastStatus = Status.SAFE;
    private List<AlertEvent> lastAlerts = List.of();

    public DashboardFrame(String host) {
        super("NAUTIGUARD - Environmental Hazard Monitor");
        this.host = host;
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(980, 700));
        setSize(1180, 820);
        setLocationRelativeTo(null);
        getContentPane().setBackground(Theme.BG);
        setLayout(new BorderLayout());

        add(buildBanner(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        new Timer(500, e -> flashTick()).start();
        poller.scheduleWithFixedDelay(this::poll, 0, 1, TimeUnit.SECONDS);
    }

    // =================================================================== layout

    private JPanel buildBanner() {
        banner.setBorder(BorderFactory.createEmptyBorder(14, 22, 14, 22));
        statusLabel.setFont(Theme.BANNER);
        reasonLabel.setFont(Theme.BODY);
        alertCountLabel.setFont(new Font(Theme.FONT, Font.BOLD, 16));
        alertCountLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.add(statusLabel);
        left.add(reasonLabel);
        banner.add(left, BorderLayout.CENTER);
        banner.add(alertCountLabel, BorderLayout.EAST);
        applyBanner(Theme.OFFLINE, Color.WHITE);
        return banner;
    }

    private JPanel buildCenter() {
        JPanel tiles = new JPanel(new GridLayout(1, 4, 10, 0));
        tiles.setOpaque(false);
        tiles.add(tempTile);
        tiles.add(humTile);
        tiles.add(gasTile);
        tiles.add(flameTile);

        JPanel conn = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 6));
        conn.setBackground(Theme.CARD);
        conn.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        for (JLabel l : new JLabel[]{serverConn, espConn, espDetail}) {
            l.setFont(Theme.BODY);
            conn.add(l);
        }

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(tiles);
        top.add(Box.createVerticalStrut(10));
        top.add(conn);

        JPanel trendRow = new JPanel(new GridLayout(1, 2, 10, 0));
        trendRow.setOpaque(false);
        trendRow.add(gasChart);
        trendRow.add(tempChart);

        JPanel charts = new JPanel(new BorderLayout(0, 10));
        charts.setOpaque(false);
        charts.add(trendRow, BorderLayout.CENTER);
        charts.add(flameStrip, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, charts, buildAlertsPanel());
        split.setResizeWeight(0.5);
        split.setBorder(null);
        split.setOpaque(false);

        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.setOpaque(false);
        center.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        center.add(top, BorderLayout.NORTH);
        center.add(split, BorderLayout.CENTER);
        return center;
    }

    private JPanel buildAlertsPanel() {
        alertTable.setFont(Theme.BODY);
        alertTable.setRowHeight(24);
        alertTable.getTableHeader().setFont(Theme.SMALL_BOLD);
        alertTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        alertTable.setFillsViewportHeight(true);
        alertTable.setDefaultRenderer(Object.class, new AlertRenderer());
        int[] widths = {50, 130, 90, 140, 600, 50};
        for (int i = 0; i < widths.length; i++) alertTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        alertTable.getSelectionModel().addListSelectionListener(e -> updateAckButton());

        ackButton.setEnabled(false);
        ackButton.addActionListener(e -> acknowledgeSelected());
        showInfo.setOpaque(false);
        showInfo.addActionListener(e -> showAlerts(lastAlerts));
        sound.setOpaque(false);
        for (Component c : new Component[]{ackButton, showInfo, sound}) c.setFont(Theme.BODY);
        sound.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));

        JLabel title = new JLabel("Alert history");
        title.setFont(new Font(Theme.FONT, Font.BOLD, 15));
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        bar.setOpaque(false);
        bar.add(title);
        bar.add(ackButton);
        bar.add(showInfo);
        bar.add(sound);

        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(false);
        p.add(bar, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(alertTable);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        p.add(scroll, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildFooter() {
        footer.setFont(Theme.SMALL);
        footer.setForeground(Theme.MUTED);
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(Theme.BG);
        p.setBorder(BorderFactory.createEmptyBorder(2, 16, 6, 16));
        p.add(footer, BorderLayout.WEST);
        return p;
    }

    // =================================================================== data (poller thread)

    private record Snapshot(boolean serverOk, String error, DeviceSnapshot device,
                            List<SensorReading> history, List<AlertEvent> alerts, ClassifierConfig config) {
    }

    private void poll() {
        Snapshot s;
        try {
            if (api == null) {
                Registry reg = LocateRegistry.getRegistry(host, NautiGuardRemote.REGISTRY_PORT);
                api = (NautiGuardRemote) reg.lookup(NautiGuardRemote.BINDING_NAME);
                config = api.getClassifierConfig();
            }
            List<DeviceSnapshot> devices = api.getDevices();
            DeviceSnapshot d = devices.isEmpty() ? null : devices.get(0);
            List<SensorReading> hist = d == null ? List.of() : api.getRecentReadings(d.deviceId(), HISTORY);
            s = new Snapshot(true, null, d, hist, api.getRecentAlerts(200), config);
        } catch (Exception e) {
            api = null;
            s = new Snapshot(false, e.getClass().getSimpleName(), null, List.of(), null, config);
        }
        Snapshot snap = s;
        SwingUtilities.invokeLater(() -> render(snap));
    }

    private void acknowledgeSelected() {
        AlertEvent a = alertModel.get(alertTable.getSelectedRow());
        if (a == null) return;
        ackButton.setEnabled(false);
        poller.execute(() -> {
            try {
                if (api != null) api.acknowledgeAlert(a.id());
            } catch (Exception e) {
                api = null;
            }
            poll();
        });
    }

    // =================================================================== rendering (EDT)

    private void render(Snapshot s) {
        footer.setText("Updated " + LocalTime.now().format(TIME) + "   |   RMI server " + host + ":"
                + NautiGuardRemote.REGISTRY_PORT + "   |   readings shown: " + s.history().size());

        if (!s.serverOk()) {
            setConn(serverConn, "Server: NOT connected", Theme.BAD);
            setConn(espConn, "ESP32: unknown", Theme.MUTED);
            espDetail.setText("Start com.nautiguard.app.ServerMain - retrying every second");
            showBanner("NO SERVER", "Cannot reach the NAUTIGUARD server (" + s.error() + ")", Theme.OFFLINE, Color.WHITE, false);
            clearValues();
            return;
        }
        setConn(serverConn, "Server: connected", Theme.GOOD);
        if (s.alerts() != null) showAlerts(s.alerts());

        DeviceSnapshot d = s.device();
        if (d == null || d.latest() == null) {
            setConn(espConn, "ESP32: waiting for first reading", Theme.MUTED);
            espDetail.setText(" ");
            showBanner("WAITING FOR ESP32", "No device has sent data yet", Theme.OFFLINE, Color.WHITE, false);
            clearValues();
            return;
        }

        SensorReading r = d.latest();
        long ago = Math.max(0, Duration.between(d.lastSeen(), LocalDateTime.now()).toSeconds());
        if (d.online()) {
            setConn(espConn, "ESP32: ONLINE", Theme.GOOD);
            Status st = d.serverStatus();
            showBanner(st.name(), String.join("  •  ", d.reasons()), Theme.statusColor(st), Theme.onStatus(st),
                    st == Status.EMERGENCY);
            boolean escalatedToDanger = st.isWorseThan(lastStatus) && st.isWorseThan(Status.WARNING);
            if (escalatedToDanger && sound.isSelected()) {
                Toolkit.getDefaultToolkit().beep();
            }
            lastStatus = st;
        } else {
            setConn(espConn, "ESP32: OFFLINE", Theme.BAD);
            showBanner("ESP32 OFFLINE", "No data for " + ago + " s  •  last status " + d.serverStatus(),
                    Theme.OFFLINE, Color.WHITE, false);
            lastStatus = Status.SAFE;
        }
        String agree = r.localStatus().equals(d.serverStatus().name()) ? "" : "  (ESP32 says " + r.localStatus() + ")";
        espDetail.setText(String.format("%s  •  %s  •  %d dBm  •  reading #%d, %d s ago%s",
                d.deviceId(), r.sourceIp(), r.rssi(), r.sequence(), ago, agree));

        renderValues(r, s.config());
        renderCharts(s.history(), r, s.config());
    }

    private void renderValues(SensorReading r, ClassifierConfig c) {
        if (r.temperatureC() != null) {
            double t = r.temperatureC();
            Color col = c != null && t >= c.tempHazardC() ? Theme.statusColor(Status.HAZARD)
                    : c != null && t >= c.tempWarnC() ? Theme.statusColor(Status.WARNING) : Theme.TEXT;
            tempTile.set(String.format("%.1f °C", t),
                    c == null ? "" : String.format("warning %.0f °C  •  hazard %.0f °C", c.tempWarnC(), c.tempHazardC()), col);
            humTile.set(String.format("%.0f %%", r.humidityPercent()), "relative humidity", Theme.TEXT);
        } else {
            tempTile.set("--", "DHT11 not responding", Theme.BAD);
            humTile.set("--", "DHT11 not responding", Theme.BAD);
        }

        if (r.mq2Baseline() >= 0) {
            int rise = r.mq2Raw() - r.mq2Baseline();
            Color col = c != null && rise >= c.gasHazardRise() ? Theme.statusColor(Status.HAZARD)
                    : c != null && rise >= c.gasWarnRise() ? Theme.statusColor(Status.WARNING) : Theme.TEXT;
            gasTile.set(String.format("%d  (%+d)", r.mq2Raw(), rise), "raw ADC, baseline " + r.mq2Baseline() + " (not ppm)", col);
        } else {
            gasTile.set(String.valueOf(r.mq2Raw()), "sensor warming up - not evaluated yet", Theme.MUTED);
        }

        if (r.flameDetected()) flameTile.set("YES", "flame sensor triggered", Theme.statusColor(Status.EMERGENCY));
        else flameTile.set("No", "no flame detected", Theme.GOOD);
    }

    private void renderCharts(List<SensorReading> hist, SensorReading latest, ClassifierConfig c) {
        List<Double> gas = new ArrayList<>(hist.size());
        List<Double> temp = new ArrayList<>(hist.size());
        List<Boolean> flame = new ArrayList<>(hist.size());
        for (SensorReading h : hist) {
            gas.add((double) h.mq2Raw());
            temp.add(h.temperatureC());
            flame.add(h.flameDetected());
        }
        String span = hist.size() < 2 ? "" : "last " + hist.size() + " readings ("
                + Math.max(1, Duration.between(hist.get(0).receivedAt(), hist.get(hist.size() - 1).receivedAt()).toMinutes()) + " min)";

        List<TrendChart.Threshold> gasLines = new ArrayList<>();
        if (c != null && latest.mq2Baseline() >= 0) {
            int b = latest.mq2Baseline();
            gasLines.add(new TrendChart.Threshold(b, "baseline", Theme.MUTED));
            gasLines.add(new TrendChart.Threshold(b + c.gasWarnRise(), "WARNING", Theme.statusColor(Status.WARNING)));
            gasLines.add(new TrendChart.Threshold(b + c.gasHazardRise(), "HAZARD", Theme.statusColor(Status.HAZARD)));
        }
        gasChart.setData(gas, gasLines, span);

        List<TrendChart.Threshold> tempLines = new ArrayList<>();
        if (c != null) {
            tempLines.add(new TrendChart.Threshold(c.tempWarnC(), "WARNING", Theme.statusColor(Status.WARNING)));
            tempLines.add(new TrendChart.Threshold(c.tempHazardC(), "HAZARD", Theme.statusColor(Status.HAZARD)));
        }
        tempChart.setData(temp, tempLines, span);
        flameStrip.setData(flame, span);
    }

    private void showAlerts(List<AlertEvent> all) {
        lastAlerts = all;
        long selectedId = -1;
        AlertEvent sel = alertModel.get(alertTable.getSelectedRow());
        if (sel != null) selectedId = sel.id();

        List<AlertEvent> shown = new ArrayList<>();
        int unacked = 0;
        for (AlertEvent a : all) {
            if (a.isProblem() && !a.acknowledged()) unacked++;
            if (showInfo.isSelected() || a.isProblem()) shown.add(a);
        }
        alertModel.setAlerts(shown);
        int idx = alertModel.indexOf(selectedId);
        if (idx >= 0) alertTable.setRowSelectionInterval(idx, idx);
        alertCountLabel.setText(unacked == 0 ? "No open alerts" : unacked + " unacknowledged alert" + (unacked == 1 ? "" : "s"));
        updateAckButton();
    }

    private void updateAckButton() {
        AlertEvent a = alertModel.get(alertTable.getSelectedRow());
        ackButton.setEnabled(a != null && a.isProblem() && !a.acknowledged());
    }

    private void clearValues() {
        tempTile.clear();
        humTile.clear();
        gasTile.clear();
        flameTile.clear();
        gasChart.setData(List.of(), List.of(), "");
        tempChart.setData(List.of(), List.of(), "");
        flameStrip.setData(List.of(), "");
    }

    private void showBanner(String status, String reason, Color bg, Color fg, boolean flash) {
        statusLabel.setText(status);
        reasonLabel.setText(reason.isEmpty() ? " " : reason);
        bannerColor = bg;
        bannerText = fg;
        flashing = flash;
        if (!flash) applyBanner(bg, fg);
    }

    private void flashTick() {
        if (!flashing) return;
        flashPhase = !flashPhase;
        applyBanner(flashPhase ? bannerColor : bannerColor.darker().darker(), bannerText);
    }

    private void applyBanner(Color bg, Color fg) {
        banner.setBackground(bg);
        statusLabel.setForeground(fg);
        reasonLabel.setForeground(fg);
        alertCountLabel.setForeground(fg);
    }

    private static void setConn(JLabel l, String text, Color c) {
        l.setText("● " + text);
        l.setForeground(c);
    }

    /** Colours alert rows by severity; open problems in bold. */
    private final class AlertRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
            AlertEvent a = alertModel.get(row);
            if (a != null && !sel) {
                c.setBackground(Theme.statusTint(a.severity()));
                c.setForeground(a.isProblem() ? Theme.TEXT : Theme.MUTED);
            }
            if (a != null) c.setFont(a.isProblem() && !a.acknowledged() ? Theme.BODY.deriveFont(Font.BOLD) : Theme.BODY);
            return c;
        }
    }
}
