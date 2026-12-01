/*
 * Gene Filter Dialog
 * Batch filter genes from expression matrix using gene ID lists
 */
package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;
import simplegenomehub.model.ExpressionMatrix;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.gui.components.ExpressionDataTable;
import biocjava.bioDoer.JIGplotToolkit.HeatMap.HeatmapControl2;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.util.*;
import java.util.List;
import java.util.logging.Logger;

/**
 * Dialog for batch filtering genes from expression matrix
 * Similar to TBtools filtering functionality
 * 
 * @author SimpleGenomeHub
 */
public class GeneFilterDialog extends JDialog {
    
    private static final Logger logger = Logger.getLogger(GeneFilterDialog.class.getName());
    private static final Color FILTER_OPTION_CELL_BACKGROUND = new Color(236, 241, 249);
    
    private SpeciesInfo species;
    private ExpressionMatrix matrix;
    
    // UI Components
    private JTextArea geneListArea;
    private JRadioButton includeRadio;
    private JRadioButton excludeRadio;
    private JCheckBox caseInsensitiveCheckBox;
    private JCheckBox partialMatchCheckBox;
    private JCheckBox preserveOrderCheckBox;
    private ExpressionDataTable resultTable;
    private JButton applyFilterButton;
    private JComboBox<String> importGeneSetComboBox;
    private JButton heatmapButton;
    private JButton exportFilteredButton;
    private JButton clearButton;
    private JLabel statusLabel;
    
    // Filtered results
    private Set<String> filteredGenes;
    private Map<String, Map<String, Double>> filteredData;
    private List<File> availableGeneSetFiles;
    private final List<JPanel> filterOptionCells = new ArrayList<>();
    /** Cached gene/mRNA annotation mapping; loaded once, on the first search. */
    private GeneSetImportSupport.AnnotationIndex annotationIndex;
    private boolean annotationIndexAttempted;
    private boolean annotationIndexLoading;
    
    /**
     * Constructor
     */
    public GeneFilterDialog(Window parent, SpeciesInfo species, ExpressionMatrix matrix) {
        super(parent, I18n.t("dialog.geneFilter.title", "name", matrix.getName()), ModalityType.MODELESS);
        this.species = species;
        this.matrix = matrix;
        this.filteredGenes = new LinkedHashSet<>();
        this.filteredData = new HashMap<>();
        this.availableGeneSetFiles = new ArrayList<>();
        
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        installOptionCellBackgroundRefresh();
        
        setSize(900, 850);
        setLocationRelativeTo(parent);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        
        // Set minimum visible rows after UI is setup
        SwingUtilities.invokeLater(() -> resultTable.setMinimumVisibleRows(5));
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        // Gene list input
        geneListArea = new JTextArea(8, 40);
        geneListArea.setLineWrap(true);
        geneListArea.setWrapStyleWord(true);
        geneListArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        geneListArea.setToolTipText(I18n.t("dialog.geneFilter.tip.geneInput"));
        geneListArea.setText(I18n.t("dialog.geneFilter.placeholder.geneInput"));
        
        // Filter options
        includeRadio = new JRadioButton(I18n.t("dialog.geneFilter.radio.include"), true);
        excludeRadio = new JRadioButton(I18n.t("dialog.geneFilter.radio.exclude"));
        ButtonGroup filterGroup = new ButtonGroup();
        filterGroup.add(includeRadio);
        filterGroup.add(excludeRadio);
        
        caseInsensitiveCheckBox = new JCheckBox(I18n.t("dialog.geneFilter.check.caseInsensitive"), true);
        partialMatchCheckBox = new JCheckBox(I18n.t("dialog.geneFilter.check.partialMatch"), false);
        preserveOrderCheckBox = new JCheckBox(I18n.t("dialog.geneFilter.check.preserveOrder"), true);
        preserveOrderCheckBox.setToolTipText(I18n.t("dialog.geneFilter.tip.preserveOrder"));
        
        // Results table
        resultTable = new ExpressionDataTable();
        resultTable.setHeatmapColors(true); // Enable heatmap colors by default
        
        // Action buttons
        applyFilterButton = new JButton(I18n.t("common.search"));
        importGeneSetComboBox = new JComboBox<>();
        importGeneSetComboBox.setToolTipText(
            I18n.t("dialog.geneFilter.tip.importGeneSet"));
        refreshImportGeneSetOptions();
        heatmapButton = new JButton(I18n.t("dialog.geneFilter.button.heatmap"));
        exportFilteredButton = new JButton(I18n.t("dialog.geneFilter.button.exportFiltered"));
        clearButton = new JButton(I18n.t("common.clear"));
        
        // Status label
        statusLabel = new JLabel(I18n.t("common.ready"));
        
        // Initially disable some buttons
        heatmapButton.setEnabled(false);
        exportFilteredButton.setEnabled(false);
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setLayout(new BorderLayout(10, 4));
        
        // Top: Instructions
        JLabel instructionLabel = new JLabel(I18n.t("dialog.geneFilter.instructions"));
        instructionLabel.setBorder(BorderFactory.createEmptyBorder(8, 10, 2, 10));
        add(instructionLabel, BorderLayout.NORTH);
        
        // Center: Main content panel with proper height distribution
        JPanel mainPanel = new JPanel(new BorderLayout(10, 6));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(6, 10, 2, 10));
        
