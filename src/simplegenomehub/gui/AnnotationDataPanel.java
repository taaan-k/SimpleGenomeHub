/*
 * Annotation Data Management Panel
 * Displays and manages imported functional annotations
 */
package simplegenomehub.gui;

import simplegenomehub.model.*;
import simplegenomehub.model.GeneAnnotationData.AnnotationType;
import simplegenomehub.model.GeneAnnotationData.GeneAnnotation;
import simplegenomehub.util.fileio.GeneSetSupport;
import simplegenomehub.i18n.I18n;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import javax.swing.table.TableModel;
import javax.swing.DefaultListSelectionModel;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.logging.Logger;
import java.awt.datatransfer.StringSelection;
import java.awt.Toolkit;

/**
 * Panel for managing functional annotation data
 * 
 * @author SimpleGenomeHub
 */
public class AnnotationDataPanel extends JDialog {
    
    private static final Logger logger = Logger.getLogger(AnnotationDataPanel.class.getName());
    
    private SpeciesInfo targetSpecies;
    private GeneAnnotationData annotationData;
    
    // UI Components
    private JTable annotationTable;
    private MetadataDrivenTableModel tableModel;
    private MixedAnnotationTableModel mixedTableModel;
    private JLabel instructionLabel;
    private JLabel typeFilterLabel;
    private JComboBox<AnnotationType> typeFilterCombo;
    private JTextArea geneIdArea;
    private JCheckBox partialMatchCheckbox;
    private JButton showButton;
    private JButton clearFiltersButton;
    private JComboBox<String> geneSetCombo;
    private List<File> geneSetFiles = Collections.emptyList();
    private boolean adjustingGeneSetSelection = false;
    private boolean suppressFilterEvents = false;
    private GeneSetImportSupport.AnnotationIndex annotationIndexCache;
    private Set<String> appliedGeneIds = Collections.emptySet();
    private boolean appliedPartialMatch = false;
    private List<GeneAnnotation> allAnnotationsCache;
    private boolean isTypeSpecificView = false;
    private AnnotationType specificType = null;
    private JTextArea detailsArea;
    private JButton deleteButton;
    private JButton deleteAllButton;
    private JButton editButton;
    private JButton exportButton;
    private JButton statisticsButton;
    private JButton refreshButton;
    private JButton importMoreButton;
    private JLabel statusLabel;
    private JSplitPane splitPane;
    
    private static final String[] MIXED_VIEW_COLUMNS = {
        "Gene ID", "Type", "Annotation ID", "Term", "Description"
    };
    
    /**
     * Constructor
     */
    public AnnotationDataPanel(Window parent, SpeciesInfo species) {
        super(parent, I18n.t("dialog.annotationData.windowTitle", "name", species.getSpeciesName()),
                ModalityType.MODELESS);
        this.targetSpecies = species;
        this.annotationData = species.getFunctionalAnnotations();
        
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        refreshData();
        
        setSize(900, 600);
        setLocationRelativeTo(parent);
        // Keep the details pane visible after the taller filter block is laid out.
        SwingUtilities.invokeLater(() -> {
            if (splitPane != null) {
                splitPane.setDividerLocation(0.65);
            }
        });
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }
    
    /**
     * Set initial type filter (called from AnnotationTypeSelectionDialog)
     */
    public void setInitialTypeFilter(AnnotationType type) {
        if (type != null) {
            this.isTypeSpecificView = true;
            this.specificType = type;
            
            suppressFilterEvents = true;
            try {
                typeFilterCombo.setSelectedItem(type);
            } finally {
                suppressFilterEvents = false;
            }
            
            // Refresh data immediately with the correct type context
            refreshData();
            
            // Update window title to reflect the filter
            setTitle(I18n.t("dialog.annotationData.windowTitleFiltered",
                    "name", targetSpecies.getSpeciesName(), "type", type.getShortName()));
            
            // Simplify interface for single type view
            simplifyInterfaceForSingleType();
        }
    }
    
    /**
     * Simplify interface when viewing only one annotation type
     */
    private void simplifyInterfaceForSingleType() {
        if (isTypeSpecificView && specificType != null) {
            // Hide only the type controls; Show stays because it applies the gene ID list.
            typeFilterLabel.setVisible(false);
            typeFilterCombo.setVisible(false);

            showButton.setToolTipText(I18n.t("dialog.annotationData.tip.showFiltered",
                "type", specificType.getShortName()));

            updateInstructionForSingleType();
            updateClearFiltersButton();

            // Force revalidate to ensure UI updates are visible
            SwingUtilities.invokeLater(() -> {
                revalidate();
                repaint();
            });
        }
    }
    
    /**
     * Update instruction text for single type view
     */
    private void updateInstructionForSingleType() {
        if (specificType != null && instructionLabel != null) {
            instructionLabel.setText(I18n.t("dialog.annotationData.instructions.singleType",
                "description", specificType.getDescription(),
                "type", specificType.getShortName(),
                "name", targetSpecies.getSpeciesName()));
        }
    }
    
