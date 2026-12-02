package com.nautiguard.dashboard;

import com.nautiguard.model.AlertEvent;

import javax.swing.table.AbstractTableModel;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Table model for the alert history (newest first). */
class AlertTableModel extends AbstractTableModel {

    private static final String[] COLUMNS = {"#", "Time", "Severity", "Type", "Message", "Ack"};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd MMM HH:mm:ss");

    private List<AlertEvent> rows = new ArrayList<>();

    void setAlerts(List<AlertEvent> alerts) {
        if (alerts.equals(rows)) return;          // avoid flicker when nothing changed
        rows = new ArrayList<>(alerts);
        fireTableDataChanged();
    }

    AlertEvent get(int row) {
        return row >= 0 && row < rows.size() ? rows.get(row) : null;
    }

    int indexOf(long id) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id() == id) return i;
        return -1;
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int c) {
        return COLUMNS[c];
    }

    @Override
    public Object getValueAt(int r, int c) {
        AlertEvent a = rows.get(r);
        return switch (c) {
            case 0 -> a.id();
            case 1 -> a.createdAt().format(TIME);
            case 2 -> a.severity().name();
            case 3 -> a.type().label();
            case 4 -> a.message();
            case 5 -> a.isProblem() ? (a.acknowledged() ? "Yes" : "NO") : "-";
            default -> "";
        };
    }
}
