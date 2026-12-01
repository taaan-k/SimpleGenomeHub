/*
 * Multi-experiment expression heatmap workspace for one gene.
 */
package simplegenomehub.gui;

import biocjava.bioDoer.JIGplotToolkit.HeatMap.HeatmapControl2;
import simplegenomehub.gui.MultiExperimentHeatmapStrip.SampleColumn;
import simplegenomehub.i18n.I18n;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Heatmap workspace for one gene across all experiments that contain it.
 * <p>
 * The expression values are shown as a single heatmap row. The band above the sample names
 * groups the columns by experiment. Dragging a sample name moves its column; the generated
 * matrix and its column-group annotation follow that order, so the plotted heatmap matches the
 * arrangement on screen.
 */
class MultiExperimentHeatmapDialog extends JDialog {

    private final String geneId;
    private final MultiExperimentHeatmapStrip strip;
    private final JLabel geneLabel;
    private final JLabel statusLabel;
    private final JButton generateButton;
    private final JButton resetOrderButton;
    private final int experimentCount;

    MultiExperimentHeatmapDialog(Window owner, String geneId,
                                 Map<String, ExpressionData> expressionData,
                                 Map<String, String> experimentLabels) {
        super(owner, I18n.t("dialog.geneInfo.heatmap.windowTitle", "gene", geneId),
            ModalityType.MODELESS);
        this.geneId = geneId;

        List<SampleColumn> columns = buildColumns(expressionData, experimentLabels);
        this.experimentCount = countExperiments(columns);
        this.strip = new MultiExperimentHeatmapStrip(columns);

        geneLabel = new JLabel(I18n.t("dialog.geneInfo.heatmap.gene", "gene", geneId));
        geneLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_15);
        geneLabel.setForeground(SimpleGenomeHubUi.TITLE_BLUE);
        statusLabel = new JLabel();
        generateButton = new JButton(I18n.t("dialog.geneInfo.heatmap.button.generate"));
        resetOrderButton = new JButton(I18n.t("dialog.geneInfo.heatmap.button.resetOrder"));

        setupLayout();
        setupEventHandlers();
        updateStatus();

