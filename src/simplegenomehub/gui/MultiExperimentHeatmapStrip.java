/*
 * One-row expression strip used by the multi-experiment heatmap workspace.
 */
package simplegenomehub.gui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Heatmap-style strip for one gene across several experiments.
 * <p>
 * The strip has a single row of expression cells. Above the sample names, a group band names
 * the experiment each column belongs to. Sample names can be dragged to reorder their columns;
 * the order is what the heatmap writer uses.
 */
final class MultiExperimentHeatmapStrip extends JPanel {

    /** One sample column: which experiment it comes from and the gene's value there. */
    static final class SampleColumn {
        private final String experiment;
        private final String sample;
        private final double value;

        SampleColumn(String experiment, String sample, double value) {
            this.experiment = experiment;
            this.sample = sample;
            this.value = value;
        }

        String getExperiment() {
            return experiment;
        }

        String getSample() {
            return sample;
        }

        double getValue() {
            return value;
        }
    }

    private static final int GROUP_HEIGHT = 26;
    private static final int SAMPLE_HEIGHT = 26;
    private static final int VALUE_HEIGHT = 30;
    private static final int MIN_COLUMN_WIDTH = 76;
    private static final int MAX_COLUMN_WIDTH = 150;

    private static final Color[] GROUP_COLORS = {
        new Color(214, 232, 248),
        new Color(250, 226, 214),
        new Color(222, 240, 222),
        new Color(238, 226, 246),
        new Color(250, 244, 214),
        new Color(226, 236, 246)
    };
    private static final Color BORDER = new Color(160, 172, 184);
    private static final Color SAMPLE_BACKGROUND = new Color(242, 245, 249);
    private static final Color LOW_VALUE = new Color(240, 248, 255);
    private static final Color HIGH_VALUE = new Color(255, 69, 0);

    private final List<SampleColumn> columns;
    private final List<SampleColumn> originalColumns;
    private final Map<String, Color> groupColors = new LinkedHashMap<>();
    private final StripCanvas canvas;
    private final JScrollPane scrollPane;