    /**
     * Update Clear All Filters button for single type view
     */
    private void updateClearFiltersButton() {
        if (isTypeSpecificView && specificType != null) {
            clearFiltersButton.setText(I18n.t("dialog.annotationData.button.clearGeneFilters"));
            clearFiltersButton.setToolTipText(I18n.t("dialog.annotationData.tip.clearGeneFilters",
                                            "type", specificType.getShortName()));
        }
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        // Table for annotations
        // Table will be initialized when data is loaded
        annotationTable = new JTable();
        annotationTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        annotationTable.setAutoCreateRowSorter(true);
        
        // Enhanced table selection and interaction similar to BlastResultsPanel
        annotationTable.setRowSelectionAllowed(true);
        annotationTable.setColumnSelectionAllowed(true);
        annotationTable.setCellSelectionEnabled(true);
        annotationTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        annotationTable.getColumnModel().setSelectionModel(new DefaultListSelectionModel());
        annotationTable.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        
        annotationTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        
        // Set light blue selection colors for better visibility
        annotationTable.setSelectionBackground(new Color(230, 240, 255)); // Light blue
        annotationTable.setSelectionForeground(Color.BLACK);
        
        // Enable focus and keyboard navigation
        annotationTable.setFocusable(true);
        annotationTable.setRequestFocusEnabled(true);
        
        // Add context menu for right-click operations
        setupTableContextMenu();
        
        // Column widths will be set dynamically based on actual data structure
        
        // Filter components
        typeFilterLabel = new JLabel(I18n.t("dialog.annotationData.label.annotationType"));
        typeFilterCombo = new JComboBox<>();
        typeFilterCombo.addItem(null); // rendered as "All Types"
        for (AnnotationType type : AnnotationType.values()) {
            typeFilterCombo.addItem(type);
        }
        typeFilterCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(I18n.t("dialog.annotationData.label.allTypes"));
                } else if (value instanceof AnnotationType) {
                    setText(((AnnotationType) value).getShortName());
                }
                return this;
            }
        });
        typeFilterCombo.setToolTipText(I18n.t("dialog.annotationData.tip.typeFilter"));
        SimpleGenomeHubUi.setComboBoxMinimumWidth(typeFilterCombo, 150);

        // One gene ID list; typing no longer triggers a whole-table scan.
        geneIdArea = new JTextArea(5, 40);
        geneIdArea.setToolTipText(I18n.t("dialog.annotationData.tip.geneIdInput"));
        geneIdArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        geneIdArea.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));

        partialMatchCheckbox = new JCheckBox(I18n.t("dialog.annotationData.check.partialMatch"));
        partialMatchCheckbox.setToolTipText(I18n.t("dialog.annotationData.tip.partialMatch"));
        partialMatchCheckbox.setSelected(false);

        showButton = new JButton(I18n.t("dialog.annotationData.button.show"));
        showButton.setToolTipText(I18n.t("dialog.annotationData.tip.show"));

        clearFiltersButton = new JButton(I18n.t("dialog.annotationData.button.clearAllFilters"));
        clearFiltersButton.setToolTipText(I18n.t("dialog.annotationData.tip.clearAllFilters"));

        geneSetCombo = new JComboBox<>();
        geneSetCombo.setToolTipText(I18n.t("dialog.annotationData.tip.geneSet"));
        SimpleGenomeHubUi.setComboBoxMinimumWidth(geneSetCombo, 190);
        
        // Details area
        detailsArea = new JTextArea(6, 40);
        detailsArea.setEditable(false);
        detailsArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);
        detailsArea.setBackground(new Color(248, 248, 248));
        
        // Action buttons
        deleteButton = new JButton(I18n.t("dialog.annotationData.button.deleteSelected"));
        deleteButton.setToolTipText(I18n.t("dialog.annotationData.tip.deleteSelected"));
        deleteAllButton = new JButton(I18n.t("dialog.annotationData.button.deleteAllType"));
        deleteAllButton.setToolTipText(I18n.t("dialog.annotationData.tip.deleteAllType"));
        exportButton = new JButton(I18n.t("dialog.annotationData.button.export"));
        statisticsButton = new JButton(I18n.t("dialog.annotationData.button.statistics"));
        refreshButton = new JButton(I18n.t("common.refresh"));
        importMoreButton = new JButton(I18n.t("dialog.annotationData.button.importMore"));
        
        // Add edit button
        editButton = new JButton(I18n.t("dialog.annotationData.button.editSelected"));
        editButton.setEnabled(false);
        editButton.setToolTipText(I18n.t("dialog.annotationData.tip.editSelected"));
        
        deleteButton.setEnabled(false);
        
        // Status label
        statusLabel = new JLabel(I18n.t("common.ready"));
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setLayout(new BorderLayout(10, 10));
        
        // Top: Instructions and filters
        JPanel topPanel = new JPanel(new BorderLayout());
        
        instructionLabel = new JLabel(I18n.t("dialog.annotationData.instructions.allTypes",
            "name", targetSpecies.getSpeciesName()));
        instructionLabel.setBorder(BorderFactory.createEmptyBorder(10, 10, 5, 10));
        topPanel.add(instructionLabel, BorderLayout.NORTH);
        
        JPanel filterPanel = new JPanel(new BorderLayout(0, 6));
        filterPanel.setBorder(new TitledBorder(I18n.t("dialog.annotationData.section.filters")));
        
        // Row 1: type and Partial Match on the left; Show fills the remaining width.
        JPanel typeOptionsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        typeOptionsPanel.add(typeFilterLabel);
        typeOptionsPanel.add(typeFilterCombo);
        typeOptionsPanel.add(Box.createHorizontalStrut(10));
        typeOptionsPanel.add(partialMatchCheckbox);

        JPanel firstRow = new JPanel(new BorderLayout(8, 0));
        firstRow.add(typeOptionsPanel, BorderLayout.WEST);
        firstRow.add(showButton, BorderLayout.CENTER);
        
        // Row 2: gene ID list on the left; Gene Set selector and Clear on the right.
        JPanel geneFilterPanel = new JPanel(new BorderLayout(8, 0));
        JScrollPane geneIdScrollPane = new JScrollPane(geneIdArea);
        geneIdScrollPane.setPreferredSize(new Dimension(620, 92));
        geneFilterPanel.add(geneIdScrollPane, BorderLayout.CENTER);
        
        JPanel geneSetPanel = new JPanel();
        geneSetPanel.setLayout(new BoxLayout(geneSetPanel, BoxLayout.Y_AXIS));
        geneSetPanel.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
        
        JLabel geneSetLabel = new JLabel(I18n.t("dialog.annotationData.label.geneSet"));
        geneSetLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        geneSetCombo.setAlignmentX(Component.LEFT_ALIGNMENT);
        geneSetCombo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        clearFiltersButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        clearFiltersButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        
        geneSetPanel.add(geneSetLabel);
        geneSetPanel.add(Box.createVerticalStrut(2));
        geneSetPanel.add(geneSetCombo);
        geneSetPanel.add(Box.createVerticalStrut(4));
        geneSetPanel.add(clearFiltersButton);
        geneSetPanel.add(Box.createVerticalGlue());
        geneFilterPanel.add(geneSetPanel, BorderLayout.EAST);
        
        filterPanel.add(firstRow, BorderLayout.NORTH);
        filterPanel.add(geneFilterPanel, BorderLayout.CENTER);
        
        topPanel.add(filterPanel, BorderLayout.CENTER);
        add(topPanel, BorderLayout.NORTH);
        
        // Center: Split pane with table and details
        splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        splitPane.setResizeWeight(0.65);
        SimpleGenomeHubUi.styleSplitPane(splitPane);
        
        // Top part: annotation table
        JPanel tablePanel = new JPanel(new BorderLayout());
        tablePanel.setBorder(new TitledBorder(I18n.t("dialog.annotationData.section.annotations")));
        
        JScrollPane tableScrollPane = new JScrollPane(annotationTable);
        tableScrollPane.setPreferredSize(new Dimension(850, 300));
        tablePanel.add(tableScrollPane, BorderLayout.CENTER);
        
        splitPane.setTopComponent(tablePanel);
        
        // Bottom part: details
        JPanel detailsPanel = new JPanel(new BorderLayout());
        detailsPanel.setBorder(new TitledBorder(I18n.t("dialog.annotationData.section.details")));
        
        JScrollPane detailsScrollPane = new JScrollPane(detailsArea);
        detailsPanel.add(detailsScrollPane, BorderLayout.CENTER);
        
        splitPane.setBottomComponent(detailsPanel);
        
        add(splitPane, BorderLayout.CENTER);
        
        // Bottom: Controls and status
        JPanel bottomPanel = new JPanel(new BorderLayout());
        
        // Button panel
        JPanel buttonPanel = new JPanel(new FlowLayout());
        buttonPanel.add(importMoreButton);
        buttonPanel.add(editButton);
        buttonPanel.add(deleteButton);
        buttonPanel.add(deleteAllButton);
        buttonPanel.add(exportButton);
        buttonPanel.add(statisticsButton);
        buttonPanel.add(refreshButton);
        
        bottomPanel.add(buttonPanel, BorderLayout.CENTER);
        bottomPanel.add(statusLabel, BorderLayout.SOUTH);
        
        add(bottomPanel, BorderLayout.SOUTH);
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        // Table selection listener
        annotationTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateSelectionDetails();
                boolean hasSelection = annotationTable.getSelectedRow() != -1;
                deleteButton.setEnabled(hasSelection);
                editButton.setEnabled(hasSelection);
                
                if (hasSelection) {
                    statusLabel.setText(I18n.t("dialog.annotationData.status.rowSelected"));
                } else {
                    statusLabel.setText(I18n.t("dialog.annotationData.status.selectRow"));
                }
            }
        });
        
        // Filters: typing never re-queries the whole table; Show applies the gene ID list.
        typeFilterCombo.addActionListener(e -> {
            if (!suppressFilterEvents) {
                applyFilters();
            }
        });
        partialMatchCheckbox.addActionListener(e -> {
            if (!suppressFilterEvents) {
                applyFilters();
            }
        });
        showButton.addActionListener(e -> applyFilters());
        clearFiltersButton.addActionListener(e -> clearAllFilters());
        geneSetCombo.addActionListener(e -> loadSelectedGeneSetIntoFilter());
        geneIdArea.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER && (e.isControlDown() || e.isMetaDown())) {
                    e.consume();
                    applyFilters();
                }
            }
        });
        
        // Add column selection listener for enhanced interaction
        annotationTable.getColumnModel().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateSelectionDetails();
            }
        });
        
        // Button listeners
        editButton.addActionListener(e -> editSelectedAnnotation());
        deleteButton.addActionListener(e -> deleteSelectedAnnotation());
        deleteAllButton.addActionListener(e -> deleteAllAnnotationsOfType());
        exportButton.addActionListener(e -> exportAnnotations());
        statisticsButton.addActionListener(e -> showStatistics());
        refreshButton.addActionListener(e -> refreshData());
        importMoreButton.addActionListener(e -> importMoreAnnotations());
    }
    
    /**
     * Refresh annotation data
     */
    /**
     * Initialize table with metadata-driven model for specific type
     */
    private void initializeTableForType(AnnotationType type) {
        if (type == null || targetSpecies == null) {
            return;
        }
        
        // Get type-specific directory and files
        File typeDir = targetSpecies.getAnnotationTypeDirectory(type);
        if (typeDir == null || !typeDir.exists()) {
            logger.warning("No directory found for annotation type: " + type.getShortName());
            clearTable();
            return;
        }
        
        File dataFile = new File(typeDir, type.getShortName() + ".tsv");
        if (!dataFile.exists()) {
            logger.warning("No data file found for annotation type: " + type.getShortName());
            clearTable();
            return;
        }
        
        // Load or create metadata
        AnnotationMetadata metadata = targetSpecies.getAnnotationMetadata(type);
        if (metadata == null) {
            // Try to load metadata from file
            if (!targetSpecies.loadAnnotationMetadata(type)) {
                // Generate metadata on-the-fly
                logger.info("Generating metadata for " + type.getShortName());
                metadata = AnnotationMetadata.analyzeFile(dataFile, type);
                targetSpecies.setAnnotationMetadata(type, metadata);
            } else {
                metadata = targetSpecies.getAnnotationMetadata(type);
            }
        }
        
        // Create new table model
        tableModel = new MetadataDrivenTableModel(metadata, type, dataFile);
        annotationTable.setModel(tableModel);
        
        // Set up table appearance
        setupTableForMetadataModel();
        
        // Load data
        tableModel.loadData();
        
        logger.info("Initialized table for " + type.getShortName() + " with " + 
                   tableModel.getColumnCount() + " columns, " + 
                   tableModel.getRowCount() + " rows");
    }
    
    /**
     * Setup table appearance for metadata-driven model
     */
    private void setupTableForMetadataModel() {
        // Set up auto-resize and column widths
        annotationTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        
        // Adjust column widths based on column count and content
        SwingUtilities.invokeLater(() -> {
            adjustColumnWidthsForCurrentModel();
        });
        
        // Update row sorter
        annotationTable.setAutoCreateRowSorter(true);
        
        // Set selection colors
        annotationTable.setSelectionBackground(new Color(230, 240, 255));
        annotationTable.setSelectionForeground(Color.BLACK);
    }
    
    /**
     * Adjust column widths based on metadata and content
     */
    private void adjustColumnWidthsForMetadata() {
        adjustColumnWidthsForCurrentModel();
    }
    
    /**
     * Adjust column widths for the currently active table model
     */
    private void adjustColumnWidthsForCurrentModel() {
        if (annotationTable == null || annotationTable.getColumnCount() == 0) {
            return;
        }
        
        int columnCount = annotationTable.getColumnCount();
        
        // Get available width
        int availableWidth = annotationTable.getParent() != null ? 
            annotationTable.getParent().getWidth() - 50 : 800;
        
        if (columnCount <= 4) {
            // Standard layout for small number of columns
            if (columnCount >= 1) annotationTable.getColumnModel().getColumn(0).setPreferredWidth(120); // Gene ID
            if (columnCount >= 2) {
                int remainingWidth = availableWidth - 120;
                int columnWidth = remainingWidth / (columnCount - 1);
                for (int i = 1; i < columnCount; i++) {
                    annotationTable.getColumnModel().getColumn(i).setPreferredWidth(Math.max(100, columnWidth));
                }
            }
        } else {
            // Dynamic layout for many columns
            int baseWidth = Math.max(80, availableWidth / columnCount);
            
            for (int i = 0; i < columnCount; i++) {
                if (i == 0) {
                    // Gene ID column - fixed width
                    annotationTable.getColumnModel().getColumn(i).setPreferredWidth(120);
                } else {
                    // Other columns - distribute space
                    annotationTable.getColumnModel().getColumn(i).setPreferredWidth(baseWidth);
                }
            }
        }
        
        // Enable horizontal scrolling for many columns
        if (columnCount > 6) {
            annotationTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        }
    }
    
    /**
     * Clear table when no data is available
     */
    private void clearTable() {
        if (tableModel != null) {
            tableModel.clear();
        } else if (mixedTableModel != null) {
            mixedTableModel.setAnnotations(Collections.emptyList());
        } else {
            // Create empty model
            annotationTable.setModel(new javax.swing.table.DefaultTableModel());
        }
    }
    
    private void refreshData() {
        allAnnotationsCache = null;
        refreshGeneSetOptions();

        if (isTypeSpecificView && specificType != null) {
            // Refresh specific type view using metadata-driven approach
            initializeTableForType(specificType);
        } else {
            initializeMixedTable();
        }
        applyFilters();
    }
    
    /**
     * Initialize the real mixed annotation table that combines all available types
     */
    private void initializeMixedTable() {
        if (!ensureAnnotationDataLoaded()) {
            logger.info("No annotation data available for mixed view: " + targetSpecies.getSpeciesName());
            clearTable();
            return;
        }
        
        tableModel = null;
        if (mixedTableModel == null) {
            mixedTableModel = new MixedAnnotationTableModel();
        }
        
        annotationTable.setModel(mixedTableModel);
        annotationTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        annotationTable.setAutoCreateRowSorter(true);
        SwingUtilities.invokeLater(this::adjustColumnWidthsForCurrentModel);
    }
    
    /**
     * Ensure the full annotation dataset is loaded in memory for mixed view filtering
     */
    private boolean ensureAnnotationDataLoaded() {
        if (annotationData != null && annotationData.getAnnotatedGenes() > 0) {
            return true;
        }
        
        if (targetSpecies == null) {
            return false;
        }
        
        targetSpecies.loadFunctionalAnnotations();
        annotationData = targetSpecies.getFunctionalAnnotations();
        
        if (annotationData != null && annotationData.getAnnotatedGenes() > 0) {
            return true;
        }
        
        GeneAnnotationData loadedData = new GeneAnnotationData(
            targetSpecies.getSpeciesDirectoryName() + "_annotations",
            targetSpecies.getSpeciesName() + " Annotations");
        boolean loadedAny = false;
        
        for (AnnotationType type : targetSpecies.getAvailableAnnotationTypes()) {
            File dataFile = getAnnotationDataFile(type);
            if (dataFile == null || !dataFile.exists()) {
                continue;
            }
            
            boolean loaded = loadAnnotationsForType(loadedData, type, dataFile);
            loadedAny = loadedAny || loaded;
        }
        
        if (loadedAny) {
            annotationData = loadedData;
            targetSpecies.setFunctionalAnnotations(loadedData);
        }
        
        return loadedAny;
    }
    
    /**
     * Resolve the data file for a specific annotation type
     */
    private File getAnnotationDataFile(AnnotationType type) {
        File typeDir = targetSpecies.getAnnotationTypeDirectory(type);
        if (typeDir != null) {
            File typeFile = new File(typeDir, type.getShortName() + ".tsv");
            if (typeFile.exists()) {
                return typeFile;
            }
        }
        
        File functionalDir = targetSpecies.getFunctionalAnnotationDir();
        if (functionalDir != null) {
            File legacyFile = new File(functionalDir, type.getShortName() + ".tsv");
            if (legacyFile.exists()) {
                return legacyFile;
            }
        }
        
        return null;
    }
    
    /**
     * Load one annotation type into an in-memory GeneAnnotationData container
     */
    private boolean loadAnnotationsForType(GeneAnnotationData targetData, AnnotationType type, File dataFile) {
        switch (type) {
            case GO:
                return targetData.loadGOAnnotations(dataFile);
            case KEGG:
                return targetData.loadKEGGAnnotations(dataFile);
            case INTERPRO:
            case PFAM:
            case CUSTOM:
                return targetData.loadCustomAnnotations(dataFile, type);
            default:
                return false;
        }
    }
    
    /**
     * Get all annotations as a flat list
     */
    private java.util.List<GeneAnnotation> getAllAnnotations() {
        if (allAnnotationsCache != null) {
            return allAnnotationsCache;
        }
        
        java.util.List<GeneAnnotation> allAnnotations = new ArrayList<>();
        
        if (!ensureAnnotationDataLoaded()) {
            return allAnnotations;
        }
        
        for (AnnotationType type : AnnotationType.values()) {
            Set<String> genes = annotationData.getAnnotatedGenes(type);
            for (String geneId : genes) {
                java.util.List<GeneAnnotation> geneAnnotations = annotationData.getGeneAnnotations(geneId, type);
                allAnnotations.addAll(geneAnnotations);
            }
        }
        
        allAnnotations.sort(Comparator
            .comparing((GeneAnnotation annotation) -> safeLower(annotation.getGeneId()))
            .thenComparing(annotation -> annotation.getType() != null ? annotation.getType().getShortName() : "")
            .thenComparing(annotation -> safeLower(getDisplayAnnotationId(annotation))));
        
        allAnnotationsCache = allAnnotations;
        return allAnnotationsCache;
    }
    
    /**
     * Apply filters to the table
     */
    private void applyFilters() {
        appliedGeneIds = getGeneFilterIds();
        appliedPartialMatch = partialMatchCheckbox.isSelected();
        
        if (isTypeSpecificView && specificType != null) {
            // For specific type view, use metadata-driven filtering
            applyFiltersToMetadataModel();
        } else {
            // For mixed view, filter the combined mixed table
            applyMixedViewFilters();
        }
        updateStatusLabel();
    }
    
    /**
     * Apply filters to metadata-driven table model
     */
    private void applyFiltersToMetadataModel() {
        if (tableModel == null) {
            return;
        }
        
        if (!appliedGeneIds.isEmpty()) {
            tableModel.filterByGenes(appliedGeneIds, appliedPartialMatch);
        } else {
            // No filter - reload all data
            tableModel.loadData();
        }
    }
    
    /**
     * Apply filters for mixed annotation view
     */
    private void applyMixedViewFilters() {
        if (!ensureAnnotationDataLoaded()) {
            return;
        }
        
        if (mixedTableModel == null || annotationTable.getModel() != mixedTableModel) {
            initializeMixedTable();
        }
        
        AnnotationType selectedType = (AnnotationType) typeFilterCombo.getSelectedItem();
        Set<String> requested = new HashSet<>();
        for (String geneId : appliedGeneIds) {
            requested.add(geneId.toLowerCase(Locale.ROOT));
        }
        boolean hasGeneFilter = !requested.isEmpty();
        
        java.util.List<GeneAnnotation> filteredAnnotations = new ArrayList<>();
        for (GeneAnnotation annotation : getAllAnnotations()) {
            // Type filter
            if (selectedType != null && annotation.getType() != selectedType) {
                continue;
            }
            
            // Gene ID list filter
            if (hasGeneFilter) {
                String lowerGeneId = safeLower(annotation.getGeneId());
                if (appliedPartialMatch) {
                    boolean matches = false;
                    for (String term : requested) {
                        if (lowerGeneId.contains(term)) {
                            matches = true;
                            break;
                        }
                    }
                    if (!matches) {
                        continue;
                    }
                } else if (!requested.contains(lowerGeneId)) {
                    continue;
                }
            }
            
            filteredAnnotations.add(annotation);
        }
        
        if (mixedTableModel != null) {
            mixedTableModel.setAnnotations(filteredAnnotations);
        }
    }
    
    /**
     * Clear all applied filters (but preserve the type in single-type view)
     */
    private void clearAllFilters() {
        suppressFilterEvents = true;
        try {
            if (!isTypeSpecificView) {
                typeFilterCombo.setSelectedIndex(0); // "All Types"
            }
            geneIdArea.setText("");
            partialMatchCheckbox.setSelected(false);
        } finally {
            suppressFilterEvents = false;
        }
        
        applyFilters();
        
        // Update status message based on view mode
        if (isTypeSpecificView && specificType != null) {
            statusLabel.setText(I18n.t("dialog.annotationData.status.filtersClearedSingleType",
                "type", specificType.getShortName()));
        } else {
            statusLabel.setText(I18n.t("dialog.annotationData.status.allFiltersCleared"));
        }
    }
    
    /**
     * Read the gene ID list, ignoring blank lines and case-insensitive duplicates.
     */
    private Set<String> getGeneFilterIds() {
        LinkedHashSet<String> geneIds = new LinkedHashSet<>();
        Set<String> seenLower = new HashSet<>();
        String text = geneIdArea.getText();
        
        if (text == null || text.trim().isEmpty()) {
            return geneIds;
        }
        
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String line : lines) {
            String[] parts = line.split(",");
            for (String part : parts) {
                String geneId = part.trim();
                if (geneId.isEmpty() || geneId.startsWith("#")) {
                    continue;
                }
                if (seenLower.add(geneId.toLowerCase(Locale.ROOT))) {
                    geneIds.add(geneId);
                }
            }
        }
        
        return geneIds;
    }
    
    /**
     * Refresh the Gene Set selector from the species' GeneSet directory.
     */
    private void refreshGeneSetOptions() {
        if (geneSetCombo == null) {
            return;
        }
        
        geneSetFiles = GeneSetSupport.listGeneSetFiles(
            targetSpecies != null ? targetSpecies.getGeneSetDir() : null);
        
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement(geneSetFiles.isEmpty()
            ? I18n.t("dialog.annotationData.placeholder.noGeneSets")
            : I18n.t("dialog.annotationData.placeholder.geneSet"));
        for (File geneSetFile : geneSetFiles) {
            model.addElement(GeneSetSupport.extractDisplayName(geneSetFile));
        }
        
        adjustingGeneSetSelection = true;
        try {
            geneSetCombo.setModel(model);
            geneSetCombo.setSelectedIndex(0);
            geneSetCombo.setEnabled(!geneSetFiles.isEmpty());
        } finally {
            adjustingGeneSetSelection = false;
        }
    }
    
    /**
     * Replace the gene ID list with the gene IDs of the selected Gene Set.
     */
    private void loadSelectedGeneSetIntoFilter() {
        if (adjustingGeneSetSelection || geneSetCombo == null) {
            return;
        }
        
        int selectedIndex = geneSetCombo.getSelectedIndex();
        if (selectedIndex <= 0 || selectedIndex - 1 >= geneSetFiles.size()) {
            return;
        }
        
        final File geneSetFile = geneSetFiles.get(selectedIndex - 1);
        final String displayName = GeneSetSupport.extractDisplayName(geneSetFile);
        
        geneSetCombo.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        statusLabel.setText(I18n.t("dialog.annotationData.status.loadingGeneSet", "name", displayName));
        
        new SwingWorker<GeneSetLoadResult, Void>() {
            @Override
            protected GeneSetLoadResult doInBackground() throws Exception {
                List<String> rawIds = GeneSetSupport.parseIds(GeneSetSupport.readContent(geneSetFile));
                if (annotationIndexCache == null) {
                    annotationIndexCache = GeneSetImportSupport.loadAnnotationIndex(targetSpecies);
                }
                
                LinkedHashSet<String> geneIds = new LinkedHashSet<>();
                Set<String> seenLower = new HashSet<>();
                int resolvedInputs = 0;
                for (String rawId : rawIds) {
                    String geneId = annotationIndexCache.findCanonicalGeneId(rawId);
                    if (geneId == null || geneId.trim().isEmpty()) {
                        continue;
                    }
                    resolvedInputs++;
                    String trimmedGeneId = geneId.trim();
                    if (seenLower.add(trimmedGeneId.toLowerCase(Locale.ROOT))) {
                        geneIds.add(trimmedGeneId);
                    }
                }
                return new GeneSetLoadResult(new ArrayList<>(geneIds),
                    rawIds.size() - resolvedInputs);
            }
            
            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                geneSetCombo.setEnabled(!geneSetFiles.isEmpty());
                try {
                    GeneSetLoadResult result = get();
                    if (result.geneIds.isEmpty()) {
                        resetGeneSetSelection();
                        statusLabel.setText(I18n.t("dialog.annotationData.status.noGeneIdsMapped",
                            "name", displayName));
                        JOptionPane.showMessageDialog(
                            AnnotationDataPanel.this,
                            I18n.t("dialog.annotationData.message.noGeneFound", "name", displayName),
                            I18n.t("dialog.annotationData.dialogTitle.noGeneFound"),
                            JOptionPane.WARNING_MESSAGE
                        );
                        return;
                    }
                    
                    geneIdArea.setText(String.join("\n", result.geneIds));
                    geneIdArea.setCaretPosition(0);
                    resetGeneSetSelection();
                    
                    String message;
                    if (result.skippedInputs > 0) {
                        message = I18n.t("dialog.annotationData.status.geneSetLoadedSkipped",
                            "count", result.geneIds.size(), "name", displayName,
                            "skipped", result.skippedInputs);
                    } else {
                        message = I18n.t("dialog.annotationData.status.geneSetLoaded",
                            "count", result.geneIds.size(), "name", displayName);
                    }
                    statusLabel.setText(message);
                } catch (Exception ex) {
                    resetGeneSetSelection();
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null
                        ? ex.getCause()
                        : ex;
                    statusLabel.setText(I18n.t("dialog.annotationData.status.geneSetLoadFailed",
                        "name", displayName));
                    JOptionPane.showMessageDialog(
                        AnnotationDataPanel.this,
                        I18n.t("dialog.annotationData.message.geneSetLoadFailed",
                            "error", cause.getMessage()),
                        I18n.t("dialog.annotationData.dialogTitle.geneSetLoadError"),
                        JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        }.execute();
    }
    
    private void resetGeneSetSelection() {
        if (geneSetCombo == null) {
            return;
        }
        adjustingGeneSetSelection = true;
        try {
            geneSetCombo.setSelectedIndex(0);
            geneSetCombo.setEnabled(!geneSetFiles.isEmpty());
        } finally {
            adjustingGeneSetSelection = false;
        }
    }
    
    /**
     * Update selection details
     */
    private void updateSelectionDetails() {
        int selectedRow = annotationTable.getSelectedRow();
        if (selectedRow == -1) {
            detailsArea.setText(I18n.t("dialog.annotationData.details.noSelection"));
            return;
        }
        
        int modelRow = annotationTable.convertRowIndexToModel(selectedRow);
        if (mixedTableModel != null && annotationTable.getModel() == mixedTableModel) {
            GeneAnnotation annotation = mixedTableModel.getAnnotationAt(modelRow);
            if (annotation != null) {
                detailsArea.setText(buildMixedAnnotationDetails(annotation, modelRow));
                return;
            }
        }
        
        // For now, show basic selection info until we implement getAnnotationAt in MetadataDrivenTableModel
        String geneId = String.valueOf(annotationTable.getModel().getValueAt(modelRow, 0));
        String details = I18n.t("dialog.annotationData.details.basic",
            "gene", geneId, "row", selectedRow);
        
        detailsArea.setText(details);
    }
    
    /**
     * Build a readable details block for one mixed-view annotation row
     */
    private String buildMixedAnnotationDetails(GeneAnnotation annotation, int modelRow) {
        StringBuilder details = new StringBuilder();
        details.append(I18n.t("dialog.annotationData.details.geneIdLine",
            "gene", safeText(annotation.getGeneId()))).append("\n");
        details.append(I18n.t("dialog.annotationData.details.typeLine", "type",
            annotation.getType() != null ? annotation.getType().getShortName() : "")).append("\n");
        details.append(I18n.t("dialog.annotationData.details.annotationIdLine",
            "id", getDisplayAnnotationId(annotation))).append("\n");
        
        String term = getDisplayTerm(annotation);
        if (!term.isEmpty()) {
            details.append(I18n.t("dialog.annotationData.details.termLine", "term", term)).append("\n");
        }
        
        String description = getDisplayDescription(annotation);
        if (!description.isEmpty()) {
            details.append(I18n.t("dialog.annotationData.details.descriptionLine",
                "description", description)).append("\n");
        }
        
        if (annotation.getEvidence() != null && !annotation.getEvidence().trim().isEmpty()) {
            details.append(I18n.t("dialog.annotationData.details.evidenceLine",
                "evidence", annotation.getEvidence().trim())).append("\n");
        }
        
        String[] headers = annotation.getColumnHeaders();
        String[] values = annotation.getColumnValues();
        if (headers != null && values != null && headers.length == values.length) {
            details.append(I18n.t("dialog.annotationData.details.columnsHeader"));
            for (int i = 0; i < headers.length; i++) {
                String header = headers[i] != null ? headers[i].trim() : "";
                String value = values[i] != null ? values[i].trim() : "";
                if (!header.isEmpty() && !value.isEmpty()) {
                    details.append(I18n.t("dialog.annotationData.details.columnLine",
                        "header", header, "value", value)).append("\n");
                }
            }
        }
        
        details.append(I18n.t("dialog.annotationData.details.row", "row", modelRow));
        return details.toString();
    }
    
    /**
     * Edit selected annotation
     */
    private void editSelectedAnnotation() {
        int selectedRow = annotationTable.getSelectedRow();
        if (selectedRow == -1) return;
        
        // For now, show basic info until we implement editing in MetadataDrivenTableModel
        JOptionPane.showMessageDialog(this, 
            I18n.t("dialog.annotationData.message.editNotAvailable"), 
            I18n.t("dialog.annotationData.dialogTitle.editNotAvailable"), JOptionPane.INFORMATION_MESSAGE);
        return;
        
        /*
        // TODO: Implement editing for MetadataDrivenTableModel
        // Get selected row data
        int modelRow = annotationTable.convertRowIndexToModel(selectedRow);
        // GeneAnnotation annotation = tableModel.getAnnotationAt(modelRow);
        
        // TODO: Implement editing dialog for metadata-driven model
        */
    }
    
    /**
     * Delete selected annotation
     */
    private void deleteSelectedAnnotation() {
        int selectedRow = annotationTable.getSelectedRow();
        if (selectedRow == -1) return;
        
        // For now, show basic info until we implement deletion in MetadataDrivenTableModel
        JOptionPane.showMessageDialog(this, 
            I18n.t("dialog.annotationData.message.deleteNotAvailable"), 
            I18n.t("dialog.annotationData.dialogTitle.deleteNotAvailable"), JOptionPane.INFORMATION_MESSAGE);
        return;
        
        /*
        // TODO: Implement deletion for MetadataDrivenTableModel
        // Get selected row data
        int modelRow = annotationTable.convertRowIndexToModel(selectedRow);
        // GeneAnnotation annotation = tableModel.getAnnotationAt(modelRow);
        
        // TODO: Implement deletion confirmation and processing
        */
    }
    
    /**
     * Export annotations
     */
    private void exportAnnotations() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            "Tab-separated values (*.tsv)", "tsv"));
            
        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = fileChooser.getSelectedFile();
            if (!file.getName().endsWith(".tsv")) {
                file = new File(file.getAbsolutePath() + ".tsv");
            }
            
            // Export current filtered annotations
            try {
                exportTableToFile(file);
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.annotationData.message.exportComplete", "path", file.getAbsolutePath()),
                    I18n.t("dialog.annotationData.dialogTitle.exportComplete"), JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.annotationData.message.exportFailed", "error", e.getMessage()),
                    I18n.t("dialog.annotationData.dialogTitle.exportError"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    /**
     * Show annotation statistics
     */
    private void showStatistics() {
        if (annotationData == null) return;
        
        StringBuilder stats = new StringBuilder();
        stats.append(I18n.t("dialog.annotationData.stats.heading")).append("\n");
        stats.append("=====================\n\n");
        stats.append(I18n.t("dialog.annotationData.stats.totalGenes",
            "count", annotationData.getAnnotatedGenes())).append("\n\n");
        
        Map<AnnotationType, Integer> counts = annotationData.getAnnotationCounts();
        for (AnnotationType type : AnnotationType.values()) {
            int count = counts.getOrDefault(type, 0);
            if (count > 0) {
                stats.append(I18n.t("dialog.annotationData.stats.typeLine",
                    "type", type.getDescription(), "count", count)).append("\n");
            }
        }
        
        if (annotationData.getImportTime() != null) {
            stats.append(I18n.t("dialog.annotationData.stats.importTime", "time",
                annotationData.getImportTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))));
        } else {
            stats.append(I18n.t("dialog.annotationData.stats.importTime",
                "time", I18n.t("dialog.annotationData.stats.unknown")));
        }
        
        JOptionPane.showMessageDialog(this, stats.toString(), 
            I18n.t("dialog.annotationData.dialogTitle.statistics"), JOptionPane.INFORMATION_MESSAGE);
    }
    
    /**
     * Export table data to file (for metadata-driven model)
     */
    private void exportTableToFile(File file) throws Exception {
        simplegenomehub.util.fileio.AtomicFiles.withLock(file.toPath(), () -> {
            simplegenomehub.util.fileio.AtomicFiles.write(file.toPath(), target -> {
                java.io.PrintWriter writer = new java.io.PrintWriter(target);
                // Write header
                for (int col = 0; col < annotationTable.getColumnCount(); col++) {
                    if (col > 0) writer.print("\t");
                    writer.print(annotationTable.getColumnName(col));
                }
                writer.println();

                // Write data
                for (int row = 0; row < annotationTable.getRowCount(); row++) {
                    for (int col = 0; col < annotationTable.getColumnCount(); col++) {
                        if (col > 0) writer.print("\t");
                        Object value = annotationTable.getValueAt(row, col);
                        String text = value != null ? value.toString() : "";
                        if (text.indexOf('\t') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0)
                            throw new java.io.IOException("Cannot export row " + (row + 1) + ", column "
                                + annotationTable.getColumnName(col) + ": value contains a tab or line break");
                        writer.print(text);
                    }
                    writer.println();
                }
                writer.flush();
                if (writer.checkError()) throw new java.io.IOException("Failed writing annotation export");
            });
            return null;
        });
    }
    
    /**
     * Import more annotations
     */
    private void importMoreAnnotations() {
        final AnnotationImportDialog dialog = new AnnotationImportDialog(this, targetSpecies);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (!dialog.isImportSuccessful()) {
                    return;
                }

                // The import dialog already confirmed the result; show the new records in place.
                refreshData();
                AnnotationType importedType = dialog.getImportedType();
                if (importedType != null && !isTypeSpecificView) {
                    typeFilterCombo.setSelectedItem(importedType);
                }
            }
        });
        dialog.setVisible(true);
    }
    
    /**
     * Remove annotation from data model using proper deletion method
     */
    private boolean removeAnnotationFromData(GeneAnnotation annotation) {
        if (annotationData == null) return false;
        
        try {
            // Use the new removeAnnotation method in GeneAnnotationData
            boolean removed = annotationData.removeAnnotation(annotation);
            
            if (removed) {
                logger.info("Successfully removed annotation: " + annotation.getGeneId() + " -> " + annotation.getAnnotationId());
            } else {
                logger.warning("Failed to remove annotation: " + annotation.getGeneId() + " -> " + annotation.getAnnotationId());
            }
            
            return removed;
            
        } catch (Exception e) {
            logger.warning("Failed to remove annotation: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Delete all annotations of selected type
     */
    private void deleteAllAnnotationsOfType() {
        if (annotationData == null) return;
        
        // Get selected type from filter combo
        AnnotationType selectedType = (AnnotationType) typeFilterCombo.getSelectedItem();
        if (selectedType == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.annotationData.message.noTypeSelected"),
                I18n.t("dialog.annotationData.dialogTitle.noTypeSelected"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        // Get count for confirmation
        int count = annotationData.getAnnotationCounts().get(selectedType);
        if (count == 0) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.annotationData.message.nothingToDelete",
                    "type", selectedType.getShortName()),
                I18n.t("dialog.annotationData.dialogTitle.nothingToDelete"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        
        // Confirmation dialog
        String message = I18n.t("dialog.annotationData.message.confirmDeleteAll",
            "type", selectedType.getShortName(),
            "count", count,
            "description", selectedType.getDescription());
        
        int result = JOptionPane.showConfirmDialog(this, message,
            I18n.t("dialog.annotationData.dialogTitle.confirmDeleteAll",
                "type", selectedType.getShortName()),
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            
        if (result == JOptionPane.YES_OPTION) {
            try {
                // Publish the empty table first; a write failure leaves the live model intact.
                int removed = targetSpecies.clearFunctionalAnnotations(selectedType);
                
                if (removed > 0) {
                    // Refresh the display
                    refreshData();
                    
                    // Clear selection and update status
                    annotationTable.clearSelection();
                    detailsArea.setText(I18n.t("dialog.annotationData.details.deletedAll",
                        "type", selectedType.getShortName()));
                    
                    statusLabel.setText(I18n.t("dialog.annotationData.status.deletedAll",
                        "count", removed, "type", selectedType.getShortName()));
                    
                    logger.info("Deleted all " + selectedType.getShortName() + " annotations: " + removed + " items");
                    
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.annotationData.message.deletedAll",
                            "count", removed, "type", selectedType.getShortName()),
                        I18n.t("dialog.annotationData.dialogTitle.deletionComplete"),
                        JOptionPane.INFORMATION_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.annotationData.message.deleteFailed"),
                        I18n.t("dialog.annotationData.dialogTitle.deleteError"), JOptionPane.ERROR_MESSAGE);
                }
                
            } catch (Exception e) {
                logger.warning("Error deleting all annotations of type " + selectedType + ": " + e.getMessage());
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.annotationData.message.deleteError", "error", e.getMessage()),
                    I18n.t("dialog.annotationData.dialogTitle.deleteError"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    /**
     * Save annotation changes to file system
     */
    private void saveAnnotationChanges() {
        if (annotationData == null || targetSpecies == null) return;
        
        try {
            // Save to species functional annotation directory
            targetSpecies.saveFunctionalAnnotationsChecked();
            
            logger.info("Saved annotation changes for species: " + targetSpecies.getSpeciesName());
            
        } catch (Exception e) {
            logger.warning("Failed to save annotation changes: " + e.getMessage());
            throw new RuntimeException("Failed to save changes to file system", e);
        }
    }
    
    /**
     * Update status label
     */
    private void updateStatusLabel() {
        String geneFilterSummary = buildGeneFilterSummary();
        
        if (mixedTableModel != null && annotationTable.getModel() == mixedTableModel) {
            int totalAnnotations = annotationData != null
                ? annotationData.getAnnotationCounts().values().stream().mapToInt(Integer::intValue).sum()
                : mixedTableModel.getRowCount();
            AnnotationType selectedType = (AnnotationType) typeFilterCombo.getSelectedItem();
            String viewLabel = selectedType != null
                ? selectedType.getShortName()
                : I18n.t("dialog.annotationData.label.allTypes");
            String status = I18n.t("dialog.annotationData.status.viewMixed",
                "view", viewLabel, "rows", mixedTableModel.getRowCount(), "total", totalAnnotations);
            if (!geneFilterSummary.isEmpty()) {
                status += " | " + geneFilterSummary;
            }
            statusLabel.setText(status);
            return;
        }
        
        if (tableModel != null && tableModel.isLoaded()) {
            // Use metadata-driven information
            AnnotationMetadata metadata = tableModel.getMetadata();
            if (metadata != null) {
                String status = I18n.t("dialog.annotationData.status.viewType",
                    "type", tableModel.getAnnotationType() != null
                        ? tableModel.getAnnotationType().getShortName()
                        : I18n.t("dialog.annotationData.label.mixed"),
                    "rows", tableModel.getRowCount(),
                    "columns", tableModel.getColumnCount(),
                    "quality", String.format("%.1f", metadata.getDataQualityScore() * 100));
                
                if (tableModel.isPaginated()) {
                    status += I18n.t("dialog.annotationData.status.page",
                        "page", tableModel.getCurrentPage() + 1,
                        "pages", tableModel.getTotalPages());
                }
                if (!geneFilterSummary.isEmpty()) {
                    status += " | " + geneFilterSummary;
                }
                
                statusLabel.setText(status);
            } else {
                String status = I18n.t("dialog.annotationData.status.rowsColumns",
                    "rows", tableModel.getRowCount(), "columns", tableModel.getColumnCount());
                if (!geneFilterSummary.isEmpty()) {
                    status += " | " + geneFilterSummary;
                }
                statusLabel.setText(status);
            }
        } else if (annotationData != null) {
            // Fallback to old method for mixed view
            int totalAnnotations = annotationData.getAnnotationCounts().values().stream()
                .mapToInt(Integer::intValue).sum();
            String status = I18n.t("dialog.annotationData.status.total",
                              "total", totalAnnotations, "genes", annotationData.getAnnotatedGenes());
            if (!geneFilterSummary.isEmpty()) {
                status += " | " + geneFilterSummary;
            }
            statusLabel.setText(status);
        } else {
            statusLabel.setText(I18n.t("dialog.annotationData.status.noData"));
        }
    }
    
    /**
     * Describe the filter values that were actually applied (not half-typed text).
     */
    private String buildGeneFilterSummary() {
        if (appliedGeneIds.isEmpty()) {
            return "";
        }
        return appliedPartialMatch
            ? I18n.t("dialog.annotationData.status.geneFilterPartial", "count", appliedGeneIds.size())
            : I18n.t("dialog.annotationData.status.geneFilterExact", "count", appliedGeneIds.size());
    }
    
    /**
     * Setup table context menu for right-click operations (similar to BlastResultsPanel)
     */
    private void setupTableContextMenu() {
        annotationTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    showTableContextMenu(e);
                }
            }
            
            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    showTableContextMenu(e);
                }
            }
            
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    showTableContextMenu(e);
                }
            }
        });
    }
    
    /**
     * Show context menu for table operations
     */
    private void showTableContextMenu(MouseEvent e) {
        int row = annotationTable.rowAtPoint(e.getPoint());
        int column = annotationTable.columnAtPoint(e.getPoint());
        
        if (row >= 0 && column >= 0) {
            // Select the cell/row if not already selected
            if (!annotationTable.isRowSelected(row)) {
                annotationTable.setRowSelectionInterval(row, row);
            }
            
            JPopupMenu contextMenu = new JPopupMenu();
            
            // Copy selected cell
            JMenuItem copyItem = new JMenuItem(I18n.t("dialog.annotationData.menu.copyCell"));
            copyItem.addActionListener(ev -> copyCellValue(row, column));
            contextMenu.add(copyItem);
            
            // Copy selected rows
            JMenuItem copyRowsItem = new JMenuItem(I18n.t("dialog.annotationData.menu.copyRows"));
            copyRowsItem.addActionListener(ev -> copySelectedRows());
            contextMenu.add(copyRowsItem);
            
            contextMenu.addSeparator();
            
            // Column operations
            if (column >= 0) {
                JMenu columnMenu = new JMenu(I18n.t("dialog.annotationData.menu.column",
                    "name", annotationTable.getColumnName(column)));
                
                JMenuItem sortAscItem = new JMenuItem(I18n.t("dialog.annotationData.menu.sortAscending"));
                sortAscItem.addActionListener(ev -> sortColumn(column, true));
                columnMenu.add(sortAscItem);
                
                JMenuItem sortDescItem = new JMenuItem(I18n.t("dialog.annotationData.menu.sortDescending"));
                sortDescItem.addActionListener(ev -> sortColumn(column, false));
                columnMenu.add(sortDescItem);
                
                columnMenu.addSeparator();
                
                JMenuItem removeDuplicatesItem = new JMenuItem(I18n.t("dialog.annotationData.menu.removeDuplicates"));
                removeDuplicatesItem.addActionListener(ev -> removeDuplicatesInColumn(column));
                columnMenu.add(removeDuplicatesItem);
                
                contextMenu.add(columnMenu);
            }
            
            contextMenu.addSeparator();
            
            // Selection operations
            JMenuItem selectAllItem = new JMenuItem(I18n.t("dialog.annotationData.menu.selectAll"));
            selectAllItem.addActionListener(ev -> annotationTable.selectAll());
            contextMenu.add(selectAllItem);
            
            JMenuItem clearSelectionItem = new JMenuItem(I18n.t("dialog.annotationData.menu.clearSelection"));
            clearSelectionItem.addActionListener(ev -> annotationTable.clearSelection());
            contextMenu.add(clearSelectionItem);
            
            contextMenu.show(annotationTable, e.getX(), e.getY());
        }
    }
    
    /**
     * Copy selected cell value to clipboard
     */
    private void copyCellValue(int row, int column) {
        if (row >= 0 && column >= 0) {
            Object value = annotationTable.getValueAt(row, column);
            String text = value != null ? value.toString() : "";
            
            StringSelection selection = new StringSelection(text);
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
            
            statusLabel.setText(I18n.t("dialog.annotationData.status.copiedCell"));
        }
    }
    
    /**
     * Copy selected rows to clipboard
     */
    private void copySelectedRows() {
        int[] selectedRows = annotationTable.getSelectedRows();
        if (selectedRows.length == 0) {
            statusLabel.setText(I18n.t("dialog.annotationData.status.noRowsSelected"));
            return;
        }
        
        StringBuilder content = new StringBuilder();
        
        // Add header
        for (int col = 0; col < annotationTable.getColumnCount(); col++) {
            if (col > 0) content.append("\t");
            content.append(annotationTable.getColumnName(col));
        }
        content.append("\n");
        
        // Add selected rows
        for (int row : selectedRows) {
            for (int col = 0; col < annotationTable.getColumnCount(); col++) {
                if (col > 0) content.append("\t");
                Object value = annotationTable.getValueAt(row, col);
                content.append(value != null ? value.toString() : "");
            }
            content.append("\n");
        }
        
        StringSelection selection = new StringSelection(content.toString());
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
        
        statusLabel.setText(I18n.t("dialog.annotationData.status.copiedRows", "count", selectedRows.length));
    }
    
    /**
     * Sort column in specified order using TableRowSorter
     */
    private void sortColumn(int column, boolean ascending) {
        RowSorter<? extends TableModel> sorter = annotationTable.getRowSorter();
        if (sorter != null) {
            List<RowSorter.SortKey> sortKeys = new ArrayList<>();
            SortOrder order = ascending ? SortOrder.ASCENDING : SortOrder.DESCENDING;
            sortKeys.add(new RowSorter.SortKey(column, order));
            sorter.setSortKeys(sortKeys);
            
            statusLabel.setText("Sorted by " + annotationTable.getColumnName(column) + 
                              (ascending ? " (ascending)" : " (descending)"));
        }
    }
    
    /**
     * Remove duplicates in specified column
     */
    private void removeDuplicatesInColumn(int column) {
        List<GeneAnnotation> currentAnnotations = getAllAnnotations();
        Set<String> seenValues = new HashSet<>();
        List<GeneAnnotation> uniqueAnnotations = new ArrayList<>();
        
        for (GeneAnnotation annotation : currentAnnotations) {
            String columnValue = "TODO"; // getColumnValue method removed - needs reimplementation
            if (!seenValues.contains(columnValue)) {
                seenValues.add(columnValue);
                uniqueAnnotations.add(annotation);
            }
        }
        
        // TODO: Implement setAnnotations for MetadataDrivenTableModel
        // tableModel.setAnnotations(uniqueAnnotations);
        statusLabel.setText(I18n.t("dialog.annotationData.status.removeDuplicatesUnavailable"));
        
        JOptionPane.showMessageDialog(this,
            I18n.t("dialog.annotationData.message.featureNotAvailable"),
            I18n.t("dialog.annotationData.dialogTitle.featureNotAvailable"), JOptionPane.INFORMATION_MESSAGE);
    }
    
    // Legacy table model completely removed - replaced by MetadataDrivenTableModel
    
    /**
     * Safely normalize text for matching/sorting
     */
    private String safeLower(String text) {
        return text != null ? text.toLowerCase() : "";
    }
    
    private String safeText(String text) {
        return text != null ? text.trim() : "";
    }
    
    private String getDisplayAnnotationId(GeneAnnotation annotation) {
        String dynamicValue = getDynamicColumnValue(annotation, 1);
        if (!dynamicValue.isEmpty()) {
            return dynamicValue;
        }
        return safeText(annotation.getAnnotationId());
    }
    
    private String getDisplayTerm(GeneAnnotation annotation) {
        String dynamicValue = getDynamicColumnValue(annotation, 2);
        if (!dynamicValue.isEmpty()) {
            return dynamicValue;
        }
        return safeText(annotation.getTerm());
    }
    
    private String getDisplayDescription(GeneAnnotation annotation) {
        String dynamicValue = getDynamicColumnValue(annotation, 3);
        if (!dynamicValue.isEmpty()) {
            return dynamicValue;
        }
        
        String description = safeText(annotation.getDescription());
        if (!description.isEmpty()) {
            return description;
        }
        
        String[] values = annotation.getColumnValues();
        if (values != null && values.length > 1) {
            StringBuilder fallback = new StringBuilder();
            for (int i = 1; i < values.length; i++) {
                String value = values[i] != null ? values[i].trim() : "";
                if (!value.isEmpty()) {
                    if (fallback.length() > 0) {
                        fallback.append(" | ");
                    }
                    fallback.append(value);
                }
            }
            return fallback.toString();
        }
        
        return "";
    }
    
    private String getDynamicColumnValue(GeneAnnotation annotation, int index) {
        String[] values = annotation.getColumnValues();
        if (values != null && index >= 0 && index < values.length) {
            return safeText(values[index]);
        }
        return "";
    }
    
    /**
     * Result of resolving a Gene Set's transcript IDs to gene IDs.
     */
    private static final class GeneSetLoadResult {
        private final List<String> geneIds;
        private final int skippedInputs;

        private GeneSetLoadResult(List<String> geneIds, int skippedInputs) {
            this.geneIds = geneIds;
            this.skippedInputs = skippedInputs;
        }
    }
    
    /**
     * Lightweight mixed-view table model used by "View All Types Mixed"
     */
    private static class MixedAnnotationTableModel extends AbstractTableModel {
        private final List<GeneAnnotation> annotations = new ArrayList<>();
        
        public void setAnnotations(List<GeneAnnotation> newAnnotations) {
            annotations.clear();
            if (newAnnotations != null) {
                annotations.addAll(newAnnotations);
            }
            fireTableDataChanged();
        }
        
        public GeneAnnotation getAnnotationAt(int row) {
            if (row < 0 || row >= annotations.size()) {
                return null;
            }
            return annotations.get(row);
        }
        
        @Override
        public int getRowCount() {
            return annotations.size();
        }
        
        @Override
        public int getColumnCount() {
            return MIXED_VIEW_COLUMNS.length;
        }
        
        @Override
        public String getColumnName(int column) {
            return MIXED_VIEW_COLUMNS[column];
        }
        
        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            GeneAnnotation annotation = getAnnotationAt(rowIndex);
            if (annotation == null) {
                return "";
            }
            
            switch (columnIndex) {
                case 0:
                    return annotation.getGeneId() != null ? annotation.getGeneId() : "";
                case 1:
                    return annotation.getType() != null ? annotation.getType().getShortName() : "";
                case 2:
                    return getMixedDisplayValue(annotation, 1, annotation.getAnnotationId());
                case 3:
                    return getMixedDisplayValue(annotation, 2, annotation.getTerm());
                case 4:
                    String dynamicDescription = getMixedDisplayValue(annotation, 3, annotation.getDescription());
                    if (!dynamicDescription.isEmpty()) {
                        return dynamicDescription;
                    }
                    return buildFallbackDescription(annotation);
                default:
                    return "";
            }
        }
        
        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return String.class;
        }
        
        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return false;
        }
        
        private static String getMixedDisplayValue(GeneAnnotation annotation, int dynamicIndex, String fallback) {
            String[] values = annotation.getColumnValues();
            if (values != null && dynamicIndex >= 0 && dynamicIndex < values.length) {
                String dynamicValue = values[dynamicIndex] != null ? values[dynamicIndex].trim() : "";
                if (!dynamicValue.isEmpty()) {
                    return dynamicValue;
                }
            }
            return fallback != null ? fallback.trim() : "";
        }
        
        private static String buildFallbackDescription(GeneAnnotation annotation) {
            String[] values = annotation.getColumnValues();
            if (values == null || values.length <= 1) {
                return "";
            }
            
            StringBuilder fallback = new StringBuilder();
            for (int i = 1; i < values.length; i++) {
                String value = values[i] != null ? values[i].trim() : "";
                if (!value.isEmpty()) {
                    if (fallback.length() > 0) {
                        fallback.append(" | ");
                    }
                    fallback.append(value);
                }
            }
            return fallback.toString();
        }
    }
}