        setSize(1100, 330);
        setMinimumSize(new Dimension(760, 280));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private void setupLayout() {
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        setContentPane(content);

        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.add(geneLabel, BorderLayout.NORTH);
        header.add(new JLabel(I18n.t("dialog.geneInfo.heatmap.instructions")),
            BorderLayout.CENTER);
        content.add(header, BorderLayout.NORTH);

        content.add(strip, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.add(statusLabel, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton closeButton = new JButton(I18n.t("common.close"));
        closeButton.addActionListener(e -> dispose());
        buttons.add(resetOrderButton);
        buttons.add(generateButton);
        buttons.add(closeButton);
        footer.add(buttons, BorderLayout.EAST);
        content.add(footer, BorderLayout.SOUTH);
    }

    private void setupEventHandlers() {
        generateButton.addActionListener(e -> generateHeatmap());
        resetOrderButton.addActionListener(e -> strip.resetOrder());
    }

    private void updateStatus() {
        statusLabel.setText(I18n.t("dialog.geneInfo.heatmap.status.summary",
            "experiments", experimentCount, "samples", strip.getColumnsInOrder().size()));
    }

    // ------------------------------------------------------------------ columns

    private List<SampleColumn> buildColumns(Map<String, ExpressionData> expressionData,
                                            Map<String, String> experimentLabels) {
        Map<String, String> uniqueLabels = new HashMap<>();
        Set<String> usedLabels = new HashSet<>();
        for (String experimentId : expressionData.keySet()) {
            String baseLabel = experimentLabels != null
                ? experimentLabels.getOrDefault(experimentId, experimentId)
                : experimentId;
            if (baseLabel == null || baseLabel.trim().isEmpty()) {
                baseLabel = experimentId;
            }
            baseLabel = baseLabel.trim();
            String label = baseLabel;
            int suffix = 2;
            while (!usedLabels.add(label)) {
                label = baseLabel + " (" + suffix++ + ")";
            }
            uniqueLabels.put(experimentId, label);
        }

        List<SampleColumn> columns = new ArrayList<>();
        for (Map.Entry<String, ExpressionData> entry : expressionData.entrySet()) {
            String label = uniqueLabels.get(entry.getKey());
            for (Map.Entry<String, Double> sample : entry.getValue().getExpressionValues().entrySet()) {
                columns.add(new SampleColumn(label, sample.getKey(), sample.getValue()));
            }
        }
        return columns;
    }

    private static int countExperiments(List<SampleColumn> columns) {
        Set<String> experiments = new HashSet<>();
        for (SampleColumn column : columns) {
            experiments.add(column.getExperiment());
        }
        return experiments.size();
    }

    // ------------------------------------------------------------------ heatmap

    private void generateHeatmap() {
        File matrixFile = null;
        File groupFile = null;
        try {
            matrixFile = File.createTempFile("multi_experiment_heatmap_", ".tsv");
            groupFile = File.createTempFile("multi_experiment_heatmap_groups_", ".tsv");
            writeHeatmapFiles(matrixFile, groupFile);

            HeatmapControl2 heatmapControl = new HeatmapControl2();
            heatmapControl.setInFile(matrixFile);
            heatmapControl.setInColGroupFile(groupFile);
            heatmapControl.showMeTheHeatMap();

            // JIGplot reads the files while it opens; remove them after a delay like GeneFilterDialog.
            final File matrixToDelete = matrixFile;
            final File groupsToDelete = groupFile;
            javax.swing.Timer cleanupTimer = new javax.swing.Timer(60000, e -> {
                if (matrixToDelete.exists()) {
                    matrixToDelete.delete();
                }
                if (groupsToDelete.exists()) {
                    groupsToDelete.delete();
                }
            });
            cleanupTimer.setRepeats(false);
            cleanupTimer.start();
        } catch (Exception e) {
            deleteQuietly(matrixFile);
            deleteQuietly(groupFile);
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneInfo.heatmap.message.failed", "error", e.getMessage()),
                I18n.t("dialog.geneInfo.heatmap.dialogTitle.failed"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Writes the one-row matrix and the column-group annotation in the strip's current order.
     * Package-private so the smoke test can verify that rearranged sample columns reach both
     * files, and that duplicate sample names from different experiments stay distinct.
     */
    void writeHeatmapFiles(File matrixFile, File groupFile) throws IOException {
        List<SampleColumn> ordered = strip.getColumnsInOrder();
        Map<SampleColumn, String> columnNames = buildColumnNames(ordered);

        try (PrintWriter matrix = new PrintWriter(new FileWriter(matrixFile));
             PrintWriter groups = new PrintWriter(new FileWriter(groupFile))) {
            matrix.print("Gene_ID");
            for (SampleColumn column : ordered) {
                matrix.print("\t" + sanitize(columnNames.get(column)));
            }
            matrix.println();
            matrix.print(sanitize(geneId));
            for (SampleColumn column : ordered) {
                matrix.print("\t" + String.format(Locale.ROOT, "%.6f", column.getValue()));
            }
            matrix.println();

            for (SampleColumn column : ordered) {
                String group = sanitize(column.getExperiment());
                groups.println(group + "\t" + group + "\t"
                    + sanitize(columnNames.get(column)));
            }
        }
    }

    /** Unique matrix column names; a sample name repeated across experiments gets its group. */
    private static Map<SampleColumn, String> buildColumnNames(List<SampleColumn> columns) {
        Map<String, Integer> sampleCounts = new LinkedHashMap<>();
        for (SampleColumn column : columns) {
            sampleCounts.merge(column.getSample(), 1, Integer::sum);
        }
        Map<SampleColumn, String> names = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        for (SampleColumn column : columns) {
            String base = column.getSample();
            if (base == null || base.trim().isEmpty()) {
                base = "sample";
            }
            if (sampleCounts.getOrDefault(column.getSample(), 0) > 1) {
                base = base + " @ " + column.getExperiment();
            }
            String name = base;
            int suffix = 2;
            while (!used.add(name)) {
                name = base + " #" + suffix++;
            }
            names.put(column, name);
        }
        return names;
    }

    private static String sanitize(String value) {
        return value == null ? "" : value.replaceAll("[\\t\\r\\n]", " ").trim();
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            file.delete();
        }
    }

    // Package-private accessors used by the smoke test.
    MultiExperimentHeatmapStrip getStrip() {
        return strip;
    }

    String getGeneLabelText() {
        return geneLabel.getText();
    }
}