        // Top part: Gene Input and Filter Options in a split layout
        JPanel topPanel = new JPanel(new BorderLayout(10, 0));
        
        // Gene Input
        JPanel geneInputPanel = createGeneInputPanel();
        geneInputPanel.setPreferredSize(new Dimension(0, 150));
        topPanel.add(geneInputPanel, BorderLayout.NORTH);
        
        // Filter Options
        JPanel optionsPanel = createFilterOptionsPanel();
        optionsPanel.setPreferredSize(new Dimension(0, 92));
        topPanel.add(optionsPanel, BorderLayout.SOUTH);
        
        mainPanel.add(topPanel, BorderLayout.NORTH);
        
        // Center: Filter Results (gets remaining space)
        JPanel resultsPanel = createResultsPanel();
        mainPanel.add(resultsPanel, BorderLayout.CENTER);
        
        add(mainPanel, BorderLayout.CENTER);
        
        // Bottom: Status and buttons
        JPanel bottomPanel = new JPanel(new BorderLayout(5, 5));
        bottomPanel.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
        
        bottomPanel.add(statusLabel, BorderLayout.WEST);
        
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttonPanel.add(clearButton);
        buttonPanel.add(heatmapButton);
        buttonPanel.add(exportFilteredButton);
        bottomPanel.add(buttonPanel, BorderLayout.EAST);
        
