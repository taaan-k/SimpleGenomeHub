/*
 * Comprehensive Gene Information Viewer Dialog
 * Integrates sequence, annotation, and expression data visualization
 */
package simplegenomehub.gui;

import simplegenomehub.util.fileio.GenomeFileExtensions;
import biocjava.bioDoer.MEME.DrawMotifPattern.DrawGeneStructureFromGXFfile;
import jigplot.engine.JIGBasePanel;
import jigplot.engine.JIGSubPanel;
import simplegenomehub.blast.BlastConfig;
import simplegenomehub.genomebrowser.GenomeBrowserFrame;
import simplegenomehub.i18n.I18n;
import simplegenomehub.model.*;
import simplegenomehub.util.fileio.GeneSetSupport;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Comprehensive gene information viewer that displays:
 * - Gene sequences (transcript, CDS, protein)
 * - Functional annotations (GO, KEGG, InterPro, etc.)
 * - Expression data visualization
 * - Gene structure information
 * 
 * @author SimpleGenomeHub Team
 */
public class GeneInfoViewerDialog extends JDialog {
    
    private static final Logger logger = Logger.getLogger(GeneInfoViewerDialog.class.getName());
    
    // Data sources
    private SpeciesManager speciesManager;
    private SpeciesInfo currentSpecies;
    private String currentGeneId;
    private GeneDataRetriever dataRetriever;
    private final AtomicLong searchGeneration = new AtomicLong(0L);

    // Example gene IDs management
    private java.util.Map<String, java.util.List<String>> speciesExampleGenes;
    private java.util.Map<String, String> speciesExamplePlaceholders;
    
    // Search panel components
    private PlaceholderTextField geneIdField;
    private JComboBox<SpeciesInfo> speciesCombo;
    private JButton exampleButton;
    private JButton searchButton;
    private JButton clearButton;
    private JLabel statusLabel;
    
    // Main display components
    private JTabbedPane mainTabs;
    private SequenceInfoPanel sequencePanel;
    private AnnotationInfoPanel annotationPanel;
    private ExpressionVisualizationPanel expressionPanel;
    
    // Control buttons
    private JButton viewInGenomeButton;
    private JButton geneStructureAdvancedButton;
    private JButton exportMenuButton;
    private JButton closeButton;
    
    /**
     * Constructor
     */
    public GeneInfoViewerDialog(Window parent, SpeciesManager speciesManager) {
        this(parent, speciesManager, null);
    }