    MultiExperimentHeatmapStrip(List<SampleColumn> columns) {
        this.originalColumns = new ArrayList<>(columns);
        this.columns = new ArrayList<>(columns);
        int colorIndex = 0;
        for (SampleColumn column : columns) {
            if (!groupColors.containsKey(column.getExperiment())) {
                groupColors.put(column.getExperiment(),
                    GROUP_COLORS[colorIndex++ % GROUP_COLORS.length]);
            }
        }

        canvas = new StripCanvas();
        scrollPane = new JScrollPane(canvas,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(Color.WHITE);
        scrollPane.getHorizontalScrollBar().setUnitIncrement(24);

        setLayout(new BorderLayout());
        add(scrollPane, BorderLayout.CENTER);
        canvas.refreshGeometry();
    }

    List<SampleColumn> getColumnsInOrder() {
        return new ArrayList<>(columns);
    }

    void resetOrder() {
        columns.clear();
        columns.addAll(originalColumns);
        canvas.refreshGeometry();
    }

    /**
     * Moves the column at {@code fromIndex} to the insertion boundary {@code boundary}
     * (0..columnCount). Used by the drag handler and by the smoke test.
     */
    void moveColumn(int fromIndex, int boundary) {
        if (fromIndex < 0 || fromIndex >= columns.size()) {
            return;
        }
        SampleColumn moved = columns.remove(fromIndex);
        int target = boundary > fromIndex ? boundary - 1 : boundary;
        target = Math.max(0, Math.min(columns.size(), target));
        columns.add(target, moved);
        canvas.refreshGeometry();
    }

    /** The strip's drawing surface; owns the drag interaction and the header bands. */
    private final class StripCanvas extends JComponent {

        private int[] columnX = new int[0];
        private int[] columnWidth = new int[0];
        private int totalWidth;
        private int dragIndex = -1;
        private int dropBoundary = -1;

        private StripCanvas() {
            setOpaque(true);
            setBackground(Color.WHITE);
            ToolTipManager.sharedInstance().registerComponent(this);

            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    if (isInSampleBand(event.getY())) {
                        dragIndex = columnAt(event.getX());
                        dropBoundary = dragIndex < 0 ? -1 : boundaryAt(event.getX());
                        repaint();
                    }
                }

                @Override
                public void mouseDragged(MouseEvent event) {
                    if (dragIndex >= 0) {
                        dropBoundary = boundaryAt(event.getX());
                        repaint();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    if (dragIndex < 0) {
                        return;
                    }
                    int from = dragIndex;
                    int boundary = dropBoundary;
                    dragIndex = -1;
                    dropBoundary = -1;
                    // Dropping on either edge of the dragged column itself is a no-op.
                    if (boundary >= 0 && boundary != from && boundary != from + 1) {
                        moveColumn(from, boundary);
                    } else {
                        repaint();
                    }
                }

                @Override
                public void mouseMoved(MouseEvent event) {
                    boolean overSampleName = isInSampleBand(event.getY())
                        && columnAt(event.getX()) >= 0;
                    setCursor(Cursor.getPredefinedCursor(overSampleName
                        ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    setCursor(Cursor.getDefaultCursor());
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        void refreshGeometry() {
            int count = columns.size();
            columnX = new int[count];
            columnWidth = new int[count];
            FontMetrics sampleMetrics = getFontMetrics(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
            FontMetrics valueMetrics = getFontMetrics(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
            int x = 0;
            for (int i = 0; i < count; i++) {
                SampleColumn column = columns.get(i);
                int textWidth = Math.max(
                    sampleMetrics.stringWidth(column.getSample()),
                    valueMetrics.stringWidth(formatValue(column.getValue())));
                int width = Math.max(MIN_COLUMN_WIDTH,
                    Math.min(MAX_COLUMN_WIDTH, textWidth + 18));
                columnX[i] = x;
                columnWidth[i] = width;
                x += width;
            }
            totalWidth = x;
            setPreferredSize(new Dimension(Math.max(1, totalWidth),
                GROUP_HEIGHT + SAMPLE_HEIGHT + VALUE_HEIGHT));
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
                paintGroupBand(g2);
                paintSampleBand(g2);
                paintValueBand(g2);
                paintDragIndicator(g2);
            } finally {
                g2.dispose();
            }
        }

        private void paintGroupBand(Graphics2D g2) {
            Font font = SimpleGenomeHubStyle.bold(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
            FontMetrics metrics = g2.getFontMetrics(font);
            g2.setFont(font);
            int index = 0;
            while (index < columns.size()) {
                String experiment = columns.get(index).getExperiment();
                int start = index;
                while (index < columns.size()
                        && experiment.equals(columns.get(index).getExperiment())) {
                    index++;
                }
                int end = index - 1;
                int x = columnX[start];
                int width = columnX[end] + columnWidth[end] - x;

                g2.setColor(groupColors.getOrDefault(experiment, GROUP_COLORS[0]));
                g2.fillRect(x, 0, width, GROUP_HEIGHT);
                g2.setColor(BORDER);
                g2.drawRect(x, 0, width - 1, GROUP_HEIGHT - 1);

                String label = ellipsize(experiment, metrics, width - 12);
                int labelWidth = metrics.stringWidth(label);
                g2.setColor(new Color(38, 52, 66));
                int baseline = (GROUP_HEIGHT + metrics.getAscent() - metrics.getDescent()) / 2;
                g2.drawString(label, x + Math.max(4, (width - labelWidth) / 2), baseline);
            }
        }

        private void paintSampleBand(Graphics2D g2) {
            Font font = SimpleGenomeHubStyle.FONT_SANS_PLAIN_11;
            FontMetrics metrics = g2.getFontMetrics(font);
            g2.setFont(font);
            for (int i = 0; i < columns.size(); i++) {
                int x = columnX[i];
                int width = columnWidth[i];
                g2.setColor(SAMPLE_BACKGROUND);
                g2.fillRect(x, GROUP_HEIGHT, width, SAMPLE_HEIGHT);
                g2.setColor(BORDER);
                g2.drawRect(x, GROUP_HEIGHT, width - 1, SAMPLE_HEIGHT - 1);

                String label = ellipsize(columns.get(i).getSample(), metrics, width - 10);
                int labelWidth = metrics.stringWidth(label);
                g2.setColor(Color.DARK_GRAY);
                int baseline = GROUP_HEIGHT
                    + (SAMPLE_HEIGHT + metrics.getAscent() - metrics.getDescent()) / 2;
                g2.drawString(label, x + Math.max(4, (width - labelWidth) / 2), baseline);
            }
        }

        private void paintValueBand(Graphics2D g2) {
            Font font = SimpleGenomeHubStyle.FONT_SANS_PLAIN_11;
            FontMetrics metrics = g2.getFontMetrics(font);
            g2.setFont(font);
            double maxValue = maxAbsValue();
            int valueY = GROUP_HEIGHT + SAMPLE_HEIGHT;
            for (int i = 0; i < columns.size(); i++) {
                int x = columnX[i];
                int width = columnWidth[i];
                Color background = heatmapColor(columns.get(i).getValue(), maxValue);
                g2.setColor(background);
                g2.fillRect(x, valueY, width, VALUE_HEIGHT);
                g2.setColor(BORDER);
                g2.drawRect(x, valueY, width - 1, VALUE_HEIGHT - 1);

                String text = formatValue(columns.get(i).getValue());
                int textWidth = metrics.stringWidth(text);
                g2.setColor(isDark(background) ? Color.WHITE : Color.BLACK);
                int baseline = valueY
                    + (VALUE_HEIGHT + metrics.getAscent() - metrics.getDescent()) / 2;
                g2.drawString(text, x + Math.max(4, (width - textWidth) / 2), baseline);
            }
        }

        private void paintDragIndicator(Graphics2D g2) {
            if (dragIndex < 0 || dropBoundary < 0) {
                return;
            }
            int x = boundaryX(dropBoundary);
            g2.setColor(new Color(210, 90, 20));
            g2.fillRect(x - 1, 0, 3, GROUP_HEIGHT + SAMPLE_HEIGHT + VALUE_HEIGHT);
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            int index = columnAt(event.getX());
            if (index < 0) {
                return null;
            }
            SampleColumn column = columns.get(index);
            if (event.getY() < GROUP_HEIGHT) {
                return column.getExperiment();
            }
            return column.getExperiment() + " · " + column.getSample()
                + " : " + formatValue(column.getValue());
        }

        private boolean isInSampleBand(int y) {
            return y >= GROUP_HEIGHT && y < GROUP_HEIGHT + SAMPLE_HEIGHT;
        }

        private int columnAt(int x) {
            for (int i = 0; i < columns.size(); i++) {
                if (x >= columnX[i] && x < columnX[i] + columnWidth[i]) {
                    return i;
                }
            }
            return -1;
        }

        private int boundaryAt(int x) {
            for (int i = 0; i < columns.size(); i++) {
                if (x < columnX[i] + columnWidth[i] / 2) {
                    return i;
                }
            }
            return columns.size();
        }

        private int boundaryX(int boundary) {
            if (boundary <= 0) {
                return 0;
            }
            if (boundary >= columns.size()) {
                return totalWidth;
            }
            return columnX[boundary];
        }

        private double maxAbsValue() {
            double max = 0.0;
            for (SampleColumn column : columns) {
                max = Math.max(max, Math.abs(column.getValue()));
            }
            return max;
        }
    }

    // ------------------------------------------------------------------ painting helpers

    private static Color heatmapColor(double value, double maxValue) {
        if (value == 0.0 || maxValue <= 0.0) {
            return Color.WHITE;
        }
        double ratio = Math.min(1.0, Math.abs(value) / maxValue);
        int red = (int) (LOW_VALUE.getRed() + ratio * (HIGH_VALUE.getRed() - LOW_VALUE.getRed()));
        int green = (int) (LOW_VALUE.getGreen()
            + ratio * (HIGH_VALUE.getGreen() - LOW_VALUE.getGreen()));
        int blue = (int) (LOW_VALUE.getBlue()
            + ratio * (HIGH_VALUE.getBlue() - LOW_VALUE.getBlue()));
        return new Color(red, green, blue);
    }

    private static boolean isDark(Color color) {
        float[] hsb = Color.RGBtoHSB(color.getRed(), color.getGreen(), color.getBlue(), null);
        return hsb[2] <= 0.55f;
    }

    private static String formatValue(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String ellipsize(String text, FontMetrics metrics, int maxWidth) {
        if (text == null) {
            return "";
        }
        if (maxWidth <= 0 || metrics.stringWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int low = 0;
        int high = text.length();
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (metrics.stringWidth(text.substring(0, middle) + ellipsis) <= maxWidth) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return text.substring(0, low) + ellipsis;
    }
}