        add(bottomPanel, BorderLayout.SOUTH);
    }
    
    /**
     * Create gene input panel
     */
    private JPanel createGeneInputPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new TitledBorder(I18n.t("dialog.geneFilter.section.geneInput")));

        int controlHeight = Math.max(
            Math.max(importGeneSetComboBox.getPreferredSize().height, applyFilterButton.getPreferredSize().height),
            28
        );
        Dimension alignedControlSize = new Dimension(150, controlHeight);

        importGeneSetComboBox.setPreferredSize(alignedControlSize);
        importGeneSetComboBox.setMinimumSize(alignedControlSize);
        importGeneSetComboBox.setMaximumSize(alignedControlSize);
        importGeneSetComboBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        applyFilterButton.setPreferredSize(alignedControlSize);
        applyFilterButton.setMinimumSize(alignedControlSize);
        applyFilterButton.setMaximumSize(alignedControlSize);
        applyFilterButton.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Center: JTextArea with scroll pane
        JScrollPane geneScrollPane = new JScrollPane(geneListArea);
        geneScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        panel.add(geneScrollPane, BorderLayout.CENTER);

        // East: Gene Set selector above Search, with matched control height
        JPanel buttonPanel = new JPanel();
        buttonPanel.setLayout(new BoxLayout(buttonPanel, BoxLayout.Y_AXIS));
        buttonPanel.setBorder(BorderFactory.createEmptyBorder(0, 3, 0, 0));

        buttonPanel.add(importGeneSetComboBox);
        buttonPanel.add(Box.createVerticalStrut(6));
        buttonPanel.add(applyFilterButton);

        panel.add(buttonPanel, BorderLayout.EAST);

        return panel;
    }
    
    /**
     * Create filter results panel
     */
    private JPanel createResultsPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new TitledBorder(I18n.t("dialog.geneFilter.section.results")));
        panel.setPreferredSize(new Dimension(0, 350));
        
        // Add the enhanced table directly
        panel.add(resultTable, BorderLayout.CENTER);
        
        return panel;
    }
    
    /**
     * Create filter options panel
     */
    private JPanel createFilterOptionsPanel() {
        JPanel panel = new JPanel();
        panel.setBorder(new TitledBorder(I18n.t("dialog.geneFilter.section.options")));
        panel.setLayout(new GridLayout(2, 1, 0, 6));
        
        JPanel radioPanel = new JPanel(new GridLayout(1, 2, 6, 0));
        radioPanel.setOpaque(false);
        radioPanel.add(createOptionCell(includeRadio));
        radioPanel.add(createOptionCell(excludeRadio));
        panel.add(radioPanel);
        
        JPanel checkboxPanel = new JPanel(new GridLayout(1, 3, 6, 0));
        checkboxPanel.setOpaque(false);
        checkboxPanel.add(createOptionCell(caseInsensitiveCheckBox));
        checkboxPanel.add(createOptionCell(partialMatchCheckBox));
        checkboxPanel.add(createOptionCell(preserveOrderCheckBox));
        panel.add(checkboxPanel);
        
        return panel;
    }

    private JPanel createOptionCell(AbstractButton optionButton) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));

        optionButton.setOpaque(false);
        optionButton.setBorderPainted(false);
        optionButton.setContentAreaFilled(false);

        cell.add(optionButton, BorderLayout.WEST);
        filterOptionCells.add(cell);
        return cell;
    }

    private void installOptionCellBackgroundRefresh() {
        applyFilterOptionCellBackgrounds();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                applyFilterOptionCellBackgrounds();
            }
        });
    }

    private void applyFilterOptionCellBackgrounds() {
        for (JPanel cell : filterOptionCells) {
            cell.setOpaque(true);
            cell.setBackground(FILTER_OPTION_CELL_BACKGROUND);
        }
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        applyFilterButton.addActionListener(e -> applyFilter());
        importGeneSetComboBox.addActionListener(e -> importSelectedGeneSet());
        heatmapButton.addActionListener(e -> generateHeatmapFromFilter());
        exportFilteredButton.addActionListener(e -> exportFilteredData());
        clearButton.addActionListener(e -> clearAll());
    }
    
    /**
     * Apply filter and prepare filtered data
     */
    private void applyFilter() {
        String geneListText = geneListArea.getText().trim();
        if (geneListText.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneFilter.message.noGeneIds"), I18n.t("dialog.geneFilter.dialogTitle.noGeneIds"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        // Parse gene list
        Set<String> filterGenes = parseGeneList(geneListText);
        List<String> filterGenesList = new ArrayList<>(parseGeneListPreserveOrder(geneListText));
        if (filterGenes.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneFilter.message.noValidGenes"), I18n.t("dialog.geneFilter.dialogTitle.noValidGenes"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        // The gene/mRNA mapping comes from the annotation file. Load it once in the background;
        // the first search finishes after the reply, later searches use the cache.
        if (!annotationIndexAttempted) {
            loadAnnotationIndexThenFilter();
            return;
        }

        applyFilterWithIds(filterGenesList);
    }

    private void loadAnnotationIndexThenFilter() {
        if (annotationIndexLoading) {
            return;
        }
        annotationIndexLoading = true;
        applyFilterButton.setEnabled(false);
        statusLabel.setText(I18n.t("dialog.geneFilter.status.loadingIdMapping"));

        SwingWorker<GeneSetImportSupport.AnnotationIndex, Void> worker =
            new SwingWorker<GeneSetImportSupport.AnnotationIndex, Void>() {
                @Override
                protected GeneSetImportSupport.AnnotationIndex doInBackground() {
                    try {
                        return GeneSetImportSupport.loadAnnotationIndex(species);
                    } catch (Exception e) {
                        logger.warning("Gene/mRNA ID mapping unavailable: " + e.getMessage());
                        return null;
                    }
                }

                @Override
                protected void done() {
                    try {
                        annotationIndex = get();
                    } catch (Exception ignored) {
                        annotationIndex = null;
                    }
                    annotationIndexAttempted = true;
                    annotationIndexLoading = false;
                    applyFilterButton.setEnabled(true);
                    statusLabel.setText(I18n.t("common.ready"));
                    applyFilter();
                }
            };
        worker.execute();
    }

    /**
     * Filters the matrix after the IDs have been expanded to their gene and mRNA counterparts.
     * Each input ID contributes itself, its gene and the gene's transcripts, so a matrix that
     * stores mRNA IDs can be filtered with gene IDs and vice versa.
     */
    private void applyFilterWithIds(List<String> inputIds) {
        boolean includeMode = includeRadio.isSelected();
        boolean caseInsensitive = caseInsensitiveCheckBox.isSelected();
        boolean partialMatch = partialMatchCheckBox.isSelected();
        boolean preserveOrder = preserveOrderCheckBox.isSelected();

        Map<String, Set<String>> expansions = new LinkedHashMap<>();
        for (String inputId : inputIds) {
            expansions.put(inputId, expandInputId(inputId));
        }

        List<String> matrixGenes = Arrays.asList(matrix.getGeneIds());
        filteredGenes.clear();

        if (preserveOrder && includeMode) {
            // Preserve input order: all rows matching one input stay together, in matrix order.
            for (String inputGene : inputIds) {
                Set<String> expandedIds = expansions.get(inputGene);
                for (String matrixGene : matrixGenes) {
                    if (matchesExpanded(matrixGene, expandedIds, inputGene,
                            caseInsensitive, partialMatch)) {
                        filteredGenes.add(matrixGene);
                    }
                }
            }
        } else if (includeMode) {
            for (String matrixGene : matrixGenes) {
                if (matchesAnyExpansion(matrixGene, expansions, caseInsensitive, partialMatch)) {
                    filteredGenes.add(matrixGene);
                }
            }
        } else {
            for (String matrixGene : matrixGenes) {
                if (!matchesAnyExpansion(matrixGene, expansions, caseInsensitive, partialMatch)) {
                    filteredGenes.add(matrixGene);
                }
            }
        }

        if (filteredGenes.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneFilter.message.noMatches"), I18n.t("dialog.geneFilter.dialogTitle.noResults"),
                JOptionPane.INFORMATION_MESSAGE);
            statusLabel.setText(I18n.t("dialog.geneFilter.status.noMatch"));
            return;
        }

        boolean usedCounterpart = includeMode && !partialMatch
            && matchedOtherIdForm(inputIds, caseInsensitive);

        // Prepare filtered data (maintain order using LinkedHashMap)
        filteredData.clear();
        Map<String, Map<String, Double>> orderedFilteredData = new LinkedHashMap<>();
        for (String geneId : filteredGenes) {
            Map<String, Double> geneExpression = matrix.getGeneExpression(geneId);
            orderedFilteredData.put(geneId, new LinkedHashMap<>(geneExpression));
        }
        filteredData.putAll(orderedFilteredData);

        // Update the table with filtered data
        resultTable.setFilteredData(filteredGenes, filteredData, matrix.getSampleNames());

        statusLabel.setText(I18n.t(usedCounterpart
            ? "dialog.geneFilter.status.filterAppliedWithAliases"
            : "dialog.geneFilter.status.filterApplied", "count", filteredGenes.size()));
        heatmapButton.setEnabled(true);
        exportFilteredButton.setEnabled(true);
    }

    /** True when at least one kept matrix row is not literally one of the entered IDs. */
    private boolean matchedOtherIdForm(List<String> inputIds, boolean caseInsensitive) {
        for (String matrixGene : filteredGenes) {
            boolean direct = false;
            for (String inputId : inputIds) {
                boolean same = caseInsensitive
                    ? matrixGene.equalsIgnoreCase(inputId)
                    : matrixGene.equals(inputId);
                if (same) {
                    direct = true;
                    break;
                }
            }
            if (!direct) {
                return true;
            }
        }
        return false;
    }

    /** Input ID plus its gene and all of that gene's mRNA/transcript IDs. */
    private Set<String> expandInputId(String inputId) {
        Set<String> expandedIds = new LinkedHashSet<>();
        expandedIds.add(inputId);

        GeneSetImportSupport.AnnotationIndex index = annotationIndex;
        if (index == null) {
            return expandedIds;
        }

        String geneId = index.findCanonicalGeneId(inputId);
        if (hasText(geneId)) {
            expandedIds.add(geneId);
            expandedIds.addAll(index.getTranscriptsForGene(geneId));
        }

        String transcriptId = index.findCanonicalTranscriptId(inputId);
        if (hasText(transcriptId)) {
            expandedIds.add(transcriptId);
            String parentGeneId = index.getGeneIdForTranscript(transcriptId);
            if (hasText(parentGeneId)) {
                expandedIds.add(parentGeneId);
                expandedIds.addAll(index.getTranscriptsForGene(parentGeneId));
            }
        }

        return expandedIds;
    }

    private boolean matchesAnyExpansion(String matrixGene, Map<String, Set<String>> expansions,
                                        boolean caseInsensitive, boolean partialMatch) {
        for (Map.Entry<String, Set<String>> entry : expansions.entrySet()) {
            if (matchesExpanded(matrixGene, entry.getValue(), entry.getKey(),
                    caseInsensitive, partialMatch)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Exact/partial match against the expanded IDs, plus a normalized match that ignores
     * transcript/version suffixes for IDs the annotation does not list.
     */
    private boolean matchesExpanded(String matrixGene, Set<String> expandedIds, String inputGene,
                                    boolean caseInsensitive, boolean partialMatch) {
        if (matchesFilter(matrixGene, expandedIds, caseInsensitive, partialMatch)) {
            return true;
        }
        if (partialMatch) {
            return false;
        }
        String matrixBase = normalizeId(matrixGene, caseInsensitive);
        if (matrixBase.isEmpty()) {
            return false;
        }
        if (matrixBase.equals(normalizeId(inputGene, caseInsensitive))) {
            return true;
        }
        for (String expandedId : expandedIds) {
            if (matrixBase.equals(normalizeId(expandedId, caseInsensitive))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    /** Base ID with transcript/version suffixes removed, for gene/mRNA counterpart matching. */
    private static String normalizeId(String id, boolean caseInsensitive) {
        if (id == null) {
            return "";
        }
        String normalized = id.trim();
        normalized = normalized.replaceAll("(?i)\\.\\d+$", "");
        normalized = normalized.replaceAll("(?i)\\.t\\d+$", "");
        normalized = normalized.replaceAll("(?i)_t\\d+$", "");
        normalized = normalized.replaceAll("(?i)_transcript_\\d+$", "");
        normalized = normalized.replaceAll("(?i)-mrna-\\d+$", "");
        return caseInsensitive ? normalized.toUpperCase(Locale.ROOT) : normalized;
    }
    
    /**
     * Check if a gene matches the filter criteria
     */
    private boolean matchesFilter(String matrixGene, Set<String> filterGenes, boolean caseInsensitive, boolean partialMatch) {
        String geneToCheck = caseInsensitive ? matrixGene.toLowerCase() : matrixGene;
        
        for (String filterGene : filterGenes) {
            String filterToCheck = caseInsensitive ? filterGene.toLowerCase() : filterGene;
            
            if (partialMatch) {
                if (geneToCheck.contains(filterToCheck) || filterToCheck.contains(geneToCheck)) {
                    return true;
                }
            } else {
                if (geneToCheck.equals(filterToCheck)) {
                    return true;
                }
            }
        }
        return false;
    }
    
    /**
     * Parse gene list from text
     */
    private Set<String> parseGeneList(String text) {
        Set<String> genes = new LinkedHashSet<>();

        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String trimmedLine = line.trim();
            if (trimmedLine.isEmpty() || trimmedLine.startsWith("#")) {
                continue;
            }

            String[] tokens = trimmedLine.split("[\\s,;\\t]+");
            for (String token : tokens) {
                token = token.trim();
                if (!token.isEmpty()) {
                    genes.add(token);
                }
            }
        }
        
        return genes;
    }
    
    /**
     * Parse gene list from text preserving order
     */
    private List<String> parseGeneListPreserveOrder(String text) {
        List<String> genes = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String trimmedLine = line.trim();
            if (trimmedLine.isEmpty() || trimmedLine.startsWith("#")) {
                continue;
            }

            String[] tokens = trimmedLine.split("[\\s,;\\t]+");
            for (String token : tokens) {
                token = token.trim();
                if (!token.isEmpty() && !seen.contains(token)) {
                    genes.add(token);
                    seen.add(token);
                }
            }
        }
        
        return genes;
    }
    
    /**
     * Generate heatmap using HeatmapControl2
     */
    private void generateHeatmapFromFilter() {
        if (filteredData.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneFilter.message.noData"),
                I18n.t("dialog.geneFilter.dialogTitle.noData"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        try {
            // Create temporary matrix file for filtered genes
            File tempMatrixFile = createTempMatrixFileForHeatmap();
            
            // Use HeatmapControl2
            HeatmapControl2 heatmapControl = new HeatmapControl2();
            heatmapControl.setInFile(tempMatrixFile);
            
            // Show the heatmap directly without dialog
            heatmapControl.showMeTheHeatMap();
            
            // Clean up temp file after a delay
            javax.swing.Timer cleanupTimer = new javax.swing.Timer(30000, e -> {
                if (tempMatrixFile.exists()) {
                    tempMatrixFile.delete();
                }
            });
            cleanupTimer.setRepeats(false);
            cleanupTimer.start();
            
        } catch (Exception e) {
            logger.severe("Error generating heatmap: " + e.getMessage());
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneFilter.message.heatmapError", "error", e.getMessage()),
                I18n.t("dialog.geneFilter.dialogTitle.heatmapError"), JOptionPane.ERROR_MESSAGE);
        }
    }
    
    /**
     * Create temporary matrix file for heatmap visualization
     */
    private File createTempMatrixFileForHeatmap() throws Exception {
        File tempFile = File.createTempFile("gene_filter_heatmap_", ".tsv");
        
        try (PrintWriter writer = new PrintWriter(new FileWriter(tempFile))) {
            // Write header
            writer.print("Gene_ID");
            String[] sampleNames = matrix.getSampleNames();
            for (String sample : sampleNames) {
                writer.print("\t" + sample);
            }
            writer.println();
            
            // Write filtered gene data
            for (String geneId : filteredGenes) {
                writer.print(geneId);
                Map<String, Double> geneData = filteredData.get(geneId);
                for (String sample : sampleNames) {
                    Double value = geneData.get(sample);
                    writer.print("\t" + (value != null ? value : 0.0));
                }
                writer.println();
            }
        }
        
        logger.info("Created temporary heatmap matrix file: " + tempFile.getAbsolutePath() + 
                   " with " + filteredGenes.size() + " genes");
        return tempFile;
    }
    
    /**
     * Export filtered data to file
     */
    private void exportFilteredData() {
        if (filteredData.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.geneFilter.message.noData"),
                I18n.t("dialog.geneFilter.dialogTitle.noData"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            I18n.t("dialog.geneFilter.filter.tsv"), "tsv"));
        fileChooser.setSelectedFile(new File(matrix.getName().replaceAll("\\s+", "_") + "_filtered.tsv"));
        
        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = fileChooser.getSelectedFile();
            if (!file.getName().endsWith(".tsv")) {
                file = new File(file.getAbsolutePath() + ".tsv");
            }
            
            try {
                exportFilteredToFile(file);
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.geneFilter.message.exported", "path", file.getAbsolutePath()),
                    I18n.t("dialog.geneFilter.dialogTitle.exportComplete"), JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception e) {
                logger.warning("Export error: " + e.getMessage());
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.geneFilter.message.exportError", "error", e.getMessage()),
                    I18n.t("dialog.geneFilter.dialogTitle.exportError"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    /**
     * Export filtered data to file
     */
    private void exportFilteredToFile(File file) throws Exception {
        try (PrintWriter writer = new PrintWriter(new FileWriter(file))) {
            // Write header
            writer.print("Gene_ID");
            String[] sampleNames = matrix.getSampleNames();
            for (String sample : sampleNames) {
                writer.print("\t" + sample);
            }
            writer.println();
            
            // Write filtered data
            for (String geneId : filteredGenes) {
                writer.print(geneId);
                Map<String, Double> geneData = filteredData.get(geneId);
                for (String sample : sampleNames) {
                    Double value = geneData.get(sample);
                    writer.print("\t" + (value != null ? value : 0.0));
                }
                writer.println();
            }
        }
        
        logger.info("Exported filtered data: " + filteredGenes.size() + " genes to " + file.getAbsolutePath());
    }

    private void refreshImportGeneSetOptions() {
        availableGeneSetFiles = GeneSetImportSupport.loadAvailableSetFiles(species);

        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement(availableGeneSetFiles.isEmpty()
            ? I18n.t("dialog.geneFilter.placeholder.importGeneSetNoSets")
            : I18n.t("dialog.geneFilter.placeholder.importGeneSet"));
        for (File geneSetFile : availableGeneSetFiles) {
            model.addElement(GeneSetImportSupport.buildImportLabel(geneSetFile));
        }

        importGeneSetComboBox.setModel(model);
        importGeneSetComboBox.setSelectedIndex(0);
        importGeneSetComboBox.setEnabled(!availableGeneSetFiles.isEmpty());
    }

    private void importSelectedGeneSet() {
        int selectedIndex = importGeneSetComboBox.getSelectedIndex();
        if (selectedIndex <= 0) {
            return;
        }

        int fileIndex = selectedIndex - 1;
        if (fileIndex < 0 || fileIndex >= availableGeneSetFiles.size()) {
            importGeneSetComboBox.setSelectedIndex(0);
            return;
        }

        File selectedFile = availableGeneSetFiles.get(fileIndex);
        importGeneSetComboBox.setEnabled(false);
        statusLabel.setText(I18n.t("dialog.geneFilter.status.importing",
            "name", GeneSetFileSupport.extractDisplayName(selectedFile)));

        SwingWorker<GeneSetImportSupport.ImportedGeneSet, Void> worker =
            new SwingWorker<GeneSetImportSupport.ImportedGeneSet, Void>() {
                @Override
                protected GeneSetImportSupport.ImportedGeneSet doInBackground() throws Exception {
                    return GeneSetImportSupport.importIds(species, selectedFile, GeneSetImportSupport.OutputIdType.GENE);
                }

                @Override
                protected void done() {
                    importGeneSetComboBox.setEnabled(!availableGeneSetFiles.isEmpty());
                    importGeneSetComboBox.setSelectedIndex(0);

                    try {
                        GeneSetImportSupport.ImportedGeneSet importedGeneSet = get();
                        List<String> importedIds = importedGeneSet.getIds();
                        geneListArea.setText(String.join("\n", importedIds));
                        geneListArea.setCaretPosition(0);

                        String sourceType = importedGeneSet.getSetKind() == GeneSetFileSupport.SetKind.REGION
                            ? I18n.t("dialog.geneFilter.label.regionSet")
                            : I18n.t("dialog.geneFilter.label.geneSet");
                        statusLabel.setText(I18n.t("dialog.geneFilter.status.imported",
                            "count", importedIds.size(),
                            "type", importedGeneSet.getOutputIdType().getDisplayName().toLowerCase(),
                            "source", sourceType));
                    } catch (Exception ex) {
                        Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null
                            ? ex.getCause()
                            : ex;

                        String message = cause.getMessage() != null ? cause.getMessage()
                            : I18n.t("dialog.geneFilter.message.unknownError");
                        statusLabel.setText(I18n.t("dialog.geneFilter.status.importFailed"));

                        int messageType = cause instanceof GeneSetImportSupport.NoGeneFoundException
                            ? JOptionPane.INFORMATION_MESSAGE
                            : JOptionPane.ERROR_MESSAGE;

                        JOptionPane.showMessageDialog(
                            GeneFilterDialog.this,
                            I18n.t("dialog.geneFilter.message.importFailed", "error", message),
                            I18n.t("dialog.geneFilter.dialogTitle.importFailed"),
                            messageType
                        );
                    }
                }
            };

        worker.execute();
    }

    /**
     * Clear all inputs and results
     */
    private void clearAll() {
        geneListArea.setText(I18n.t("dialog.geneFilter.placeholder.geneInput"));
        resultTable.setData(new ArrayList<>()); // Clear table data
        filteredGenes.clear();
        filteredData.clear();
        
        heatmapButton.setEnabled(false);
        exportFilteredButton.setEnabled(false);
        statusLabel.setText(I18n.t("common.ready"));
    }
}