    /**
     * Constructor with default species
     */
    public GeneInfoViewerDialog(Window parent, SpeciesManager speciesManager, SpeciesInfo defaultSpecies) {
        super(parent, I18n.t("dialog.geneInfo.windowTitle"), ModalityType.MODELESS);

        this.speciesManager = speciesManager;
        this.dataRetriever = new GeneDataRetriever();

        // Initialize example gene IDs management
        this.speciesExampleGenes = new java.util.HashMap<>();
        this.speciesExamplePlaceholders = new java.util.HashMap<>();

        initializeComponents();
        setupLayout();
        setupEventHandlers();
        loadSpeciesList();

        // Set default species if provided
        if (defaultSpecies != null) {
            setCurrentSpecies(defaultSpecies);
        }

        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        setSize(1000, 800);
        setLocationRelativeTo(parent);
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        // Search panel components
        speciesCombo = new JComboBox<>();
        speciesCombo.setToolTipText(I18n.t("dialog.geneInfo.tip.selectSpecies"));

        geneIdField = new PlaceholderTextField(20);
        geneIdField.setToolTipText(I18n.t("dialog.geneInfo.tip.geneId"));
        geneIdField.setPlaceholder(I18n.t("dialog.geneInfo.placeholder.selectSpecies"));

        exampleButton = new JButton(I18n.t("dialog.geneInfo.button.examples"));
        exampleButton.setToolTipText(I18n.t("dialog.geneInfo.tip.examples"));
        exampleButton.setText(I18n.t("dialog.geneInfo.button.examplesToggle"));
        exampleButton.setPreferredSize(SimpleGenomeHubStyle.SIZE_BUTTON_120_X_30);

        searchButton = new JButton(I18n.t("dialog.geneInfo.button.searchGene"));
        searchButton.setToolTipText(I18n.t("dialog.geneInfo.tip.searchGene"));
        searchButton.setPreferredSize(SimpleGenomeHubStyle.SIZE_BUTTON_120_X_38);
        searchButton.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        searchButton.setBackground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON);
        searchButton.setForeground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_TEXT);
        searchButton.setBorder(BorderFactory.createLineBorder(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_BORDER, 1));
        searchButton.setFocusPainted(false);
        searchButton.setOpaque(true);

        clearButton = new JButton(I18n.t("common.clear"));
        clearButton.setToolTipText(I18n.t("dialog.geneInfo.tip.clear"));
        clearButton.setPreferredSize(SimpleGenomeHubStyle.SIZE_BUTTON_84_X_30);

        statusLabel = new JLabel(I18n.t("dialog.geneInfo.status.initial"));
        statusLabel.setForeground(SimpleGenomeHubStyle.STATUS_INFO_TEXT);
        
        // Main display tabs
        mainTabs = new JTabbedPane();
        sequencePanel = new SequenceInfoPanel();
        annotationPanel = new AnnotationInfoPanel();
        expressionPanel = new ExpressionVisualizationPanel();

        // Add tabs
        mainTabs.addTab(I18n.t("dialog.geneInfo.tab.sequences"), createTabIcon("sequence"),
            sequencePanel, I18n.t("dialog.geneInfo.tip.tabSequences"));
        mainTabs.addTab(I18n.t("dialog.geneInfo.tab.annotations"), createTabIcon("annotation"),
            annotationPanel, I18n.t("dialog.geneInfo.tip.tabAnnotations"));
        mainTabs.addTab(I18n.t("dialog.geneInfo.tab.expression"), createTabIcon("expression"),
            expressionPanel, I18n.t("dialog.geneInfo.tip.tabExpression"));
        
        // Initially disable tabs until data is loaded
        setTabsEnabled(false);
        
        // Control buttons
        viewInGenomeButton = new JButton(I18n.t("dialog.geneInfo.button.viewInGenome"));
        viewInGenomeButton.setToolTipText(I18n.t("dialog.geneInfo.tip.viewInGenome"));
        viewInGenomeButton.setEnabled(false);

        geneStructureAdvancedButton = new JButton(I18n.t("dialog.geneInfo.button.geneStructureAdvanced"));
        geneStructureAdvancedButton.setToolTipText(I18n.t("dialog.geneInfo.tip.geneStructureAdvanced"));
        geneStructureAdvancedButton.setEnabled(false);

        exportMenuButton = new JButton(I18n.t("dialog.geneInfo.button.exportMenu") + " \u25BE");
        exportMenuButton.setToolTipText(I18n.t("dialog.geneInfo.tip.exportMenu"));
        exportMenuButton.setEnabled(false);
        
        closeButton = new JButton(I18n.t("common.close"));
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setLayout(new BorderLayout());
        
        // Search panel
        JPanel searchPanel = createSearchPanel();
        add(searchPanel, BorderLayout.NORTH);
        
        // Main content area
        add(mainTabs, BorderLayout.CENTER);
        
        // Control panel
        JPanel controlPanel = createControlPanel();
        add(controlPanel, BorderLayout.SOUTH);
    }
    
    /**
     * Create search panel
     */
    private JPanel createSearchPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(I18n.t("dialog.geneInfo.section.search")));

        JPanel inputPanel = new JPanel(new GridBagLayout());
        inputPanel.setBorder(BorderFactory.createEmptyBorder(6, 8, 8, 8));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);

        gbc.gridx = 0; gbc.gridy = 0;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        speciesCombo.setPreferredSize(SimpleGenomeHubStyle.SIZE_COMBO_280_X_30);
        inputPanel.add(speciesCombo, gbc);

        gbc.gridy = 1;
        gbc.gridwidth = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        inputPanel.add(geneIdField, gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        inputPanel.add(clearButton, gbc);

        gbc.gridx = 2;
        inputPanel.add(exampleButton, gbc);

        gbc.gridx = 0; gbc.gridy = 2;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        inputPanel.add(searchButton, gbc);

        // Status panel
        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        statusPanel.add(statusLabel);

        panel.add(inputPanel, BorderLayout.CENTER);
        panel.add(statusPanel, BorderLayout.SOUTH);

        return panel;
    }
    
    /**
     * Create control panel
     */
    private JPanel createControlPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEtchedBorder());

        // Close stays on its own at the far left; the remaining actions stay together on the right.
        JPanel closePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        closePanel.add(closeButton);
        panel.add(closePanel, BorderLayout.WEST);

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        actionPanel.add(viewInGenomeButton);
        actionPanel.add(geneStructureAdvancedButton);
        actionPanel.add(exportMenuButton);
        panel.add(actionPanel, BorderLayout.EAST);

        return panel;
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        // Search button
        searchButton.addActionListener(e -> performGeneSearch());

        // Clear button
        clearButton.addActionListener(e -> clearAllData());

        // Gene ID field - Enter key triggers search
        geneIdField.addActionListener(e -> performGeneSearch());

        // Example button
        exampleButton.addActionListener(e -> showExampleGenesPopup());

        // Species combo selection
        speciesCombo.addActionListener(e -> {
            currentSpecies = (SpeciesInfo) speciesCombo.getSelectedItem();
            updatePlaceholderForSpecies(); // Update placeholder based on species
            updateSearchStatus();
        });
        
        // Export menu (its contents follow the active tab)
        exportMenuButton.addActionListener(e -> showExportMenu());

        viewInGenomeButton.addActionListener(e -> openCurrentGeneInGenomeBrowser());
        geneStructureAdvancedButton.addActionListener(e -> openGeneStructureAdvancedView());
        
        // Close button
        closeButton.addActionListener(e -> closeDialog());
        
        // Window closing
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                SwingUtilities.invokeLater(() -> applyPrimarySearchButtonStyle());
            }

            @Override
            public void windowClosing(WindowEvent e) {
                closeDialog();
            }
        });
    }

    void searchForGeneId(String geneId) {
        if (geneId == null || geneId.trim().isEmpty()) {
            return;
        }

        geneIdField.setText(geneId.trim());
        geneIdField.setCaretPosition(0);
        SwingUtilities.invokeLater(() -> {
            if (isDisplayable()) {
                performGeneSearch();
            }
        });
    }
    
    /**
     * Load species list into combo box
     */
    private void loadSpeciesList() {
        speciesCombo.removeAllItems();
        
        List<SpeciesInfo> species = speciesManager.getAllSpecies();
        for (SpeciesInfo info : species) {
            speciesCombo.addItem(info);
        }
        SimpleGenomeHubUi.setComboBoxDisplayWidth(speciesCombo, 280);
        
        if (!species.isEmpty()) {
            currentSpecies = species.get(0);
            speciesCombo.setSelectedIndex(0);
        }

        updatePlaceholderForSpecies(); // Update placeholder for initial species
        updateSearchStatus();
    }

    /**
     * Opens the dialog on one genome unit and one gene. Used when another window hands a gene
     * over (the genome browser's "Open Gene Info"), so the search starts without extra typing.
     */
    public void showGene(SpeciesInfo species, String geneId) {
        if (species != null) {
            setCurrentSpecies(species);
        }
        if (currentSpecies == null || geneId == null || geneId.trim().isEmpty()) {
            return;
        }
        geneIdField.setText(geneId.trim());
        performGeneSearch();
    }

    /**
     * Set the current species and update the UI accordingly
     */
    private void setCurrentSpecies(SpeciesInfo species) {
        if (species == null) {
            return;
        }

        // Find the species in the combo box and select it
        for (int i = 0; i < speciesCombo.getItemCount(); i++) {
            SpeciesInfo item = speciesCombo.getItemAt(i);
            if (item.getSpeciesDirectoryName().equals(species.getSpeciesDirectoryName())) {
                speciesCombo.setSelectedIndex(i);
                this.currentSpecies = species;
                updatePlaceholderForSpecies();
                updateSearchStatus();
                break;
            }
        }
    }

    /**
     * Perform gene search
     */
    private void performGeneSearch() {
        String geneId = geneIdField.getText().trim();
        
        if (geneId.isEmpty()) {
            showWarning(I18n.t("dialog.geneInfo.message.enterGeneId"));
            return;
        }
        
        if (currentSpecies == null) {
            showWarning(I18n.t("dialog.geneInfo.message.selectSpecies"));
            return;
        }
        
        // Disable search during processing
        setSearchEnabled(false);
        statusLabel.setText(I18n.t("dialog.geneInfo.status.searching", "gene", geneId));
        statusLabel.setForeground(Color.BLUE);

        final long generation = searchGeneration.incrementAndGet();
        final SpeciesInfo searchSpecies = currentSpecies;
        final String searchedGeneId = geneId;
        
        annotationPanel.showLoadingState(geneId);

        // Perform the fast search in background thread
        SwingWorker<GeneSearchResult, Void> worker = new SwingWorker<GeneSearchResult, Void>() {
            @Override
            protected GeneSearchResult doInBackground() throws Exception {
                return dataRetriever.searchGeneCore(searchedGeneId, searchSpecies);
            }
            
            @Override
            protected void done() {
                try {
                    GeneSearchResult result = get();
                    if (generation != searchGeneration.get()) {
                        return;
                    }
                    handleCoreSearchResult(generation, searchedGeneId, searchSpecies, result);
                } catch (Exception e) {
                    logger.severe("Gene search failed: " + e.getMessage());
                    handleSearchError(searchedGeneId, e);
                } finally {
                    setSearchEnabled(true);
                }
            }
        };
        
        worker.execute();
    }
    
    /**
     * Handle successful search result
     */
    private void handleCoreSearchResult(long generation, String searchedGeneId, SpeciesInfo searchSpecies, GeneSearchResult result) {
        if (generation != searchGeneration.get()) {
            return;
        }

        if (result == null) {
            handleSearchError(searchedGeneId, new IllegalStateException(I18n.t("dialog.geneInfo.error.emptySearchResult")));
            return;
        }

        currentGeneId = result.getResolvedGeneId();

        // Show the fast results immediately.
        sequencePanel.loadGeneData(result);
        expressionPanel.loadGeneData(result);
        annotationPanel.showLoadingState(result.getResolvedGeneId());
        updateExportMenuState();
        
        // Keep the UI interactive while annotations continue loading.
        setTabsEnabled(true);
        viewInGenomeButton.setEnabled(true);
        geneStructureAdvancedButton.setEnabled(true);

        if (result.hasSequenceData() || result.hasExpressionData()) {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.coreLoaded", "gene", searchedGeneId));
            statusLabel.setForeground(new Color(0, 128, 0));
        } else {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.searchingAnnotations",
                "gene", searchedGeneId));
            statusLabel.setForeground(Color.BLUE);
        }

        startAnnotationLoad(generation, searchedGeneId, searchSpecies, result);

        logger.info("Loaded core gene information for: " + searchedGeneId);
    }
    
    /**
     * Handle search error
     */
    private void handleSearchError(String geneId, Exception error) {
        statusLabel.setText(I18n.t("dialog.geneInfo.status.searchError", "gene", geneId,
            "error", error.getMessage()));
        statusLabel.setForeground(Color.RED);
        setTabsEnabled(false);
        // The panels may still hold the previous gene; do not offer its data after a failed search.
        exportMenuButton.setEnabled(false);
        
        showError(I18n.t("dialog.geneInfo.title.searchFailed"),
            I18n.t("dialog.geneInfo.error.searchFailed", "gene", geneId,
                "error", error.getMessage()));
    }

    private void startAnnotationLoad(long generation, String searchedGeneId, SpeciesInfo searchSpecies, GeneSearchResult coreResult) {
        SwingWorker<List<GeneAnnotationData.GeneAnnotation>, Void> annotationWorker =
            new SwingWorker<List<GeneAnnotationData.GeneAnnotation>, Void>() {
                @Override
                protected List<GeneAnnotationData.GeneAnnotation> doInBackground() {
                    return dataRetriever.getGeneAnnotations(coreResult.getResolvedGeneId(), searchSpecies);
                }

                @Override
                protected void done() {
                    if (generation != searchGeneration.get()) {
                        return;
                    }

                    try {
                        List<GeneAnnotationData.GeneAnnotation> annotations = get();
                        handleAnnotationSearchResult(generation, searchedGeneId, coreResult, annotations);
                    } catch (Exception e) {
                        logger.warning("Annotation loading failed for " + searchedGeneId + ": " + e.getMessage());
                        handleAnnotationSearchError(generation, searchedGeneId, coreResult, e);
                    }
                }
            };

        annotationWorker.execute();
    }

    private void handleAnnotationSearchResult(long generation, String searchedGeneId, GeneSearchResult result,
                                              List<GeneAnnotationData.GeneAnnotation> annotations) {
        if (generation != searchGeneration.get()) {
            return;
        }

        result.setAnnotations(annotations);
        annotationPanel.loadGeneData(result);

        boolean hasAnyData = result.isFound() || !annotations.isEmpty();
        result.setFound(hasAnyData);
        if (hasAnyData) {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.geneFound", "gene", searchedGeneId));
            statusLabel.setForeground(new Color(0, 128, 0));
            updateExportMenuState();
        } else {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.geneNotFound", "gene", searchedGeneId));
            statusLabel.setForeground(Color.RED);
            setTabsEnabled(false);
            viewInGenomeButton.setEnabled(false);
            geneStructureAdvancedButton.setEnabled(false);
            updateExportMenuState();
        }
    }

    private void handleAnnotationSearchError(long generation, String searchedGeneId, GeneSearchResult result, Exception error) {
        if (generation != searchGeneration.get()) {
            return;
        }

        annotationPanel.clearData();
        if (result.hasSequenceData() || result.hasExpressionData()) {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.coreLoadedAnnotationFailed",
                "gene", searchedGeneId));
            statusLabel.setForeground(new Color(184, 134, 11));
            updateExportMenuState();
        } else {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.searchError", "gene", searchedGeneId,
                "error", error.getMessage()));
            statusLabel.setForeground(Color.RED);
            setTabsEnabled(false);
            viewInGenomeButton.setEnabled(false);
            geneStructureAdvancedButton.setEnabled(false);
            updateExportMenuState();
        }
    }
    
    /**
     * Clear all data and reset interface
     */
    private void clearAllData() {
        // Clear input
        geneIdField.setText("");
        currentGeneId = null;
        
        // Clear panels
        sequencePanel.clearData();
        annotationPanel.clearData();
        expressionPanel.clearData();
        
        // Reset interface state
        setTabsEnabled(false);
        viewInGenomeButton.setEnabled(false);
        geneStructureAdvancedButton.setEnabled(false);
        updateExportMenuState();
        updateSearchStatus();
        
        // Focus on gene ID field
        geneIdField.requestFocus();
    }
    
    /**
     * Export all gene data
     */
    private void exportAllData() {
        if (currentGeneId == null || currentSpecies == null) {
            showWarning(I18n.t("dialog.geneInfo.message.noGeneData"));
            return;
        }
        
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle(I18n.t("dialog.geneInfo.fileChooser.exportDir"));
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        
        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File exportDir = fileChooser.getSelectedFile();
                String exportPrefix = currentGeneId + "_" + currentSpecies.getSpeciesName().replaceAll("[\\s\\.]+", "_");
                
                // Export from each panel
                sequencePanel.exportData(exportDir, exportPrefix);
                annotationPanel.exportData(exportDir, exportPrefix);
                expressionPanel.exportData(exportDir, exportPrefix);
                
                showInfo(I18n.t("dialog.geneInfo.title.exportSuccess"), 
                    I18n.t("dialog.geneInfo.message.exportedTo",
                    "path", exportDir.getAbsolutePath(), "prefix", exportPrefix));
                
            } catch (Exception e) {
                logger.severe("Export failed: " + e.getMessage());
                showError(I18n.t("dialog.geneInfo.title.exportFailed"),
                    I18n.t("dialog.geneInfo.error.exportFailed", "error", e.getMessage()));
            }
        }
    }
    
    /**
     * The export menu follows the active tab: it lists the export that matches the visible
     * data plus the whole-gene export. Building it on each click keeps it in sync with the tab
     * the user is looking at, instead of stacking one export button per tab.
     */
    JPopupMenu createExportMenu() {
        JPopupMenu menu = new JPopupMenu();
        int selectedTab = mainTabs.getSelectedIndex();
        if (selectedTab == 2) {
            addExportItem(menu, "dialog.geneInfo.button.exportExperiment",
                expressionPanel.hasExportableData(), expressionPanel::exportCurrentExperimentData);
            addExportItem(menu, "dialog.geneInfo.button.exportAllExpression",
                expressionPanel.hasExportableData(), expressionPanel::exportAllExpressionData);
        } else if (selectedTab == 1) {
            addExportItem(menu, "dialog.geneInfo.button.exportAnnotations",
                annotationPanel.hasExportableData(), annotationPanel::exportAnnotations);
        } else {
            addExportItem(menu, "dialog.geneInfo.button.exportSequences",
                sequencePanel.hasExportableData(), sequencePanel::exportSequences);
        }
        menu.addSeparator();
        JMenuItem exportAllItem = addExportItem(menu, "dialog.geneInfo.button.exportAll",
            hasExportableData(), this::exportAllData);
        exportAllItem.setToolTipText(I18n.t("dialog.geneInfo.tip.exportAll"));
        SimpleGenomeHubUi.stylePopupMenu(menu);
        return menu;
    }

    private void showExportMenu() {
        JPopupMenu menu = createExportMenu();
        // The button sits on the bottom edge; open upwards so the menu never falls off-screen.
        menu.show(exportMenuButton, 0, -menu.getPreferredSize().height);
    }

    private JMenuItem addExportItem(JPopupMenu menu, String labelKey, boolean enabled, Runnable action) {
        JMenuItem item = new JMenuItem(I18n.t(labelKey));
        item.setEnabled(enabled);
        item.addActionListener(e -> action.run());
        menu.add(item);
        return item;
    }

    /** True when at least one of the three data views holds something to export. */
    private boolean hasExportableData() {
        return sequencePanel.hasExportableData()
            || annotationPanel.hasExportableData()
            || expressionPanel.hasExportableData();
    }

    private void updateExportMenuState() {
        exportMenuButton.setEnabled(currentGeneId != null && currentSpecies != null
            && hasExportableData());
    }

    /**
     * Close dialog with confirmation
     */
    private void closeDialog() {
        // No unsaved data to worry about, just close
        dispose();
    }

    /**
     * Opens the genome browser on the gene that is currently displayed. The gene's stored
     * position is resolved from the annotation index first, then the browser is opened on that
     * range - the same jump the browser's own position query performs.
     */
    private void openCurrentGeneInGenomeBrowser() {
        if (currentGeneId == null || currentSpecies == null) {
            showWarning(I18n.t("dialog.geneInfo.message.searchGeneFirst"));
            return;
        }

        File genomeFile = currentSpecies.getGenomeFile();
        if (genomeFile == null || !genomeFile.isFile()) {
            showWarning(I18n.t("dialog.geneInfo.message.noGenomeFile"));
            return;
        }

        final SpeciesInfo species = currentSpecies;
        final String geneId = currentGeneId;
        final File annotationFile = species.getAnnotationFile() != null && species.getAnnotationFile().isFile()
            ? species.getAnnotationFile()
            : null;

        viewInGenomeButton.setEnabled(false);
        statusLabel.setText(I18n.t("dialog.geneInfo.status.locating", "gene", geneId,
            "species", species.getDisplayName()));
        statusLabel.setForeground(Color.BLUE);

        SwingWorker<GeneSetSupport.Entry, Void> worker = new SwingWorker<GeneSetSupport.Entry, Void>() {
            @Override
            protected GeneSetSupport.Entry doInBackground() {
                return dataRetriever.findAnnotationEntry(species, geneId);
            }

            @Override
            protected void done() {
                viewInGenomeButton.setEnabled(true);

                GeneSetSupport.Entry entry = null;
                try {
                    entry = get();
                } catch (Exception e) {
                    logger.warning("Failed to locate " + geneId + " in the annotation: " + e.getMessage());
                }

                if (entry == null || !entry.hasCoordinate()) {
                    statusLabel.setText(I18n.t("dialog.geneInfo.status.noPosition", "gene", geneId));
                    statusLabel.setForeground(SimpleGenomeHubStyle.STATUS_WARNING_TEXT);
                    showWarning(I18n.t("dialog.geneInfo.message.noPosition", "species", species.getDisplayName(),
                        "gene", geneId));
                    return;
                }

                String title = I18n.t("dialog.geneInfo.title.genomeBrowser",
                    "name", species.getSpeciesName(), "version", species.getVersion());
                GenomeBrowserFrame.openAt(SwingUtilities.getWindowAncestor(GeneInfoViewerDialog.this),
                    genomeFile, annotationFile, title,
                    entry.getChromosomeName(), (int) entry.getStartPos(), (int) entry.getEndPos(),
                    species, speciesManager);

                statusLabel.setText(I18n.t("dialog.geneInfo.status.browserOpened",
                    "chrom", entry.getChromosomeName(), "start", entry.getStartPos(),
                    "end", entry.getEndPos(), "gene", geneId));
                statusLabel.setForeground(new Color(0, 128, 0));
            }
        };

        worker.execute();
    }

    private void openGeneStructureAdvancedView() {
        if (currentGeneId == null || currentSpecies == null) {
            showWarning(I18n.t("dialog.geneInfo.message.searchGeneFirst"));
            return;
        }

        File annotationFile = currentSpecies.getAnnotationFile();
        if (annotationFile == null || !annotationFile.isFile()) {
            showWarning(I18n.t("dialog.geneInfo.message.noAnnotationFile"));
            return;
        }

        try {
            String geneGffContent = extractGeneGffContent(currentGeneId, annotationFile);
            if (geneGffContent.trim().isEmpty()) {
                showWarning(I18n.t("dialog.geneInfo.message.noGffRecords", "gene", currentGeneId));
                return;
            }

            String tempSuffix = annotationFile.getName().toLowerCase(Locale.ROOT).endsWith(".gtf") ? ".gtf" : ".gff3";
            File tempGff = File.createTempFile("sgh_gene_structure_", tempSuffix);
            tempGff.deleteOnExit();
            try (PrintWriter writer = new PrintWriter(new FileWriter(tempGff))) {
                if (".gff3".equals(tempSuffix)) {
                    writer.println("##gff-version 3");
                }
                writer.print(geneGffContent);
            }

            showGeneStructureAdvancedGraph(tempGff);
        } catch (Exception e) {
            logger.severe("Failed to open Gene Structure View (Advanced): " + e.getMessage());
            showError(I18n.t("dialog.geneInfo.title.openFailed"),
                I18n.t("dialog.geneInfo.error.openFailed", "error", e.getMessage()));
        }
    }

    private void showGeneStructureAdvancedGraph(File tempAnnotationFile) throws Exception {
        DrawGeneStructureFromGXFfile drawer = new DrawGeneStructureFromGXFfile();
        drawer.setInFile(tempAnnotationFile);
        drawer.setShowChrName(false);

        int graphWidth = 1000;
        int graphHeight = 680;
        JIGBasePanel basePanel = new JIGBasePanel(graphWidth, graphHeight);
        JIGSubPanel subPanel = drawer.postGraph("", basePanel);
        if (subPanel == null) {
            throw new Exception(I18n.t("dialog.geneInfo.error.geneStructureGraph"));
        }

        subPanel.setDrawColor(null);
        java.awt.geom.Point2D[] points = subPanel.getPoints();
        if (points != null && points.length >= 2) {
            points[0].setLocation(140.0d, graphHeight);
            points[1].setLocation(graphWidth, 20.0d);
        }

        enlargeGeneStructureGraphText(subPanel);

        basePanel.addSubPanel(subPanel);
        basePanel.addMouseWheelListener(basePanel);
        basePanel.addMouseListener(basePanel);
        basePanel.addMouseMotionListener(basePanel);
        basePanel.setPreferredSize(new Dimension(graphWidth, graphHeight));

        JDialog dialog = new JDialog(this,
            I18n.t("dialog.geneInfo.title.geneStructure", "gene", currentGeneId),
            Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setLayout(new BorderLayout());
        dialog.add(new JScrollPane(basePanel), BorderLayout.CENTER);

        JPanel toolPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        toolPanel.add(basePanel.getUndoButton());
        toolPanel.add(basePanel.getRedoButton());
        toolPanel.add(basePanel.getSaveGraphButton());
        dialog.add(toolPanel, BorderLayout.SOUTH);

        dialog.setSize(1180, 820);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private void enlargeGeneStructureGraphText(JIGSubPanel subPanel) {
        if (subPanel == null || subPanel.getElementList() == null) {
            return;
        }

        for (Object obj : subPanel.getElementList()) {
            if (!(obj instanceof jigplot.engine.JIGElement)) {
                continue;
            }

            jigplot.engine.JIGElement element = (jigplot.engine.JIGElement) obj;
            String text = element.getText();
            if (text == null || text.trim().isEmpty()) {
                continue;
            }

            Font font = element.getFont();
            if (font == null) {
                element.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_14);
                continue;
            }

            int newSize = Math.max(font.getSize() + 4, 14);
            element.setFont(SimpleGenomeHubStyle.resize(font, (float) newSize));
        }
    }

    private String extractGeneGffContent(String geneId, File annotationFile) throws Exception {
        List<AnnotationRecord> records = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(new FileReader(annotationFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#") || line.trim().isEmpty()) {
                    continue;
                }

                String[] fields = line.split("\t");
                if (fields.length < 9) {
                    continue;
                }

                Map<String, String> attrMap = parseGxfAttributes(fields[8]);
                String featureType = fields[2].toLowerCase(Locale.ROOT);
                String id = extractFeatureId(attrMap, featureType);
                List<String> parentIds = extractParentIds(attrMap, featureType);
                records.add(new AnnotationRecord(line, id, parentIds));
            }
        }

        LinkedHashSet<AnnotationRecord> selectedRecords = new LinkedHashSet<>();
        LinkedHashSet<String> selectedIds = new LinkedHashSet<>();

        for (AnnotationRecord record : records) {
            if (matchesGeneId(geneId, record.id) || containsNormalized(record.parentIds, geneId)) {
                if (selectedRecords.add(record) && record.id != null && !record.id.isEmpty()) {
                    selectedIds.add(record.id);
                }
            }
        }

        boolean changed;
        do {
            changed = false;
            Set<String> requiredParentIds = new LinkedHashSet<>();
            for (AnnotationRecord record : selectedRecords) {
                requiredParentIds.addAll(record.parentIds);
            }

            for (AnnotationRecord record : records) {
                if (selectedRecords.contains(record)) {
                    continue;
                }

                boolean isAncestor = record.id != null && requiredParentIds.contains(record.id);
                boolean isDescendant = containsExact(record.parentIds, selectedIds);
                if (isAncestor || isDescendant) {
                    selectedRecords.add(record);
                    if (record.id != null && !record.id.isEmpty()) {
                        selectedIds.add(record.id);
                    }
                    changed = true;
                }
            }
        } while (changed);

        StringBuilder sb = new StringBuilder();
        for (AnnotationRecord record : records) {
            if (selectedRecords.contains(record)) {
                sb.append(record.line).append("\n");
            }
        }

        return sb.toString();
    }

    private Map<String, String> parseGxfAttributes(String attributes) {
        Map<String, String> attrMap = new HashMap<>();
        if (attributes == null) {
            return attrMap;
        }

        if (attributes.contains("=")) {
            for (String pair : attributes.split(";")) {
                String[] kv = pair.trim().split("=", 2);
                if (kv.length == 2) {
                    attrMap.put(kv[0].trim(), kv[1].trim());
                }
            }
        } else {
            for (String pair : attributes.split(";")) {
                pair = pair.trim();
                if (pair.contains(" \"")) {
                    String[] kv = pair.split(" \"", 2);
                    if (kv.length == 2) {
                        attrMap.put(kv[0].trim(), kv[1].replace("\"", "").trim());
                    }
                }
            }
        }

        return attrMap;
    }

    private String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean containsNormalized(Collection<String> values, String candidate) {
        for (String value : values) {
            if (matchesGeneId(value, candidate)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsExact(Collection<String> values, Collection<String> candidates) {
        for (String candidate : candidates) {
            if (candidate != null && values.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesGeneId(String queryGeneId, String candidate) {
        if (queryGeneId == null || candidate == null) {
            return false;
        }
        return normalizeGeneId(queryGeneId).equals(normalizeGeneId(candidate));
    }

    private String normalizeGeneId(String value) {
        String normalized = value == null ? "" : value.trim();
        normalized = normalized.replaceAll("(?i)(\\.t\\d+|_t\\d+)$", "");
        normalized = normalized.replaceAll("\\.\\d+$", "");
        return normalized;
    }

    private String extractFeatureId(Map<String, String> attrMap, String featureType) {
        if ("gene".equals(featureType)) {
            return firstNonEmpty(attrMap.get("ID"), attrMap.get("gene_id"), attrMap.get("Name"));
        }
        if ("mrna".equals(featureType) || "transcript".equals(featureType)) {
            return firstNonEmpty(attrMap.get("ID"), attrMap.get("transcript_id"), attrMap.get("gene_id"), attrMap.get("Name"));
        }
        return firstNonEmpty(attrMap.get("ID"), attrMap.get("transcript_id"), attrMap.get("gene_id"), attrMap.get("Name"));
    }

    private List<String> extractParentIds(Map<String, String> attrMap, String featureType) {
        LinkedHashSet<String> parentIds = new LinkedHashSet<>();
        addDelimitedIds(parentIds, attrMap.get("Parent"));

        if (parentIds.isEmpty()) {
            if ("mrna".equals(featureType) || "transcript".equals(featureType)) {
                addDelimitedIds(parentIds, attrMap.get("gene_id"));
            } else {
                addDelimitedIds(parentIds, attrMap.get("transcript_id"));
                if (parentIds.isEmpty()) {
                    addDelimitedIds(parentIds, attrMap.get("gene_id"));
                }
            }
        }

        return new ArrayList<>(parentIds);
    }

    private void addDelimitedIds(Set<String> target, String rawValue) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            return;
        }

        for (String value : rawValue.split(",")) {
            String cleaned = value.trim();
            if (!cleaned.isEmpty()) {
                target.add(cleaned);
            }
        }
    }

    private static final class AnnotationRecord {
        private final String line;
        private final String id;
        private final List<String> parentIds;

        private AnnotationRecord(String line, String id, List<String> parentIds) {
            this.line = line;
            this.id = id;
            this.parentIds = parentIds;
        }
    }
    
    /**
     * Update search status display
     */
    private void updateSearchStatus() {
        if (currentSpecies == null) {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.noSpeciesAvailable"));
            statusLabel.setForeground(Color.RED);
            setSearchEnabled(false);
        } else {
            statusLabel.setText(I18n.t("dialog.geneInfo.status.enterGeneId",
                "species", currentSpecies.getDisplayName()));
            statusLabel.setForeground(Color.BLUE);
            setSearchEnabled(true);
        }
    }
    
    /**
     * Enable/disable search controls
     */
    private void setSearchEnabled(boolean enabled) {
        geneIdField.setEnabled(enabled);
        speciesCombo.setEnabled(enabled);
        searchButton.setEnabled(enabled);
        clearButton.setEnabled(enabled);
        exampleButton.setEnabled(enabled && currentSpecies != null);
    }

    private void applyPrimarySearchButtonStyle() {
        if (searchButton == null) {
            return;
        }

        searchButton.setBackground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON);
        searchButton.setForeground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_TEXT);
        searchButton.setBorder(BorderFactory.createLineBorder(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_BORDER, 1));
        searchButton.setFocusPainted(false);
        searchButton.setOpaque(true);
        searchButton.setContentAreaFilled(true);
        searchButton.repaint();
    }

    /**
     * Initialize example gene IDs for a species
     */
    private void initializeExampleGenes(String speciesKey) {
        if (speciesExampleGenes.containsKey(speciesKey)) {
            return; // Already initialized
        }

        java.util.List<String> examples = new java.util.ArrayList<>();

        // Always try to extract from actual species data first (优先从真实数据提取)
        java.util.List<String> dynamicExamples = extractExampleGenesFromSpecies(speciesKey);
        if (!dynamicExamples.isEmpty()) {
            examples.addAll(dynamicExamples.subList(0, Math.min(5, dynamicExamples.size())));
            speciesExamplePlaceholders.put(speciesKey, I18n.t("dialog.geneInfo.placeholder.examples", "examples",
                    String.join(", ", examples.subList(0, Math.min(3, examples.size())))));
        } else {
            // Fallback to predefined examples only if no real data available
            if (speciesKey.contains("Arabidopsis") || speciesKey.contains("thaliana")) {
                examples.add("AT1G01010");
                examples.add("AT1G01020");
                examples.add("AT1G01030");
                examples.add("AT1G01040");
                examples.add("AT2G01010");
                speciesExamplePlaceholders.put(speciesKey,
                    I18n.t("dialog.geneInfo.placeholder.examples", "examples", "AT1G01010, AT1G01020"));
            } else if (speciesKey.contains("Ananas") || speciesKey.contains("comosus")) {
                examples.add("lcfv2_00788");
                examples.add("lcfv2_18097");
                examples.add("lcfv2_26534");
                examples.add("lcfv2_01236");
                examples.add("lcfv2_25203");
                speciesExamplePlaceholders.put(speciesKey,
                    I18n.t("dialog.geneInfo.placeholder.examples", "examples", "lcfv2_00788, lcfv2_18097"));
            } else {
                // Last resort generic examples
                examples.add("Gene001");
                examples.add("Gene002");
                examples.add("Gene003");
                examples.add("Gene004");
                examples.add("Gene005");
                speciesExamplePlaceholders.put(speciesKey,
                    I18n.t("dialog.geneInfo.placeholder.examples", "examples", "Gene001, Gene002"));
            }
        }

        speciesExampleGenes.put(speciesKey, examples);
        logger.info("Initialized " + examples.size() + " example genes for species: " + speciesKey +
                   " (from " + (dynamicExamples.isEmpty() ? "predefined" : "real data") + ")");
    }

    /**
     * Extract example gene IDs from species data
     */
    private java.util.List<String> extractExampleGenesFromSpecies(String speciesKey) {
        java.util.List<String> examples = new java.util.ArrayList<>();

        try {
            // Find the exact species that matches the key
            SpeciesInfo targetSpecies = findMatchingSpecies(speciesKey);
            if (targetSpecies == null) {
                logger.warning("Could not find matching species for key: " + speciesKey);
                return examples;
            }

            logger.info("Extracting gene IDs from species: " + targetSpecies.getDisplayName());

            // Try multiple sources to get gene IDs
            examples.addAll(extractGeneIdsFromSequenceFiles(targetSpecies));

            if (examples.size() < 5) {
                // If not enough from sequence files, try annotation files
                examples.addAll(extractGeneIdsFromAnnotationFiles(targetSpecies));
            }

            if (examples.size() < 5) {
                // If still not enough, try GFF files
                examples.addAll(extractGeneIdsFromGffFiles(targetSpecies));
            }

            // Remove duplicates and limit to 5-10 examples
            java.util.Set<String> uniqueExamples = new java.util.LinkedHashSet<>(examples);
            java.util.List<String> uniqueList = new java.util.ArrayList<>(uniqueExamples);
            examples.clear();
            examples.addAll(uniqueList.subList(0, Math.min(10, uniqueList.size())));

        } catch (Exception e) {
            logger.warning("Could not extract example genes from species data: " + e.getMessage());
        }

        return examples;
    }

    /**
     * Find the species that best matches the given key
     */
    private SpeciesInfo findMatchingSpecies(String speciesKey) {
        for (SpeciesInfo species : speciesManager.getAllSpecies()) {
            // Exact match on species directory name (most precise - includes version)
            if (species.getSpeciesDirectoryName().equals(speciesKey)) {
                return species;
            }

            // Fallback: match on display name (more specific)
            if (species.getDisplayName().toLowerCase().contains(speciesKey.toLowerCase())) {
                return species;
            }

            // Last resort: match on species name contains (less precise)
            if (species.getSpeciesName().toLowerCase().contains(speciesKey.toLowerCase())) {
                return species;
            }
        }
        return null;
    }

    /**
     * Extract gene IDs from sequence files
     */
    private java.util.List<String> extractGeneIdsFromSequenceFiles(SpeciesInfo species) {
        java.util.List<String> examples = new java.util.ArrayList<>();

        try {
            // Use the species directory path from SpeciesInfo instead of just the name
            java.io.File speciesDir = species.getSpeciesDir();
            if (speciesDir == null || !speciesDir.exists()) {
                return examples;
            }

            java.io.File sequenceDir = new java.io.File(speciesDir, "Sequence");
            if (!sequenceDir.exists()) {
                return examples;
            }

            // Look for transcript files first (most likely to have gene IDs)
            java.io.File[] transcriptFiles = sequenceDir.listFiles((dir, name) ->
                name.toLowerCase().contains("transcript") &&
                (GenomeFileExtensions.isGenomeFasta(name)));

            if (transcriptFiles != null && transcriptFiles.length > 0) {
                examples.addAll(extractGeneIdsFromFasta(transcriptFiles[0], 5));
            }

            // If no transcript files, try any FASTA files
            if (examples.isEmpty()) {
                java.io.File[] fastaFiles = sequenceDir.listFiles((dir, name) ->
                    GenomeFileExtensions.isGenomeFasta(name));

                if (fastaFiles != null && fastaFiles.length > 0) {
                    examples.addAll(extractGeneIdsFromFasta(fastaFiles[0], 5));
                }
            }
        } catch (Exception e) {
            logger.warning("Error extracting from sequence files: " + e.getMessage());
        }

        return examples;
    }

    /**
     * Extract gene IDs from annotation files
     */
    private java.util.List<String> extractGeneIdsFromAnnotationFiles(SpeciesInfo species) {
        java.util.List<String> examples = new java.util.ArrayList<>();

        try {
            // Use the species directory path from SpeciesInfo
            java.io.File speciesDir = species.getSpeciesDir();
            if (speciesDir == null || !speciesDir.exists()) {
                return examples;
            }

            java.io.File annotationDir = new java.io.File(speciesDir, "Annotation");
            if (!annotationDir.exists()) {
                return examples;
            }

            // Look for TSV files that might contain gene IDs
            java.io.File[] tsvFiles = annotationDir.listFiles((dir, name) ->
                name.endsWith(".tsv") || name.endsWith(".txt"));

            if (tsvFiles != null && tsvFiles.length > 0) {
                examples.addAll(extractGeneIdsFromTsv(tsvFiles[0], 5));
            }
        } catch (Exception e) {
            logger.warning("Error extracting from annotation files: " + e.getMessage());
        }

        return examples;
    }

    /**
     * Extract gene IDs from GFF files
     */
    private java.util.List<String> extractGeneIdsFromGffFiles(SpeciesInfo species) {
        java.util.List<String> examples = new java.util.ArrayList<>();

        try {
            // Use the species directory path from SpeciesInfo
            java.io.File speciesDir = species.getSpeciesDir();
            if (speciesDir == null || !speciesDir.exists()) {
                return examples;
            }

            // Look for GFF files in the species directory
            java.io.File[] gffFiles = speciesDir.listFiles((dir, name) ->
                name.toLowerCase().endsWith(".gff") || name.toLowerCase().endsWith(".gff3"));

            if (gffFiles != null && gffFiles.length > 0) {
                examples.addAll(extractGeneIdsFromGff(gffFiles[0], 5));
            }
        } catch (Exception e) {
            logger.warning("Error extracting from GFF files: " + e.getMessage());
        }

        return examples;
    }

    /**
     * Extract gene IDs from TSV file
     */
    private java.util.List<String> extractGeneIdsFromTsv(java.io.File tsvFile, int maxCount) {
        java.util.List<String> geneIds = new java.util.ArrayList<>();

        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(tsvFile))) {
            String line;
            int count = 0;
            boolean firstLine = true;

            while ((line = reader.readLine()) != null && count < maxCount) {
                if (firstLine) {
                    firstLine = false; // Skip header
                    continue;
                }

                String[] columns = line.split("\t");
                if (columns.length > 0) {
                    String geneId = columns[0].trim();
                    if (!geneId.isEmpty() && !geneId.startsWith("#")) {
                        geneIds.add(geneId);
                        count++;
                    }
                }
            }
        } catch (Exception e) {
            logger.warning("Error reading TSV file " + tsvFile.getName() + ": " + e.getMessage());
        }

        return geneIds;
    }

    /**
     * Extract gene IDs from GFF file
     */
    private java.util.List<String> extractGeneIdsFromGff(java.io.File gffFile, int maxCount) {
        java.util.List<String> geneIds = new java.util.ArrayList<>();

        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(gffFile))) {
            String line;
            int count = 0;

            while ((line = reader.readLine()) != null && count < maxCount) {
                if (line.startsWith("#")) {
                    continue; // Skip comments
                }

                String[] columns = line.split("\t");
                if (columns.length >= 9 && columns[2].equals("gene")) {
                    String attributes = columns[8];
                    String[] attrParts = attributes.split(";");
                    for (String attr : attrParts) {
                        if (attr.startsWith("ID=") || attr.startsWith("gene_id=")) {
                            String geneId = attr.split("=")[1].trim();
                            geneIds.add(geneId);
                            count++;
                            break;
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warning("Error reading GFF file " + gffFile.getName() + ": " + e.getMessage());
        }

        return geneIds;
    }

    /**
     * Extract gene IDs from FASTA file
     */
    private java.util.List<String> extractGeneIdsFromFasta(java.io.File fastaFile, int maxCount) {
        java.util.List<String> geneIds = new java.util.ArrayList<>();

        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(fastaFile))) {
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null && count < maxCount) {
                if (line.startsWith(">")) {
                    // Extract gene ID from header
                    String header = line.substring(1).trim();
                    String geneId = header.split("\\s+")[0]; // Take first token
                    if (!geneId.isEmpty()) {
                        geneIds.add(geneId);
                        count++;
                    }
                }
            }
        } catch (Exception e) {
            logger.warning("Error reading FASTA file " + fastaFile.getName() + ": " + e.getMessage());
        }

        return geneIds;
    }

    /**
     * Update placeholder text based on selected species
     */
    private void updatePlaceholderForSpecies() {
        if (currentSpecies == null) {
            geneIdField.setPlaceholder(I18n.t("dialog.geneInfo.placeholder.selectSpecies"));
            exampleButton.setEnabled(false);
        } else {
            // Use species directory name as key for precise version matching
            String speciesKey = currentSpecies.getSpeciesDirectoryName();
            initializeExampleGenes(speciesKey);

            String placeholder = speciesExamplePlaceholders.get(speciesKey);
            if (placeholder != null) {
                geneIdField.setPlaceholder(placeholder);
            } else {
                geneIdField.setPlaceholder(I18n.t("dialog.geneInfo.placeholder.geneId",
                    "name", currentSpecies.getSpeciesName()));
            }
            exampleButton.setEnabled(true);
        }
    }

    /**
     * Show example gene IDs popup menu
     */
    private void showExampleGenesPopup() {
        if (currentSpecies == null) {
            showWarning(I18n.t("dialog.geneInfo.message.selectSpeciesForExamples"));
            return;
        }

        String speciesKey = currentSpecies.getSpeciesDirectoryName();
        initializeExampleGenes(speciesKey);

        java.util.List<String> examples = speciesExampleGenes.get(speciesKey);
        if (examples == null || examples.isEmpty()) {
            showWarning(I18n.t("dialog.geneInfo.message.noExampleGenes"));
            return;
        }

        // Create popup menu
        javax.swing.JPopupMenu popupMenu = new javax.swing.JPopupMenu(I18n.t("dialog.geneInfo.menu.exampleGeneIds"));

        // Add header
        javax.swing.JLabel headerLabel = new javax.swing.JLabel(I18n.t("dialog.geneInfo.label.exampleGeneIdsFor",
            "species", currentSpecies.getDisplayName()));
        headerLabel.setFont(SimpleGenomeHubStyle.bold(headerLabel.getFont(), 12f));
        headerLabel.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        popupMenu.add(headerLabel);
        popupMenu.addSeparator();

        // Add example gene IDs
        for (String geneId : examples) {
            javax.swing.JMenuItem geneItem = new javax.swing.JMenuItem(geneId);
            geneItem.addActionListener(e -> {
                geneIdField.setText(geneId);
                geneIdField.requestFocus();
                // Optionally trigger search automatically
                // searchForGene();
            });
            popupMenu.add(geneItem);
        }

        // Show popup menu below the example button
        popupMenu.show(exampleButton, 0, exampleButton.getHeight());
    }
    
    /**
     * Enable/disable main tabs
     */
    private void setTabsEnabled(boolean enabled) {
        for (int i = 0; i < mainTabs.getTabCount(); i++) {
            mainTabs.setEnabledAt(i, enabled);
        }
    }
    
    /**
     * Create tab icon (placeholder for now)
     */
    private Icon createTabIcon(String type) {
        // Simple colored circle as icon
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Color color;
                switch (type) {
                    case "sequence":
                        color = new Color(70, 130, 180);    // Steel blue
                        break;
                    case "annotation":
                        color = new Color(255, 140, 0);     // Dark orange
                        break;
                    case "expression":
                        color = new Color(220, 20, 60);     // Crimson
                        break;
                    case "structure":
                        color = new Color(50, 205, 50);     // Lime green
                        break;
                    default:
                        color = Color.GRAY;
                        break;
                }
                
                g.setColor(color);
                g.fillOval(x, y, 12, 12);
                g.setColor(color.darker());
                g.drawOval(x, y, 12, 12);
            }
            
            @Override
            public int getIconWidth() { return 12; }
            
            @Override
            public int getIconHeight() { return 12; }
        };
    }
    
    // Utility methods for showing dialogs
    private void showInfo(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.INFORMATION_MESSAGE);
    }
    
    private void showWarning(String message) {
        JOptionPane.showMessageDialog(this, message, I18n.t("common.warning"), JOptionPane.WARNING_MESSAGE);
    }
    
    private void showError(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.ERROR_MESSAGE);
    }

    private void openBlastAnalysisForSequence(SpeciesInfo species, BlastConfig.SequenceType sequenceType,
                                              String fastaSequence) {
        if (species == null) {
            showWarning(I18n.t("dialog.geneInfo.message.selectDbBeforeBlast"));
            return;
        }

        if (fastaSequence == null || fastaSequence.trim().isEmpty()) {
            showWarning(I18n.t("dialog.geneInfo.message.noSequenceForBlast"));
            return;
        }

        try {
            BlastDialog dialog = new BlastDialog(this, species, speciesManager, sequenceType, fastaSequence);
            dialog.setVisible(true);
        } catch (Exception e) {
            logger.severe("Failed to open BLAST Analysis dialog: " + e.getMessage());
            showError(I18n.t("dialog.geneInfo.title.blastError"),
                I18n.t("dialog.geneInfo.error.blastOpenFailed", "error", e.getMessage()));
        }
    }
    
    // Inner classes for panel components will be implemented separately
    
    /**
     * Sequence information display panel
     */
    private class SequenceInfoPanel extends JPanel {
        
        private JTabbedPane sequenceTabs;
        private JTextArea transcriptArea;
        private JTextArea cdsArea;
        private JTextArea proteinArea;
        private JLabel statsLabel;
        private JButton runBlastButton;
        private GeneSearchResult currentResult;
        
        public SequenceInfoPanel() {
            initializeComponents();
            setupLayout();
            setupEventHandlers();
        }
        
        private void initializeComponents() {
            sequenceTabs = new JTabbedPane();
            
            // Create text areas for different sequence types
            transcriptArea = new JTextArea(15, 80);
            transcriptArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
            transcriptArea.setEditable(false);
            transcriptArea.setLineWrap(true);
            transcriptArea.setWrapStyleWord(false);
            
            cdsArea = new JTextArea(15, 80);
            cdsArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
            cdsArea.setEditable(false);
            cdsArea.setLineWrap(true);
            cdsArea.setWrapStyleWord(false);
            
            proteinArea = new JTextArea(15, 80);
            proteinArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
            proteinArea.setEditable(false);
            proteinArea.setLineWrap(true);
            proteinArea.setWrapStyleWord(false);
            
            // Add scroll panes
            sequenceTabs.addTab(I18n.t("dialog.geneInfo.tab.transcript"), new JScrollPane(transcriptArea));
            sequenceTabs.addTab(I18n.t("dialog.geneInfo.tab.cds"), new JScrollPane(cdsArea));
            sequenceTabs.addTab(I18n.t("dialog.geneInfo.tab.protein"), new JScrollPane(proteinArea));
            
            // Stats and controls
            statsLabel = new JLabel(I18n.t("dialog.geneInfo.status.noSequenceData"));
            runBlastButton = new JButton(I18n.t("dialog.geneInfo.button.runBlast"));
            runBlastButton.setEnabled(false);
        }
        
        private void setupLayout() {
            setLayout(new BorderLayout());
            
            add(sequenceTabs, BorderLayout.CENTER);
            
            // Bottom panel for stats and controls
            JPanel bottomPanel = new JPanel(new BorderLayout());
            bottomPanel.setBorder(BorderFactory.createEtchedBorder());
            bottomPanel.add(statsLabel, BorderLayout.WEST);

            JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
            buttonPanel.add(runBlastButton);
            bottomPanel.add(buttonPanel, BorderLayout.EAST);

            add(bottomPanel, BorderLayout.SOUTH);
        }

        private void setupEventHandlers() {
            runBlastButton.addActionListener(e -> runBlastAnalysis());
            sequenceTabs.addChangeListener(e -> updateBlastButtonState());
        }
        
        public void loadGeneData(GeneSearchResult result) {
            this.currentResult = result;
            
            if (result == null || !result.hasSequenceData()) {
                clearData();
                statsLabel.setText(I18n.t("dialog.geneInfo.status.noSequenceForGene",
                    "gene", result != null ? result.getGeneId()
                        : I18n.t("dialog.geneInfo.value.unknown")));
                return;
            }
            
            Map<String, String> sequences = result.getSequences();
            
            // Load transcript sequence
            String transcript = sequences.get("transcript");
            String transcriptHeader = sequences.get("transcript_header");
            if (transcript != null && !transcript.isEmpty()) {
                transcriptArea.setText((transcriptHeader != null ? transcriptHeader + "\n" : "") + 
                                     formatSequence(transcript));
            } else {
                transcriptArea.setText(I18n.t("dialog.geneInfo.message.noTranscript"));
            }
            
            // Load CDS sequence
            String cds = sequences.get("cds");
            String cdsHeader = sequences.get("cds_header");
            if (cds != null && !cds.isEmpty()) {
                cdsArea.setText((cdsHeader != null ? cdsHeader + "\n" : "") + 
                               formatSequence(cds));
            } else {
                cdsArea.setText(I18n.t("dialog.geneInfo.message.noCds"));
            }
            
            // Load protein sequence
            String protein = sequences.get("protein");
            String proteinHeader = sequences.get("protein_header");
            if (protein != null && !protein.isEmpty()) {
                proteinArea.setText((proteinHeader != null ? proteinHeader + "\n" : "") + 
                                   formatSequence(protein));
            } else {
                proteinArea.setText(I18n.t("dialog.geneInfo.message.noProtein"));
            }
            
            // Update stats
            updateStats(sequences);
            updateBlastButtonState();
        }
        
        private String formatSequence(String sequence) {
            if (sequence == null || sequence.isEmpty()) {
                return "";
            }
            
            // Format sequence with 80 characters per line
            StringBuilder formatted = new StringBuilder();
            for (int i = 0; i < sequence.length(); i += 80) {
                int end = Math.min(i + 80, sequence.length());
                formatted.append(sequence.substring(i, end)).append("\n");
            }
            return formatted.toString();
        }
        
        private void updateStats(Map<String, String> sequences) {
            int transcriptLen = getSequenceLength(sequences.get("transcript"));
            int cdsLen = getSequenceLength(sequences.get("cds"));
            int proteinLen = getSequenceLength(sequences.get("protein"));
            
            String stats = I18n.t("dialog.geneInfo.status.sequencesLoaded",
                "transcript", transcriptLen, "cds", cdsLen, "protein", proteinLen);
            statsLabel.setText(stats);
        }
        
        private int getSequenceLength(String sequence) {
            return sequence != null ? sequence.replaceAll("\\s", "").length() : 0;
        }

        private void runBlastAnalysis() {
            BlastSequenceSelection selection = getCurrentBlastSequenceSelection();
            if (selection == null) {
                updateBlastButtonState();
                return;
            }

            GeneInfoViewerDialog.this.openBlastAnalysisForSequence(
                currentResult != null ? currentResult.getSpecies() : null,
                selection.sequenceType,
                selection.fastaSequence
            );
        }

        private BlastSequenceSelection getCurrentBlastSequenceSelection() {
            if (currentResult == null || !currentResult.hasSequenceData()) {
                return null;
            }

            int selectedIndex = sequenceTabs.getSelectedIndex();
            String sequenceKey;
            BlastConfig.SequenceType sequenceType;
            String defaultHeaderSuffix;

            switch (selectedIndex) {
                case 0:
                    sequenceKey = "transcript";
                    sequenceType = BlastConfig.SequenceType.TRANSCRIPT;
                    defaultHeaderSuffix = "transcript";
                    break;
                case 1:
                    sequenceKey = "cds";
                    sequenceType = BlastConfig.SequenceType.CDS;
                    defaultHeaderSuffix = "cds";
                    break;
                case 2:
                    sequenceKey = "protein";
                    sequenceType = BlastConfig.SequenceType.PROTEIN;
                    defaultHeaderSuffix = "protein";
                    break;
                default:
                    return null;
            }

            String sequence = currentResult.getSequence(sequenceKey);
            if (sequence == null || sequence.trim().isEmpty()) {
                return null;
            }

            String header = currentResult.getSequenceHeader(sequenceKey);
            String fastaSequence = buildFastaSequence(header,
                currentResult.getGeneId() + "_" + defaultHeaderSuffix, sequence);
            return new BlastSequenceSelection(sequenceType, fastaSequence);
        }

        private String buildFastaSequence(String header, String fallbackHeader, String sequence) {
            String cleanedSequence = sequence != null ? sequence.replaceAll("\\s", "") : "";
            if (cleanedSequence.isEmpty()) {
                return "";
            }

            String headerLine = (header != null && !header.trim().isEmpty()) ? header.trim() : ">" + fallbackHeader;
            if (!headerLine.startsWith(">")) {
                headerLine = ">" + headerLine;
            }

            return headerLine + "\n" + formatSequence(cleanedSequence).trim();
        }

        private void updateBlastButtonState() {
            runBlastButton.setEnabled(getCurrentBlastSequenceSelection() != null);
        }
        
        private void exportSequences() {
            if (currentResult == null) return;
            
            JFileChooser fileChooser = new JFileChooser();
            fileChooser.setDialogTitle(I18n.t("dialog.geneInfo.button.exportSequences"));
            fileChooser.setSelectedFile(new File(currentResult.getGeneId() + "_sequences.fasta"));
            
            if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    File outputFile = fileChooser.getSelectedFile();
                    exportSequencesToFile(outputFile);
                    JOptionPane.showMessageDialog(this, 
                        I18n.t("dialog.geneInfo.message.sequencesExported", "path", outputFile.getAbsolutePath()),
                        I18n.t("dialog.geneInfo.title.exportSuccess"), JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.geneInfo.error.sequencesExportFailed", "error", e.getMessage()),
                        I18n.t("dialog.geneInfo.title.exportFailed"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }
        
        private void exportSequencesToFile(File outputFile) throws Exception {
            Map<String, String> sequences = currentResult.getSequences();
            
            try (PrintWriter writer = new PrintWriter(new FileWriter(outputFile))) {
                // Export transcript
                String transcript = sequences.get("transcript");
                if (transcript != null && !transcript.isEmpty()) {
                    writer.println(resolveExportHeader("transcript", currentResult.getGeneId() + "_transcript"));
                    writer.println(transcript.replaceAll("\\s", ""));
                }
                
                // Export CDS
                String cds = sequences.get("cds");
                if (cds != null && !cds.isEmpty()) {
                    writer.println(resolveExportHeader("cds", currentResult.getGeneId() + "_cds"));
                    writer.println(cds.replaceAll("\\s", ""));
                }
                
                // Export protein
                String protein = sequences.get("protein");
                if (protein != null && !protein.isEmpty()) {
                    writer.println(resolveExportHeader("protein", currentResult.getGeneId() + "_protein"));
                    writer.println(protein.replaceAll("\\s", ""));
                }
            }
        }

        private String resolveExportHeader(String sequenceKey, String fallbackHeader) {
            String header = currentResult.getSequenceHeader(sequenceKey);
            if (header == null || header.trim().isEmpty()) {
                return ">" + fallbackHeader;
            }
            header = header.trim();
            return header.startsWith(">") ? header : ">" + header;
        }
        
        public void clearData() {
            transcriptArea.setText("");
            cdsArea.setText("");
            proteinArea.setText("");
            statsLabel.setText(I18n.t("dialog.geneInfo.status.noSequenceData"));
            runBlastButton.setEnabled(false);
            currentResult = null;
        }

        boolean hasExportableData() {
            return currentResult != null && currentResult.hasSequenceData();
        }
        
        public void exportData(File exportDir, String prefix) throws Exception {
            if (currentResult != null && currentResult.hasSequenceData()) {
                File outputFile = new File(exportDir, prefix + "_sequences.fasta");
                exportSequencesToFile(outputFile);
            }
        }

        private class BlastSequenceSelection {
            private final BlastConfig.SequenceType sequenceType;
            private final String fastaSequence;

            private BlastSequenceSelection(BlastConfig.SequenceType sequenceType, String fastaSequence) {
                this.sequenceType = sequenceType;
                this.fastaSequence = fastaSequence;
            }
        }
    }
    
    /**
     * Annotation information display panel
     */
    private static class AnnotationInfoPanel extends JPanel {
        
        private JTabbedPane annotationTabs;
        private JTable otherTable;
        private JTable goTable;
        private JTable keggTable;
        private JTable allTable;
        private DefaultTableModel otherTableModel;
        private DefaultTableModel goTableModel;
        private DefaultTableModel keggTableModel;
        private DefaultTableModel allTableModel;
        private JLabel statsLabel;
        private GeneSearchResult currentResult;
        
        public AnnotationInfoPanel() {
            initializeComponents();
            setupLayout();
        }
        
        private void initializeComponents() {
            annotationTabs = new JTabbedPane();
            
            // Create table models
            String[] columnNames = {"Type", "ID", "Term", "Description"};
            otherTableModel = createAnnotationTableModel(columnNames);
            goTableModel = createAnnotationTableModel(columnNames);
            keggTableModel = createAnnotationTableModel(columnNames);
            allTableModel = createAnnotationTableModel(columnNames);
            
            // Create tables
            otherTable = new JTable(otherTableModel);
            goTable = new JTable(goTableModel);
            keggTable = new JTable(keggTableModel);
            allTable = new JTable(allTableModel);
            
            // Configure tables
            configureTable(otherTable);
            configureTable(goTable);
            configureTable(keggTable);
            configureTable(allTable);
            
            // Add to tabs - OTHER ANNOTATIONS FIRST as requested
            annotationTabs.addTab(I18n.t("dialog.geneInfo.tab.otherAnnotations"), new JScrollPane(otherTable));
            annotationTabs.addTab(I18n.t("dialog.geneInfo.tab.goAnnotations"), new JScrollPane(goTable));
            annotationTabs.addTab(I18n.t("dialog.geneInfo.tab.keggPathways"), new JScrollPane(keggTable));
            annotationTabs.addTab(I18n.t("dialog.geneInfo.tab.allAnnotations"), new JScrollPane(allTable));
            
            // Stats and controls
            statsLabel = new JLabel(I18n.t("dialog.geneInfo.status.noAnnotationData"));
        }
        
        private void configureTable(JTable table) {
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            table.setDefaultEditor(Object.class, createReadOnlyCellEditor());
            table.setRowHeight(26);
            installCellTooltips(table);
            table.getTableHeader().setReorderingAllowed(false);
            
            // Set column widths
            if (table.getColumnModel().getColumnCount() >= 4) {
                table.getColumnModel().getColumn(0).setPreferredWidth(80);  // Type
                table.getColumnModel().getColumn(1).setPreferredWidth(120); // ID
                table.getColumnModel().getColumn(2).setPreferredWidth(150); // Term
                table.getColumnModel().getColumn(3).setPreferredWidth(420); // Description
            }
        }

        private static void installCellTooltips(JTable table) {
            DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(JTable source, Object value, boolean isSelected,
                                                               boolean hasFocus, int row, int column) {
                    super.getTableCellRendererComponent(source, value, isSelected, hasFocus, row, column);
                    setToolTipText(value == null ? null : value.toString());
                    return this;
                }
            };
            for (int i = 0; i < table.getColumnCount(); i++) {
                table.getColumnModel().getColumn(i).setCellRenderer(renderer);
            }
        }

        private static void applyContentColumnWidths(JTable table) {
            int[] minimums = {70, 110, 150, 260};
            int[] maximums = {170, 260, 340, 620};
            int columns = Math.min(table.getColumnCount(), 4);
            for (int col = 0; col < columns; col++) {
                int width = minimums[col];
                for (int row = 0; row < table.getRowCount(); row++) {
                    Component component = table.prepareRenderer(table.getCellRenderer(row, col), row, col);
                    width = Math.max(width, component.getPreferredSize().width + 18);
                }
                width = Math.min(width, maximums[col]);
                table.getColumnModel().getColumn(col).setPreferredWidth(width);
            }
        }

        private static DefaultTableModel createAnnotationTableModel(String[] columnNames) {
            return new DefaultTableModel(columnNames, 0) {
                @Override
                public boolean isCellEditable(int row, int column) {
                    return true;
                }
            };
        }

        private static DefaultCellEditor createReadOnlyCellEditor() {
            JTextField field = new JTextField();
            field.setEditable(false);
            field.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
            DefaultCellEditor editor = new DefaultCellEditor(field);
            editor.setClickCountToStart(2);
            return editor;
        }
        
        private void setupLayout() {
            setLayout(new BorderLayout());
            
            add(annotationTabs, BorderLayout.CENTER);
            
            // Bottom panel for stats
            JPanel bottomPanel = new JPanel(new BorderLayout());
            bottomPanel.setBorder(BorderFactory.createEtchedBorder());
            bottomPanel.add(statsLabel, BorderLayout.WEST);
            
            add(bottomPanel, BorderLayout.SOUTH);
        }
        
        public void loadGeneData(GeneSearchResult result) {
            this.currentResult = result;
            
            if (result == null || !result.hasAnnotationData()) {
                clearData();
                statsLabel.setText(I18n.t("dialog.geneInfo.status.noAnnotationForGene",
                    "gene", result != null ? result.getGeneId()
                        : I18n.t("dialog.geneInfo.value.unknown")));
                return;
            }
            
            List<GeneAnnotationData.GeneAnnotation> annotations = result.getAnnotations();
            
            // Clear existing data
            otherTableModel.setRowCount(0);
            goTableModel.setRowCount(0);
            keggTableModel.setRowCount(0);
            allTableModel.setRowCount(0);
            
            // Separate annotations by type
            int goCount = 0, keggCount = 0, otherCount = 0;
            
            for (GeneAnnotationData.GeneAnnotation annotation : annotations) {
                String[] rowData = {
                    annotation.getType().getShortName(),
                    annotation.getAnnotationId() != null ? annotation.getAnnotationId() : "",
                    annotation.getTerm() != null ? annotation.getTerm() : "",
                    annotation.getDescription() != null ? annotation.getDescription() : ""
                };
                
                // Add to all table
                allTableModel.addRow(rowData);
                
                // Add to specific type tables
                if (annotation.getType() == GeneAnnotationData.AnnotationType.GO) {
                    goTableModel.addRow(rowData);
                    goCount++;
                } else if (annotation.getType() == GeneAnnotationData.AnnotationType.KEGG) {
                    keggTableModel.addRow(rowData);
                    keggCount++;
                } else {
                    // All other annotation types (Custom, InterPro, Pfam, etc.)
                    otherTableModel.addRow(rowData);
                    otherCount++;
                }
            }
            
            // Update stats
            String stats = I18n.t("dialog.geneInfo.status.annotationsLoaded",
                "total", annotations.size(), "other", otherCount,
                "go", goCount, "kegg", keggCount);
            statsLabel.setText(stats);
            
            applyContentColumnWidths(otherTable);
            applyContentColumnWidths(goTable);
            applyContentColumnWidths(keggTable);
            applyContentColumnWidths(allTable);
        }

        public void showLoadingState(String geneId) {
            clearData();
            statsLabel.setText(I18n.t("dialog.geneInfo.status.loadingAnnotations", "gene", geneId));
        }
        
        private void exportAnnotations() {
            if (currentResult == null) return;
            
            JFileChooser fileChooser = new JFileChooser();
            fileChooser.setDialogTitle(I18n.t("dialog.geneInfo.button.exportAnnotations"));
            fileChooser.setSelectedFile(new File(currentResult.getGeneId() + "_annotations.tsv"));
            
            if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    File outputFile = fileChooser.getSelectedFile();
                    exportAnnotationsToFile(outputFile);
                    JOptionPane.showMessageDialog(this, 
                        I18n.t("dialog.geneInfo.message.annotationsExported", "path", outputFile.getAbsolutePath()),
                        I18n.t("dialog.geneInfo.title.exportSuccess"), JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.geneInfo.error.annotationsExportFailed", "error", e.getMessage()),
                        I18n.t("dialog.geneInfo.title.exportFailed"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }
        
        private void exportAnnotationsToFile(File outputFile) throws Exception {
            try (PrintWriter writer = new PrintWriter(new FileWriter(outputFile))) {
                // Write header
                writer.println("Gene_ID\tType\tAnnotation_ID\tTerm\tDescription");
                
                // Write annotations
                List<GeneAnnotationData.GeneAnnotation> annotations = currentResult.getAnnotations();
                for (GeneAnnotationData.GeneAnnotation annotation : annotations) {
                    writer.printf("%s\t%s\t%s\t%s\t%s\n",
                        currentResult.getGeneId(),
                        annotation.getType().getShortName(),
                        annotation.getAnnotationId() != null ? annotation.getAnnotationId() : "",
                        annotation.getTerm() != null ? annotation.getTerm() : "",
                        annotation.getDescription() != null ? annotation.getDescription() : "");
                }
            }
        }
        
        public void clearData() {
            otherTableModel.setRowCount(0);
            goTableModel.setRowCount(0);
            keggTableModel.setRowCount(0);
            allTableModel.setRowCount(0);
            statsLabel.setText(I18n.t("dialog.geneInfo.status.noAnnotationData"));
            currentResult = null;
        }

        boolean hasExportableData() {
            return currentResult != null && currentResult.hasAnnotationData();
        }
        
        public void exportData(File exportDir, String prefix) throws Exception {
            if (currentResult != null && currentResult.hasAnnotationData()) {
                File outputFile = new File(exportDir, prefix + "_annotations.tsv");
                exportAnnotationsToFile(outputFile);
            }
        }
    }
    
    /**
     * Expression visualization panel
     */
    private static class ExpressionVisualizationPanel extends JPanel {
        
        private JTabbedPane experimentTabs;
        private JLabel statsLabel;
        private JButton heatmapButton;
        private GeneSearchResult currentResult;
        private Map<String, ExpressionExperimentPanel> experimentPanels;
        
        public ExpressionVisualizationPanel() {
            this.experimentPanels = new HashMap<>();
            initializeComponents();
            setupLayout();
            setupEventHandlers();
        }
        
        private void initializeComponents() {
            // Main tabbed pane for experiments
            experimentTabs = new JTabbedPane();
            
            // Stats and controls
            statsLabel = new JLabel(I18n.t("dialog.geneInfo.status.noExpressionData"));
            heatmapButton = new JButton(I18n.t("dialog.geneInfo.button.heatmap"));
            heatmapButton.setEnabled(false);
        }
        
        private void setupLayout() {
            setLayout(new BorderLayout());
            
            add(experimentTabs, BorderLayout.CENTER);
            
            // Bottom panel for stats and controls
            JPanel bottomPanel = new JPanel(new BorderLayout());
            bottomPanel.setBorder(BorderFactory.createEtchedBorder());
            bottomPanel.add(statsLabel, BorderLayout.WEST);
            
            JPanel buttonPanel = new JPanel(new FlowLayout());
            buttonPanel.add(heatmapButton);
            bottomPanel.add(buttonPanel, BorderLayout.EAST);
            
            add(bottomPanel, BorderLayout.SOUTH);
        }
        
        private void setupEventHandlers() {
            heatmapButton.addActionListener(e -> openMultiExperimentHeatmap());
        }
        
        public void loadGeneData(GeneSearchResult result) {
            // clearData() resets currentResult, so it must run before the new result is kept;
            // otherwise the expression exports lose their data source.
            clearData();
            
            if (result == null || !result.hasExpressionData()) {
                statsLabel.setText(I18n.t("dialog.geneInfo.status.noExpressionForGene",
                    "gene", result != null ? result.getGeneId()
                        : I18n.t("dialog.geneInfo.value.unknown")));
                return;
            }
            
            this.currentResult = result;
            
            Map<String, ExpressionData> expressionData = result.getExpressionData();
            int totalSamples = 0;
            
            // Create a panel for each experiment
            for (Map.Entry<String, ExpressionData> entry : expressionData.entrySet()) {
                String experimentId = entry.getKey();
                ExpressionData data = entry.getValue();
                
                // Create experiment panel with table and chart
                ExpressionExperimentPanel experimentPanel = new ExpressionExperimentPanel(experimentId, data, result.getGeneId());
                experimentPanels.put(experimentId, experimentPanel);
                
                // Add tab with experiment name
                String tabTitle = getExperimentDisplayName(experimentId);
                experimentTabs.addTab(tabTitle, experimentPanel);
                
                totalSamples += data.getExpressionValues().size();
            }
            
            // Update stats
            String stats = I18n.t("dialog.geneInfo.status.expressionLoaded",
                "experiments", expressionData.size(), "samples", totalSamples);
            statsLabel.setText(stats);
            
            heatmapButton.setEnabled(totalSamples > 0);
        }
        
        private String getExperimentDisplayName(String experimentId) {
            // Try to get a more user-friendly name based on experiment ID
            if (experimentId.contains("1758030625546")) {
                return I18n.t("dialog.geneInfo.tab.experiment.pineapplePeel",
                    "id", experimentId.substring(experimentId.length() - 6));
            } else if (experimentId.contains("1758032734365")) {
                return I18n.t("dialog.geneInfo.tab.experiment.ethyleneFlowering",
                    "id", experimentId.substring(experimentId.length() - 6));
            } else if (experimentId.contains("1758079627381")) {
                return I18n.t("dialog.geneInfo.tab.experiment.fruitDevelopment",
                    "id", experimentId.substring(experimentId.length() - 6));
            } else {
                return experimentId.length() > 12 ? experimentId.substring(0, 12) + "..." : experimentId;
            }
        }
        
        private void exportAllExpressionData() {
            if (currentResult == null) return;
            
            JFileChooser fileChooser = new JFileChooser();
            fileChooser.setDialogTitle(I18n.t("dialog.geneInfo.button.exportAllExpression"));
            fileChooser.setSelectedFile(new File(currentResult.getGeneId() + "_all_expression.tsv"));
            
            if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    File outputFile = fileChooser.getSelectedFile();
                    exportExpressionToFile(outputFile);
                    JOptionPane.showMessageDialog(this, 
                        I18n.t("dialog.geneInfo.message.expressionExported", "path", outputFile.getAbsolutePath()),
                        I18n.t("dialog.geneInfo.title.exportSuccess"), JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.geneInfo.error.expressionExportFailed", "error", e.getMessage()),
                        I18n.t("dialog.geneInfo.title.exportFailed"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }
        
        private void exportExpressionToFile(File outputFile) throws Exception {
            try (PrintWriter writer = new PrintWriter(new FileWriter(outputFile))) {
                // Write header
                writer.println("Gene_ID\tExperiment\tSample\tExpression_Value");
                
                // Write expression data
                Map<String, ExpressionData> expressionData = currentResult.getExpressionData();
                for (Map.Entry<String, ExpressionData> entry : expressionData.entrySet()) {
                    String experimentId = entry.getKey();
                    ExpressionData data = entry.getValue();
                    
                    for (Map.Entry<String, Double> sampleEntry : data.getExpressionValues().entrySet()) {
                        writer.printf("%s\t%s\t%s\t%.6f\n",
                            currentResult.getGeneId(),
                            experimentId,
                            sampleEntry.getKey(),
                            sampleEntry.getValue());
                    }
                }
            }
        }
        
        /**
         * Exports the values of the experiment the user is currently looking at.
         */
        void exportCurrentExperimentData() {
            Component selected = experimentTabs.getSelectedComponent();
            if (selected instanceof ExpressionExperimentPanel) {
                ((ExpressionExperimentPanel) selected).exportExperimentData();
            }
        }

        boolean hasExportableData() {
            return currentResult != null && currentResult.hasExpressionData();
        }

        private void openMultiExperimentHeatmap() {
            if (currentResult == null || !currentResult.hasExpressionData()) {
                return;
            }
            Map<String, ExpressionData> expressionData = currentResult.getExpressionData();
            Map<String, String> labels = new LinkedHashMap<>();
            for (String experimentId : expressionData.keySet()) {
                labels.put(experimentId, getHeatmapExperimentLabel(experimentId));
            }
            MultiExperimentHeatmapDialog dialog = new MultiExperimentHeatmapDialog(
                SwingUtilities.getWindowAncestor(this), currentResult.getGeneId(),
                expressionData, labels);
            dialog.setVisible(true);
        }

        /** Full experiment title for the heatmap's group band; the ID stays as the fallback. */
        private String getHeatmapExperimentLabel(String experimentId) {
            SpeciesInfo species = currentResult != null ? currentResult.getSpecies() : null;
            if (species != null) {
                ExpressionExperiment experiment = species.getExpressionExperiment(experimentId);
                if (experiment != null && experiment.getTitle() != null
                        && !experiment.getTitle().trim().isEmpty()) {
                    return experiment.getTitle().trim();
                }
            }
            return experimentId;
        }
        
        public void clearData() {
            experimentTabs.removeAll();
            experimentPanels.clear();
            statsLabel.setText(I18n.t("dialog.geneInfo.status.noExpressionData"));
            heatmapButton.setEnabled(false);
            currentResult = null;
        }
        
        public void exportData(File exportDir, String prefix) throws Exception {
            if (currentResult != null && currentResult.hasExpressionData()) {
                File outputFile = new File(exportDir, prefix + "_expression.tsv");
                exportExpressionToFile(outputFile);
            }
        }
    }
    
    /**
     * Individual experiment panel with table and chart visualization
     */
    private static class ExpressionExperimentPanel extends JPanel {
        
        private String experimentId;
        private ExpressionData expressionData;
        private String geneId;
        
        private JTable dataTable;
        private DefaultTableModel tableModel;
        private JPanel chartPanel;
        private BarChartPanel chartView;
        private JLabel statsLabel;
        
        public ExpressionExperimentPanel(String experimentId, ExpressionData expressionData, String geneId) {
            this.experimentId = experimentId;
            this.expressionData = expressionData;
            this.geneId = geneId;
            
            initializeComponents();
            setupLayout();
            setupEventHandlers();
            loadData();
        }
        
        private void initializeComponents() {
            // Create table for detailed data
            String[] columnNames = {"Sample ID", "Expression Value", "Rank"};
            tableModel = new DefaultTableModel(columnNames, 0) {
                @Override
                public boolean isCellEditable(int row, int column) {
                    return false;
                }
                
                @Override
                public Class<?> getColumnClass(int columnIndex) {
                    switch (columnIndex) {
                        case 0: return String.class;     // Sample ID
                        case 1: return Double.class;     // Expression Value (for proper numeric sorting)
                        case 2: return Integer.class;    // Rank
                        default: return String.class;
                    }
                }
            };
            
            dataTable = new JTable(tableModel);
            dataTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            dataTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
            dataTable.getTableHeader().setReorderingAllowed(false);
            
            // Enable sorting with TableRowSorter (like BLAST Panel)
            TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(tableModel);
            dataTable.setRowSorter(sorter);
            
            // Set column widths
            if (dataTable.getColumnModel().getColumnCount() >= 3) {
                dataTable.getColumnModel().getColumn(0).setPreferredWidth(200); // Sample ID
                dataTable.getColumnModel().getColumn(1).setPreferredWidth(120); // Expression Value
                dataTable.getColumnModel().getColumn(2).setPreferredWidth(80);  // Rank
            }
            
            // Chart panel: one persistent view that paints from the table's current order. Rebuilding
            // the view on every selection/sort was what left the right side blank.
            chartPanel = new JPanel(new BorderLayout());
            chartPanel.setPreferredSize(new Dimension(600, 300));
            chartPanel.setBorder(BorderFactory.createTitledBorder(
                I18n.t("dialog.geneInfo.section.expressionChart")));
            chartPanel.setBackground(Color.WHITE);
            chartView = new BarChartPanel();
            chartView.setBackground(Color.WHITE);
            chartPanel.add(chartView, BorderLayout.CENTER);
            
            // Controls
            statsLabel = new JLabel(I18n.t("dialog.geneInfo.status.loadingExpression"));
        }
        
        private void setupLayout() {
            setLayout(new BorderLayout());
            
            // Split pane: table on left, chart on right
            JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
            SimpleGenomeHubUi.styleSplitPane(splitPane);
            splitPane.setLeftComponent(new JScrollPane(dataTable));
            splitPane.setRightComponent(chartPanel);
            splitPane.setDividerLocation(350);
            splitPane.setResizeWeight(0.4);
            
            add(splitPane, BorderLayout.CENTER);
            
            // Bottom panel for stats
            JPanel bottomPanel = new JPanel(new BorderLayout());
            bottomPanel.setBorder(BorderFactory.createEtchedBorder());
            bottomPanel.add(statsLabel, BorderLayout.WEST);
            
            add(bottomPanel, BorderLayout.SOUTH);
        }
        
        private void setupEventHandlers() {
            // The chart paints from the table in view order, so it only needs a repaint:
            // selecting a row highlights its bar, sorting redraws the bars in the new order.
            dataTable.getSelectionModel().addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    chartView.repaint();
                }
            });
            dataTable.getRowSorter().addRowSorterListener(e -> {
                if (e.getType() == javax.swing.event.RowSorterEvent.Type.SORTED) {
                    chartView.repaint();
                }
            });
        }
        
        private void loadData() {
            // Clear existing data
            tableModel.setRowCount(0);
            
            // Sort expression values for initial ranking (users can re-sort via table headers)
            List<Map.Entry<String, Double>> sortedEntries = new ArrayList<>(expressionData.getExpressionValues().entrySet());
            sortedEntries.sort((a, b) -> Double.compare(b.getValue(), a.getValue())); // Descending order
            
            // Load data into table with proper data types for sorting
            for (int i = 0; i < sortedEntries.size(); i++) {
                Map.Entry<String, Double> entry = sortedEntries.get(i);
                Object[] rowData = {
                    entry.getKey(),           // String: Sample ID
                    entry.getValue(),         // Double: Expression Value (for proper numeric sorting)
                    i + 1                     // Integer: Rank
                };
                tableModel.addRow(rowData);
            }
            
            // Update stats
            double maxValue = sortedEntries.isEmpty() ? 0.0 : sortedEntries.get(0).getValue();
            double minValue = sortedEntries.isEmpty() ? 0.0 : sortedEntries.get(sortedEntries.size() - 1).getValue();
            double avgValue = sortedEntries.stream().mapToDouble(Map.Entry::getValue).average().orElse(0.0);
            
            String stats = I18n.t("dialog.geneInfo.status.experimentStats",
                "experiment", getShortExperimentName(), "samples", sortedEntries.size(),
                "max", String.format("%.3f", maxValue), "min", String.format("%.3f", minValue),
                "avg", String.format("%.3f", avgValue));
            statsLabel.setText(stats);
            
            // Refresh the chart
            refreshChart();
        }
        
        private String getShortExperimentName() {
            if (experimentId.length() > 15) {
                return experimentId.substring(0, 15) + "...";
            }
            return experimentId;
        }
        
        /**
         * One persistent chart view. It paints from the table in view order, so a repaint is
         * enough after sorting or selection; nothing is rebuilt and no layout is lost.
         */
        private class BarChartPanel extends JPanel {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                drawBarChart(g);
            }
        }
        
        private void drawBarChart(Graphics g) {
            int panelWidth = chartView.getWidth();
            int panelHeight = chartView.getHeight();
            if (panelWidth <= 0 || panelHeight <= 0) {
                return;
            }
            if (expressionData == null || expressionData.getExpressionValues().isEmpty()) {
                g.setColor(Color.GRAY);
                g.drawString("No expression data to display", 50, 150);
                return;
            }
            
            Graphics2D g2d = (Graphics2D) g;
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            
            // Get data in the same order as the current table sorting
            List<Map.Entry<String, Double>> chartData = new ArrayList<>();
            
            // Extract data from table in its current sorted order
            int rowCount = Math.min(20, dataTable.getRowCount()); // Show top 20 for visibility
            for (int i = 0; i < rowCount; i++) {
                String sampleId = (String) dataTable.getValueAt(i, 0);
                Double expressionValue = (Double) dataTable.getValueAt(i, 1);
                chartData.add(new AbstractMap.SimpleEntry<>(sampleId, expressionValue));
            }
            
            if (chartData.isEmpty()) return;
            
            int selectedRow = dataTable.getSelectedRow();
            
            // Chart dimensions - leave more space for sample labels
            int width = panelWidth - 40;
            int height = panelHeight - 120; // More space for labels
            if (width <= 0 || height <= 0) {
                return;
            }
            int x = 20;
            int y = 40;
            
            // Calculate bar dimensions
            int barWidth = Math.max(15, (width / chartData.size()) - 2);
            double maxValue = chartData.stream().mapToDouble(Map.Entry::getValue).max().orElse(1.0);
            
            // Draw bars with sample name labels
            for (int i = 0; i < chartData.size(); i++) {
                Map.Entry<String, Double> entry = chartData.get(i);
                double value = entry.getValue();
                String sampleName = entry.getKey();
                int barHeight = (int) ((value / maxValue) * height);
                
                int barX = x + i * (barWidth + 2);
                int barY = y + height - barHeight;
                
                // Color gradient based on expression value (not position); the selected row
                // is highlighted so the table selection has a visible meaning.
                float valueRatio = (float) (value / maxValue);
                Color barColor = new Color(
                    (int) (70 + valueRatio * 100),   // Red component
                    (int) (130 + valueRatio * 70),   // Green component  
                    (int) (180 + valueRatio * 75)    // Blue component
                );
                if (i == selectedRow) {
                    barColor = new Color(224, 122, 30);
                }
                
                g2d.setColor(barColor);
                g2d.fillRect(barX, barY, barWidth, barHeight);
                
                if (i == selectedRow) {
                    g2d.setColor(new Color(120, 55, 10));
                    g2d.setStroke(new BasicStroke(2f));
                    g2d.drawRect(barX - 1, barY - 1, barWidth + 1, Math.max(1, barHeight) + 1);
                    g2d.setStroke(new BasicStroke(1f));
                }
                
                // Draw value on top of bar
                g2d.setColor(Color.BLACK);
                g2d.setFont(SimpleGenomeHubStyle.FONT_ARIAL_PLAIN_9);
                String valueStr = String.format("%.1f", value);
                int valueWidth = g2d.getFontMetrics().stringWidth(valueStr);
                g2d.drawString(valueStr, barX + (barWidth - valueWidth) / 2, barY - 2);
                
                // Draw sample name at bottom (rotated for better fit)
                g2d.setFont(SimpleGenomeHubStyle.FONT_ARIAL_PLAIN_8);
                AffineTransform originalTransform = g2d.getTransform();
                g2d.translate(barX + barWidth / 2, y + height + 15);
                g2d.rotate(-Math.PI / 4); // 45-degree rotation
                
                // Truncate long sample names
                String displayName = sampleName.length() > 12 ? sampleName.substring(0, 12) + "..." : sampleName;
                g2d.drawString(displayName, 0, 0);
                
                g2d.setTransform(originalTransform);
            }
            
            // Draw title
            g2d.setColor(Color.BLACK);
            g2d.setFont(SimpleGenomeHubStyle.FONT_ARIAL_BOLD_12);
            String title = "Expression for " + geneId + " (Showing " + chartData.size() + " samples - Table Order)";
            int titleWidth = g2d.getFontMetrics().stringWidth(title);
            g2d.drawString(title, (panelWidth - titleWidth) / 2, 20);
            
            // Draw sort indicator
            g2d.setFont(SimpleGenomeHubStyle.FONT_ARIAL_ITALIC_10);
            String sortInfo = "Tip: Click column headers to sort table and chart; select a row to highlight its bar";
            g2d.setColor(Color.BLUE);
            g2d.drawString(sortInfo, 10, panelHeight - 5);
        }
        
        private void refreshChart() {
            chartView.repaint();
        }
        
        private void exportExperimentData() {
            JFileChooser fileChooser = new JFileChooser();
            fileChooser.setDialogTitle(I18n.t("dialog.geneInfo.fileChooser.exportExperiment"));
            fileChooser.setSelectedFile(new File(geneId + "_" + experimentId + "_expression.tsv"));
            
            if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    File outputFile = fileChooser.getSelectedFile();
                    exportToFile(outputFile);
                    JOptionPane.showMessageDialog(this, 
                        I18n.t("dialog.geneInfo.message.experimentExported", "path", outputFile.getAbsolutePath()),
                        I18n.t("dialog.geneInfo.title.exportSuccess"), JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.geneInfo.error.experimentExportFailed", "error", e.getMessage()),
                        I18n.t("dialog.geneInfo.title.exportFailed"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }
        
        private void exportToFile(File outputFile) throws Exception {
            try (PrintWriter writer = new PrintWriter(new FileWriter(outputFile))) {
                // Write header
                writer.println("Gene_ID\tExperiment\tSample_ID\tExpression_Value");
                
                // Write expression data
                for (Map.Entry<String, Double> entry : expressionData.getExpressionValues().entrySet()) {
                    writer.printf("%s\t%s\t%s\t%.6f\n",
                        geneId,
                        experimentId,
                        entry.getKey(),
                        entry.getValue());
                }
            }
        }
    }
}
