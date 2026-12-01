/*
 * Species Information Display Panel
 */
package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;

import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.model.SpeciesMetadata;
import simplegenomehub.model.ExpressionExperiment;
import simplegenomehub.model.GeneAnnotationData;
import simplegenomehub.model.GeneAnnotationData.AnnotationType;
import simplegenomehub.model.AnnotationMetadata;
import simplegenomehub.gui.AnnotationTypeSelectionDialog;
import simplegenomehub.gui.GOEnrichmentDialog;
import simplegenomehub.gui.KEGGEnrichmentDialog;
import simplegenomehub.model.GenomeData;
import simplegenomehub.util.fileio.AdvancedCircosTemplateGenerator;
import simplegenomehub.util.fileio.DemoGeneSetGenerator;
import simplegenomehub.util.fileio.GenomeStatsCalculator;
import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import javax.swing.SwingWorker;
import java.util.Map;
import java.util.HashMap;
import java.util.logging.Logger;

/**
 * Panel for displaying detailed species information and file operations
 * 
 * @author SimpleGenomeHub
 */
public class SpeciesInfoPanel extends JPanel {
    
    private static final Logger logger = Logger.getLogger(SpeciesInfoPanel.class.getName());
    
    private SpeciesInfo currentSpecies;
    private simplegenomehub.model.SpeciesManager speciesManager;

    private SpeciesOverviewPanel overviewPanel;
    private SpeciesActionsPanel actionsPanel;
    
    /**
     * Constructor
     */
    public SpeciesInfoPanel() {
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        setSpecies(null); // Initialize with no selection
    }
    
    /**
     * Constructor with SpeciesManager
     */
    public SpeciesInfoPanel(simplegenomehub.model.SpeciesManager speciesManager) {
        this.speciesManager = speciesManager;
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        setSpecies(null); // Initialize with no selection
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        overviewPanel = new SpeciesOverviewPanel(
            this::openFastaExtractForGene,
            this::openGeneDetailForGene
        );
        actionsPanel = new SpeciesActionsPanel();
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setOpaque(false);
        setLayout(new BorderLayout(0, 12));
        add(createOverviewAndActionsPanel(), BorderLayout.CENTER);
    }

    private JPanel createOverviewAndActionsPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setOpaque(false);
        panel.add(overviewPanel, BorderLayout.CENTER);
        panel.add(actionsPanel, BorderLayout.SOUTH);
        return panel;
    }
    
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        actionsPanel.getFileOperationsButton().addActionListener(e -> showFileOperationsMenu());
        actionsPanel.getSequenceLookupButton().addActionListener(e -> showSequenceToolsMenu());
        actionsPanel.getExpressionDataButton().addActionListener(e -> showExpressionDataMenu());
        actionsPanel.getFunctionAnnotationButton().addActionListener(e -> showFunctionAnnotationMenu());
        actionsPanel.getGeneSetButton().addActionListener(e -> showGeneSetMenu());
        actionsPanel.getGeneViewerButton().addActionListener(e -> showGeneInfoMenu());
        actionsPanel.getGenomeAnalysisButton().addActionListener(e -> showGenomeAnalysisMenu());
        actionsPanel.getBlastAnalysisButton().addActionListener(e -> openBlastAnalysisDialog());
        actionsPanel.getPopulationAnalysisButton().addActionListener(e -> showPopulationAnalysisMenu());

        overviewPanel.getNotesArea().addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                saveNotesIfChanged();
            }
        });
    }
    
    /**
     * Set the species to display
     */
    public void setSpecies(SpeciesInfo species) {
        this.currentSpecies = species;
        updateDisplay();
        overviewPanel.applyOtherDataSelection(null);
    }

    public void applyTreeSelection(SpeciesTreePanel.SelectionContext selectionContext) {
        SpeciesInfo species = selectionContext != null ? selectionContext.getSpecies() : null;
        this.currentSpecies = species;
        updateDisplay();
        if (selectionContext != null
                && selectionContext.getSelectionKind() == SpeciesTreePanel.SelectionKind.GENE_SET_FILE) {
            overviewPanel.showGeneSet(selectionContext.getSelectedFile());
        }
        overviewPanel.applyOtherDataSelection(selectionContext);
    }
    
    /**
     * Get current species
     */
    public SpeciesInfo getCurrentSpecies() {
        return currentSpecies;
    }
    
    /**
     * Update the display with current species information
     */
    private void updateDisplay() {
        overviewPanel.setSpecies(currentSpecies);
        if (currentSpecies == null) {
            actionsPanel.setAllEnabled(false);
            return;
        }
        updateFileOperationButtons();
    }
    
    /**
     * Update file operation buttons based on file availability
     */
    private void updateFileOperationButtons() {
        if (currentSpecies == null) {
            actionsPanel.setAllEnabled(false);
            return;
        }

        boolean hasGenome = currentSpecies.hasGenomeFiles();
        boolean hasAnnotation = currentSpecies.hasAnnotationFiles();
        boolean hasStats = currentSpecies.getStatsFile() != null && currentSpecies.getStatsFile().exists();
        boolean hasDirectory = currentSpecies.getSpeciesDir() != null && currentSpecies.getSpeciesDir().exists();
        boolean hasGeneSetSupport = hasDirectory && (hasAnnotation || hasStats);

        boolean hasAnyFileOperation = (hasGenome || hasAnnotation) || hasDirectory || (hasGenome && hasAnnotation);
        actionsPanel.updateButtonStates(
            hasAnyFileOperation,
            hasGenome && hasAnnotation,
            hasDirectory,
            hasDirectory,
            hasGeneSetSupport,
            hasDirectory,
            hasDirectory,
            hasDirectory,
            hasDirectory && hasGenome
        );
    }
    
    /**
     * Copy genome file path to clipboard
     */
    private void copyGenomePath() {
        if (currentSpecies != null) {
            File genomeFile = currentSpecies.getGenomeFile();
            if (genomeFile != null && genomeFile.exists()) {
                String path = genomeFile.getAbsolutePath();
                copyToClipboard(path);
                JOptionPane.showMessageDialog(this, I18n.t("speciesInfo.message.genomePathCopied", "path", path),
                    I18n.t("speciesInfo.dialogTitle.pathCopied"), JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.noGenomeFile"),
                    I18n.t("speciesInfo.dialogTitle.genomeFileNotFound"),
                    JOptionPane.WARNING_MESSAGE);
            }
        }
    }
    
    /**
     * Copy annotation file path to clipboard
     */
    private void copyAnnotationPath() {
        if (currentSpecies != null && currentSpecies.getAnnotationDir() != null) {
            File[] annotationFiles = currentSpecies.getAnnotationDir().listFiles((dir, name) -> 
                name.toLowerCase().endsWith(".gff") || 
                name.toLowerCase().endsWith(".gff3") ||
                name.toLowerCase().endsWith(".gtf"));
                
            if (annotationFiles != null && annotationFiles.length > 0) {
                String path = annotationFiles[0].getAbsolutePath();
                copyToClipboard(path);
                JOptionPane.showMessageDialog(this, I18n.t("speciesInfo.message.annotationPathCopied", "path", path),
                    I18n.t("speciesInfo.dialogTitle.pathCopied"), JOptionPane.INFORMATION_MESSAGE);
            }
        }
    }
    
    /**
     * Open species directory in system file manager
     */
    private void openSpeciesDirectory() {
        if (currentSpecies != null && currentSpecies.getSpeciesDir() != null) {
            try {
                Desktop.getDesktop().open(currentSpecies.getSpeciesDir());
            } catch (IOException e) {
                JOptionPane.showMessageDialog(this, I18n.t("speciesInfo.message.openDirectoryFailed", "error", e.getMessage()),
                    I18n.t("speciesInfo.dialogTitle.openDirectoryFailed"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    /**
     * Preview genome file
     */
    private void previewGenomeFile() {
        if (currentSpecies != null) {
            File genomeFile = currentSpecies.getGenomeFile();
            if (genomeFile != null && genomeFile.exists()) {
                FilePreviewDialog dialog = new FilePreviewDialog(
                    SwingUtilities.getWindowAncestor(this), genomeFile);
                dialog.setVisible(true);
            } else {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.noGenomeFile"),
                    I18n.t("speciesInfo.dialogTitle.genomeFileNotFound"),
                    JOptionPane.WARNING_MESSAGE);
            }
        }
    }
    
    /**
     * Preview annotation file
     */
    private void previewAnnotationFile() {
        if (currentSpecies != null && currentSpecies.getAnnotationDir() != null) {
            File[] annotationFiles = currentSpecies.getAnnotationDir().listFiles((dir, name) -> 
                name.toLowerCase().endsWith(".gff") || 
                name.toLowerCase().endsWith(".gff3") ||
                name.toLowerCase().endsWith(".gtf"));
                
            if (annotationFiles != null && annotationFiles.length > 0) {
                FilePreviewDialog dialog = new FilePreviewDialog(
                    SwingUtilities.getWindowAncestor(this), annotationFiles[0]);
                dialog.setVisible(true);
            }
        }
    }
    
    
    /**
     * Copy text to system clipboard
     */
    private void copyToClipboard(String text) {
        try {
            java.awt.datatransfer.StringSelection selection = new java.awt.datatransfer.StringSelection(text);
            java.awt.datatransfer.Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            clipboard.setContents(selection, null);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, I18n.t("speciesInfo.message.clipboardFailed", "error", e.getMessage()),
                I18n.t("speciesInfo.dialogTitle.clipboardError"), JOptionPane.ERROR_MESSAGE);
        }
    }
    
    /**
     * Extract sequences from genome and annotation
     */
    private void extractSequences() {
        if (currentSpecies != null) {
            SequenceExtractionDialog dialog = new SequenceExtractionDialog(
                SwingUtilities.getWindowAncestor(this), currentSpecies);
            dialog.setVisible(true);
        }
    }
    
    /**
     * Open sequence lookup dialog for current species
     */
    private void openSequenceLookup() {
        if (currentSpecies != null) {
            SequenceLookupDialog dialog = new SequenceLookupDialog(
                SwingUtilities.getWindowAncestor(this), currentSpecies);
            dialog.setVisible(true);
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
        }
    }

    private void openFastaExtractForGene(SpeciesInfo species, String geneId) {
        if (species == null || geneId == null || geneId.trim().isEmpty()) {
            return;
        }

        SequenceLookupDialog dialog = new SequenceLookupDialog(
            SwingUtilities.getWindowAncestor(this), species);
        dialog.setVisible(true);
        dialog.searchForId(geneId);
    }

    private void openGeneDetailForGene(SpeciesInfo species, String geneId) {
        if (species == null || geneId == null || geneId.trim().isEmpty()) {
            return;
        }
        if (speciesManager == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.speciesManagerUnavailable"),
                I18n.t("speciesInfo.dialogTitle.cannotOpenGeneDetail"),
                JOptionPane.ERROR_MESSAGE);
            return;
        }

        GeneInfoViewerDialog dialog = new GeneInfoViewerDialog(
            SwingUtilities.getWindowAncestor(this), speciesManager, species);
        dialog.setVisible(true);
        dialog.searchForGeneId(geneId);
    }
    
    /**
     * Show sequence tools menu (combining sequence lookup, region extraction, and species identification)
     */
    private void showSequenceToolsMenu() {
        JPopupMenu menu = new JPopupMenu();

        // Sequence lookup option (requires species selection)
        JMenuItem lookupItem = new JMenuItem(I18n.t("speciesInfo.menu.fastaExtract"));
        lookupItem.setToolTipText(I18n.t("speciesInfo.tip.fastaExtract"));
        if (currentSpecies == null) {
            lookupItem.setEnabled(false);
            lookupItem.setToolTipText(I18n.t("speciesInfo.tip.selectSpecies"));
        } else {
            lookupItem.addActionListener(e -> openSequenceLookup());
        }
        menu.add(lookupItem);

        // Extract regions option (requires species selection)
        JMenuItem extractItem = new JMenuItem(I18n.t("speciesInfo.menu.fastaRegion"));
        extractItem.setToolTipText(I18n.t("speciesInfo.tip.fastaRegion"));
        if (currentSpecies == null) {
            extractItem.setEnabled(false);
            extractItem.setToolTipText(I18n.t("speciesInfo.tip.selectSpecies"));
        } else {
            extractItem.addActionListener(e -> openChromosomeRegionExtractor());
        }
        menu.add(extractItem);

        // Extract CDS/Protein sequences option (requires species selection)
        JMenuItem extractSequencesItem = new JMenuItem(I18n.t("speciesInfo.menu.sequenceSet"));
        extractSequencesItem.setToolTipText(I18n.t("speciesInfo.tip.sequenceSet"));
        if (currentSpecies == null) {
            extractSequencesItem.setEnabled(false);
            extractSequencesItem.setToolTipText(I18n.t("speciesInfo.tip.selectSpecies"));
        } else {
            extractSequencesItem.addActionListener(e -> extractSequences());
        }
        menu.add(extractSequencesItem);

        // Show menu below the button
        JButton anchor = actionsPanel.getSequenceLookupButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }
    
    /**
     * Open BLAST analysis dialog for current species
     */
    private void openBlastAnalysis() {
        if (currentSpecies != null) {
            try {
                BlastDialog dialog = new BlastDialog(
                    SwingUtilities.getWindowAncestor(this), currentSpecies, speciesManager);
                dialog.setVisible(true);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.blastFailed", "error", e.getMessage()),
                    I18n.t("speciesInfo.dialogTitle.blastError"),
                    JOptionPane.ERROR_MESSAGE);
            }
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Open BLAST analysis dialog from external UI actions such as the main menu
     */
    public void openBlastAnalysisDialog() {
        openBlastAnalysis();
    }

    /**
     * Open genome compare dialog for current species
     */
    private void openGenomeCompareDialog() {
        if (currentSpecies != null) {
            try {
                GenomeCompareDialog dialog = new GenomeCompareDialog(
                    SwingUtilities.getWindowAncestor(this), currentSpecies, speciesManager);
                dialog.setVisible(true);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.mcscanxFailed", "error", e.getMessage()),
                    I18n.t("speciesInfo.dialogTitle.mcscanxError"),
                    JOptionPane.ERROR_MESSAGE);
            }
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
        }
    }

    private void openMultipleSyntenyDialog() {
        if (currentSpecies != null) {
            try {
                MultipleSyntenyDialog dialog = new MultipleSyntenyDialog(
                    SwingUtilities.getWindowAncestor(this), currentSpecies, speciesManager);
                dialog.setVisible(true);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.multipleSyntenyFailed", "error", e.getMessage()),
                    I18n.t("speciesInfo.dialogTitle.multipleSyntenyError"),
                    JOptionPane.ERROR_MESSAGE);
            }
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
        }
    }

    private void showPendingFeatureMessage(String featureName) {
        JOptionPane.showMessageDialog(this,
            I18n.t("speciesInfo.message.comingSoon", "name", featureName),
            I18n.t("speciesInfo.dialogTitle.comingSoon"), JOptionPane.INFORMATION_MESSAGE);
    }
    
    /**
     * Save notes if they have been changed
     */
    private void saveNotesIfChanged() {
        if (currentSpecies == null) {
            return;
        }
        
        JTextArea notesArea = overviewPanel.getNotesArea();
        String currentNotes = notesArea.getText().trim();
        String originalNotes = currentSpecies.getNotes() != null ? currentSpecies.getNotes().trim() : "";
        
        // Check if notes have actually changed
        if (!currentNotes.equals(originalNotes)) {
            // Update species object
            currentSpecies.setNotes(currentNotes);
            
            // Save metadata to disk
            SpeciesMetadata metadata = SpeciesMetadata.fromSpeciesInfo(currentSpecies);
            if (metadata.saveToFile(currentSpecies.getSpeciesDir())) {
                // Update in species manager if available
                if (speciesManager != null) {
                    speciesManager.updateSpecies(currentSpecies);
                }
                
                // Show subtle confirmation
                notesArea.setBackground(new Color(220, 255, 220)); // Light green
                Timer timer = new Timer(2000, e -> notesArea.setBackground(Color.WHITE));
                timer.setRepeats(false);
                timer.start();
            } else {
                // Show error indication
                notesArea.setBackground(new Color(255, 220, 220)); // Light red
                Timer timer = new Timer(3000, e -> notesArea.setBackground(Color.WHITE));
                timer.setRepeats(false);
                timer.start();
                
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.saveNotesFailed"),
                    I18n.t("speciesInfo.dialogTitle.saveError"), JOptionPane.WARNING_MESSAGE);
            }
        }
    }
    
    // Expression analysis methods
    
    /**
     * Show expression data menu with import/manage options
     */
    private void showExpressionDataMenu() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        // Create popup menu
        JPopupMenu menu = new JPopupMenu();
        
        // Import option
        JMenuItem importItem = new JMenuItem(I18n.t("speciesInfo.menu.importExpression"));
        importItem.addActionListener(e -> importExpressionData());
        menu.add(importItem);
        
        // Manage option (only if data exists)
        if (currentSpecies.hasExpressionData()) {
            JMenuItem manageItem = new JMenuItem(I18n.t("speciesInfo.menu.exploreExpression"));
            manageItem.addActionListener(e -> manageExpressionData());
            menu.add(manageItem);
        }
        
        // Show menu below the button
        JButton anchor = actionsPanel.getExpressionDataButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }
    
    /**
     * Open expression data import dialog. When the import succeeds the expression workspace
     * opens on the new experiment, so the user can browse or analyse it right away.
     */
    private void importExpressionData() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        final SpeciesInfo species = currentSpecies;
        final Window owner = SwingUtilities.getWindowAncestor(this);
        final SimpleExpressionImportDialog dialog = new SimpleExpressionImportDialog(owner, species);
        // The dialog is modeless, so the result is only known once it has closed.
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (!dialog.isImportSuccessful()) {
                    return;
                }

                updateFileOperationButtons();
                ExpressionExperiment imported = dialog.getImportedExperiment();
                ImportWorkspaceLauncher.openExpressionWorkspace(owner, species,
                    imported != null ? imported.getExperimentId() : null);
            }
        });
        dialog.setVisible(true);
    }

    /**
     * Open expression import dialog from external UI actions such as the main menu
     */
    public void openExpressionDataImportDialog() {
        importExpressionData();
    }
    
    /**
     * Open expression data management interface
     */
    private void manageExpressionData() {
        if (currentSpecies.hasExpressionData()) {
            ExpressionDataPanel panel = new ExpressionDataPanel(
                SwingUtilities.getWindowAncestor(this), currentSpecies);
            panel.setVisible(true);
            
            // Refresh buttons in case data was modified
            updateFileOperationButtons();
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.noExpressionData"),
                I18n.t("speciesInfo.dialogTitle.noExpressionData"),
                JOptionPane.WARNING_MESSAGE);
        }
    }
    
        
    /**
     * Open chromosome region extraction dialog
     */
    private void openChromosomeRegionExtractor() {
        if (currentSpecies != null) {
            try {
                ChromosomeRegionExtractorDialog dialog = new ChromosomeRegionExtractorDialog(
                    (Frame) SwingUtilities.getWindowAncestor(this), currentSpecies);
                dialog.setVisible(true);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.extractorFailed", "error", e.getMessage()),
                    I18n.t("speciesInfo.dialogTitle.extractorError"),
                    JOptionPane.ERROR_MESSAGE);
            }
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
        }
    }
    /**
     * Show consolidated file operations menu
     */
    private void showFileOperationsMenu() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Create popup menu
        JPopupMenu menu = new JPopupMenu();

        // Copy Paths section
        JMenuItem copyPathsHeader = new JMenuItem(I18n.t("speciesInfo.menu.copyPaths"));
        copyPathsHeader.setEnabled(false);
        copyPathsHeader.setFont(SimpleGenomeHubStyle.bold(copyPathsHeader.getFont()));
        menu.add(copyPathsHeader);
        menu.addSeparator();

        JMenuItem copyGenomeItem = new JMenuItem(I18n.t("speciesInfo.menu.copyGenomePath"));
        copyGenomeItem.addActionListener(e -> copyGenomePath());
        menu.add(copyGenomeItem);

        JMenuItem copyAnnotationItem = new JMenuItem(I18n.t("speciesInfo.menu.copyAnnotationPath"));
        copyAnnotationItem.addActionListener(e -> copyAnnotationPath());
        menu.add(copyAnnotationItem);

        menu.addSeparator();

        // Preview Files section
        JMenuItem previewFilesHeader = new JMenuItem(I18n.t("speciesInfo.menu.previewFiles"));
        previewFilesHeader.setEnabled(false);
        previewFilesHeader.setFont(SimpleGenomeHubStyle.bold(previewFilesHeader.getFont()));
        menu.add(previewFilesHeader);
        menu.addSeparator();

        JMenuItem previewGenomeItem = new JMenuItem(I18n.t("speciesInfo.menu.previewGenome"));
        previewGenomeItem.addActionListener(e -> previewGenomeFile());
        menu.add(previewGenomeItem);

        JMenuItem previewAnnotationItem = new JMenuItem(I18n.t("speciesInfo.menu.previewAnnotation"));
        previewAnnotationItem.addActionListener(e -> previewAnnotationFile());
        menu.add(previewAnnotationItem);

        menu.addSeparator();

        // Data Access section
        JMenuItem dataAccessHeader = new JMenuItem(I18n.t("speciesInfo.menu.dataAccess"));
        dataAccessHeader.setEnabled(false);
        dataAccessHeader.setFont(SimpleGenomeHubStyle.bold(dataAccessHeader.getFont()));
        menu.add(dataAccessHeader);
        menu.addSeparator();

        JMenuItem openDirectoryItem = new JMenuItem(I18n.t("speciesInfo.menu.openDirectory"));
        openDirectoryItem.addActionListener(e -> openSpeciesDirectory());
        menu.add(openDirectoryItem);

        // Show menu below the button
        JButton anchor = actionsPanel.getFileOperationsButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }

    /**
     * Show consolidated function annotation menu
     */
    private void showFunctionAnnotationMenu() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Create popup menu
        JPopupMenu menu = new JPopupMenu();

        // Annotation Management section
        JMenuItem annotationManagementHeader = new JMenuItem(I18n.t("speciesInfo.menu.annotationManagement"));
        annotationManagementHeader.setEnabled(false);
        annotationManagementHeader.setFont(SimpleGenomeHubStyle.bold(annotationManagementHeader.getFont()));
        menu.add(annotationManagementHeader);
        menu.addSeparator();

        JMenuItem autoImportItem = new JMenuItem(I18n.t("speciesInfo.menu.autoFunctional"));
        autoImportItem.setToolTipText(I18n.t("speciesInfo.tip.autoFunctional"));
        autoImportItem.addActionListener(e -> autoFunctionalAnnotations());
        menu.add(autoImportItem);

        // Import Annotations
        JMenuItem importItem = new JMenuItem(I18n.t("speciesInfo.menu.importAnnotations"));
        importItem.addActionListener(e -> importFunctionalAnnotations());
        menu.add(importItem);

        // Explore Annotations
        JMenuItem manageItem = new JMenuItem(I18n.t("speciesInfo.menu.exploreAnnotations"));
        manageItem.addActionListener(e -> manageFunctionalAnnotations());

        // Enable/disable based on annotation availability
        boolean hasAnnotations = currentSpecies.hasFunctionalAnnotations();
        if (!hasAnnotations) {
            manageItem.setEnabled(false);
            manageItem.setToolTipText(I18n.t("speciesInfo.tip.importAnnotationsFirst"));
        } else {
            manageItem.setEnabled(true);
            manageItem.setToolTipText(I18n.t("speciesInfo.tip.exploreAnnotations"));
        }
        menu.add(manageItem);

        // Delete Annotations submenu
        JMenu deleteMenu = new JMenu(I18n.t("speciesInfo.menu.deleteAnnotations"));
        deleteMenu.setEnabled(hasAnnotations);
        if (!hasAnnotations) {
            deleteMenu.setToolTipText(I18n.t("speciesInfo.tip.noAnnotationsToDelete"));
        }

        if (hasAnnotations) {
            // Get available annotation types from files
            Map<AnnotationType, Integer> counts = getAnnotationCountsFromFiles();

            for (AnnotationType type : AnnotationType.values()) {
                int count = counts.getOrDefault(type, 0);
                if (count > 0) {
                    String menuText = I18n.t("speciesInfo.menu.deleteAllOfType", "type", type.getShortName());
                    JMenuItem deleteItem = new JMenuItem(menuText);
                    deleteItem.addActionListener(e -> deleteAllAnnotations());
                    deleteMenu.add(deleteItem);
                }
            }
        }
        menu.add(deleteMenu);

        menu.addSeparator();

        // Enrichment Analysis section
        JMenuItem enrichmentAnalysisHeader = new JMenuItem(I18n.t("speciesInfo.menu.enrichmentAnalysis"));
        enrichmentAnalysisHeader.setEnabled(false);
        enrichmentAnalysisHeader.setFont(SimpleGenomeHubStyle.bold(enrichmentAnalysisHeader.getFont()));
        menu.add(enrichmentAnalysisHeader);
        menu.addSeparator();

        // GO Enrichment Analysis
        JMenuItem goEnrichmentItem = new JMenuItem(I18n.t("speciesInfo.menu.goEnrichment"));
        goEnrichmentItem.setToolTipText(I18n.t("speciesInfo.tip.goEnrichment"));
        goEnrichmentItem.addActionListener(e -> {
            GOEnrichmentDialog dialog = new GOEnrichmentDialog(
                (Frame) SwingUtilities.getWindowAncestor(this), currentSpecies);
            dialog.setVisible(true);
        });
        menu.add(goEnrichmentItem);

        // KEGG Enrichment Analysis
        JMenuItem keggEnrichmentItem = new JMenuItem(I18n.t("speciesInfo.menu.keggEnrichment"));
        keggEnrichmentItem.setToolTipText(I18n.t("speciesInfo.tip.keggEnrichment"));
        keggEnrichmentItem.addActionListener(e -> {
            KEGGEnrichmentDialog dialog = new KEGGEnrichmentDialog(
                (Frame) SwingUtilities.getWindowAncestor(this), currentSpecies);
            dialog.setVisible(true);
        });
        menu.add(keggEnrichmentItem);

        // Show menu below the button
        JButton anchor = actionsPanel.getFunctionAnnotationButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }

    private void showGeneSetMenu() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        boolean hasAnnotation = currentSpecies.hasAnnotationFiles();
        boolean hasStats = currentSpecies.getStatsFile() != null && currentSpecies.getStatsFile().exists();
        if (!hasAnnotation && !hasStats) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.requiredDataMissing"),
                I18n.t("speciesInfo.dialogTitle.requiredDataMissing"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        JPopupMenu menu = new JPopupMenu();

        JMenuItem createItem = new JMenuItem(I18n.t("speciesInfo.menu.createGeneSet"));
        createItem.setEnabled(hasAnnotation);
        createItem.setToolTipText(hasAnnotation ? null : I18n.t("speciesInfo.tip.annotationRequired"));
        createItem.addActionListener(e -> openCreateGeneSetDialog());
        menu.add(createItem);

        JMenuItem createRegionItem = new JMenuItem(I18n.t("speciesInfo.menu.createRegionSet"));
        createRegionItem.setEnabled(hasStats);
        createRegionItem.setToolTipText(hasStats ? null : I18n.t("speciesInfo.tip.statRequired"));
        createRegionItem.addActionListener(e -> openCreateRegionSetDialog());
        menu.add(createRegionItem);

        JMenuItem randomItem = new JMenuItem(I18n.t("speciesInfo.menu.randomGeneSet"));
        randomItem.setEnabled(hasAnnotation);
        randomItem.setToolTipText(hasAnnotation ? null : I18n.t("speciesInfo.tip.annotationRequired"));
        randomItem.addActionListener(e -> generateRandomGeneSetForCurrentSpecies());
        menu.add(randomItem);

        JButton anchor = actionsPanel.getGeneSetButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }

    private void openCreateGeneSetDialog() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        CreateGeneSetDialog dialog = new CreateGeneSetDialog(
            SwingUtilities.getWindowAncestor(this),
            currentSpecies,
            () -> {
                if (speciesManager != null) {
                    speciesManager.updateSpecies(currentSpecies);
                }
            });
        dialog.setVisible(true);
    }

    private void generateRandomGeneSetForCurrentSpecies() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        try {
            DemoGeneSetGenerator.Result result = DemoGeneSetGenerator.generateDemoGeneSet(currentSpecies);
            if (speciesManager != null) {
                speciesManager.updateSpecies(currentSpecies);
            }
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.randomGeneSetCreated",
                    "file", result.getOutputFile().getName(),
                    "count", result.getSelectedTranscriptCount()),
                I18n.t("speciesInfo.dialogTitle.randomGeneSetCreated"),
                JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            logger.warning("Failed to create Random Gene Set: " + ex.getMessage());
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.randomGeneSetFailed", "error", ex.getMessage()),
                I18n.t("speciesInfo.dialogTitle.randomGeneSetFailed"),
                JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openCreateRegionSetDialog() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        CreateRegionSetDialog dialog = new CreateRegionSetDialog(
            SwingUtilities.getWindowAncestor(this),
            currentSpecies,
            () -> {
                if (speciesManager != null) {
                    speciesManager.updateSpecies(currentSpecies);
                }
            });
        dialog.setVisible(true);
    }

    private void showPopulationAnalysisMenu() {
        // Bind the import to the selected genome, not to a mutable panel selection.
        final SpeciesInfo species = currentSpecies;
        if (species == null || !species.hasGenomeFiles()) {
            return;
        }

        JPopupMenu menu = new JPopupMenu();
        JMenuItem importItem = new JMenuItem(I18n.t("speciesInfo.menu.importVcf"));
        importItem.addActionListener(e -> {
            final Window owner = SwingUtilities.getWindowAncestor(this);
            final VcfImportDialog dialog = new VcfImportDialog(owner, species, () -> {
                if (speciesManager != null
                        && speciesManager.getSpecies(species.getSpeciesName(), species.getVersion()) == species) {
                    speciesManager.updateSpecies(species);
                }
            });
            // Open the population workspace on the dataset that was just imported.
            dialog.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent event) {
                    File importedFile = dialog.getImportedFile();
                    if (importedFile != null) {
                        ImportWorkspaceLauncher.openPopulationWorkspace(owner, species, importedFile);
                    }
                }
            });
            dialog.setVisible(true);
        });
        menu.add(importItem);

        JMenuItem analysisItem = new JMenuItem(I18n.t("speciesInfo.menu.populationVariation"));
        // Enabled for any selected genome: a dragged-in temporary VCF can be analyzed even when
        // nothing has been imported yet.
        analysisItem.addActionListener(e -> {
            PopulationVariationDialog dialog = new PopulationVariationDialog(
                SwingUtilities.getWindowAncestor(this), species);
            dialog.setVisible(true);
        });
        menu.add(analysisItem);

        JButton anchor = actionsPanel.getPopulationAnalysisButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }

    /**
     * Show placeholder genome analysis menu
     */
    private void showGenomeAnalysisMenu() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        JPopupMenu menu = new JPopupMenu();
        JMenuItem circosItem = new JMenuItem(I18n.t("speciesInfo.menu.circos"));
        circosItem.addActionListener(e -> prepareAdvancedCircosTemplate());
        menu.add(circosItem);
        JMenuItem genomeCompareItem = new JMenuItem(I18n.t("speciesInfo.menu.mcscanx"));
        genomeCompareItem.addActionListener(e -> openGenomeCompareDialog());
        menu.add(genomeCompareItem);
        JMenuItem multipleSyntenyItem = new JMenuItem(I18n.t("speciesInfo.menu.multipleSynteny"));
        multipleSyntenyItem.addActionListener(e -> openMultipleSyntenyDialog());
        menu.add(multipleSyntenyItem);

        menu.addSeparator();
        menu.add(createGeneFamilyMenu());

        JButton anchor = actionsPanel.getGenomeAnalysisButton();
        SimpleGenomeHubUi.stylePopupMenu(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }

    /**
     * Gene-family entries. Only implemented steps are listed, so nothing in this menu can be
     * clicked without a result; later steps are appended in workflow order as they land.
     */
    private JMenu createGeneFamilyMenu() {
        JMenu geneFamilyMenu = new JMenu(I18n.t("speciesInfo.menu.geneFamily"));

        JMenuItem identifyItem = new JMenuItem(I18n.t("speciesInfo.menu.identifyFamilyMembers"));
        identifyItem.setToolTipText(
            I18n.t("speciesInfo.tip.identifyFamilyMembers"));
        identifyItem.addActionListener(e -> openFamilyIdentificationDialog());
        geneFamilyMenu.add(identifyItem);

        return geneFamilyMenu;
    }

    private void openFamilyIdentificationDialog() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            IdentifyFamilyMembersDialog dialog = new IdentifyFamilyMembersDialog(
                SwingUtilities.getWindowAncestor(this), currentSpecies, speciesManager);
            dialog.setVisible(true);
        } catch (Exception e) {
            logger.warning("Failed to open gene family identification: " + e.getMessage());
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.geneFamilyFailed", "error", e.getMessage()),
                I18n.t("speciesInfo.dialogTitle.geneFamilyError"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void prepareAdvancedCircosTemplate() {
        if (currentSpecies == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("common.selectSpeciesFirst"),
                I18n.t("common.noSpeciesSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        File genomeAnalysisDir = currentSpecies.getGenomeAnalysisDir();
        if (genomeAnalysisDir == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.genomeAnalysisMissing"),
                I18n.t("speciesInfo.dialogTitle.directoryMissing"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        JDialog progressDialog = new JDialog(
            SwingUtilities.getWindowAncestor(this),
            I18n.t("speciesInfo.dialogTitle.preparingCircosTemplate"),
            Dialog.ModalityType.APPLICATION_MODAL
        );
        JLabel statusLabel = new JLabel(I18n.t("speciesInfo.status.preparingCircos"));
        JProgressBar progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        JPanel progressPanel = new JPanel(new BorderLayout(10, 10));
        progressPanel.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        progressPanel.add(statusLabel, BorderLayout.NORTH);
        progressPanel.add(progressBar, BorderLayout.CENTER);
        progressDialog.add(progressPanel);
        progressDialog.setSize(420, 120);
        progressDialog.setLocationRelativeTo(this);

        SwingWorker<File, String> worker = new SwingWorker<File, String>() {
            @Override
            protected File doInBackground() throws Exception {
                publish(I18n.t("speciesInfo.status.checkingChromosomeStats"));
                GenomeData genomeData = ensureGenomeDataWithChromosomeStats();
                currentSpecies.setGenomeData(genomeData);
                publish(I18n.t("speciesInfo.status.creatingCircosTemplate"));
                return AdvancedCircosTemplateGenerator.generateTemplate(currentSpecies);
            }

            @Override
            protected void process(java.util.List<String> chunks) {
                if (!chunks.isEmpty()) {
                    statusLabel.setText(chunks.get(chunks.size() - 1));
                }
            }

            @Override
            protected void done() {
                progressDialog.dispose();
                try {
                    File outputDir = get();
                    Window parentWindow = SwingUtilities.getWindowAncestor(SpeciesInfoPanel.this);
                    AdvancedCircosLaunchDialog launchDialog =
                        new AdvancedCircosLaunchDialog(
                            parentWindow,
                            outputDir,
                            currentSpecies,
                            speciesManager
                        );
                    launchDialog.setVisible(true);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(SpeciesInfoPanel.this,
                        I18n.t("speciesInfo.message.circosPrepareFailed", "error", e.getMessage()),
                        I18n.t("speciesInfo.dialogTitle.circosError"),
                        JOptionPane.ERROR_MESSAGE);
                }
            }
        };

        worker.execute();
        progressDialog.setVisible(true);
    }

    private GenomeData ensureGenomeDataWithChromosomeStats() throws IOException {
        GenomeData genomeData = currentSpecies.getGenomeData();
        if (genomeData != null && !genomeData.getChromosomeStats().isEmpty()) {
            return genomeData;
        }

        File genomeFile = currentSpecies.getGenomeFile();
        if (genomeFile == null || !genomeFile.exists()) {
            throw new IOException(I18n.t("speciesInfo.message.genomeFileMissing"));
        }

        File annotationFile = currentSpecies.getAnnotationFile();
        genomeData = GenomeStatsCalculator.calculateGenomeStats(genomeFile, annotationFile);
        currentSpecies.setGenomeData(genomeData);

        File statsFile = currentSpecies.getStatsFile();
        if (statsFile != null) {
            genomeData.saveToFile(statsFile);
        }
        if (speciesManager != null) {
            speciesManager.updateSpecies(currentSpecies);
        }

        if (genomeData.getChromosomeStats().isEmpty()) {
            throw new IOException(I18n.t("speciesInfo.message.noChromosomeStats"));
        }
        return genomeData;
    }

    /**
     * Show Gene Info. menu using GeneInfoMenuManager
     */
    private void showGeneInfoMenu() {
        // Create GeneInfoMenuManager with current context
        GeneInfoMenuManager menuManager = new GeneInfoMenuManager(
            SwingUtilities.getWindowAncestor(this),
            speciesManager,
            currentSpecies
        );

        // Show the menu positioned relative to the Gene Info button
        menuManager.showGeneInfoMenu(actionsPanel.getGeneViewerButton());
    }

    /**
     * Import functional annotations for the current species. When the import succeeds the
     * annotation browser opens filtered to the imported annotation type.
     */
    private void importFunctionalAnnotations() {
        final SpeciesInfo species = currentSpecies;
        final Window owner = SwingUtilities.getWindowAncestor(this);
        final AnnotationImportDialog dialog = new AnnotationImportDialog(owner, species);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (!dialog.isImportSuccessful()) {
                    return;
                }

                if (speciesManager != null) {
                    speciesManager.updateSpecies(species);
                }

                updateFileOperationButtons();
                ImportWorkspaceLauncher.openAnnotationWorkspace(
                    owner, species, dialog.getImportedType());
            }
        });
        dialog.setVisible(true);
    }

    /**
     * Run automatic eggNOG-based functional annotation for the current species
     */
    private void autoFunctionalAnnotations() {
        final SpeciesInfo species = currentSpecies;
        final Window owner = SwingUtilities.getWindowAncestor(this);
        final AutoFunctionalAnnotationDialog dialog = new AutoFunctionalAnnotationDialog(owner, species);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (speciesManager != null) {
                    speciesManager.updateSpecies(species);
                }
                updateFileOperationButtons();
                // Automatic annotation writes functional annotations as well; continue in the browser.
                if (dialog.hasImportedAnnotations()) {
                    ImportWorkspaceLauncher.openAnnotationWorkspace(owner, species, null);
                }
            }
        });
        dialog.setVisible(true);
    }
    
    /**
     * Open functional annotation management interface with type selection
     */
    private void manageFunctionalAnnotations() {
        if (currentSpecies.hasFunctionalAnnotations()) {
            // Now load the actual annotation data if not already loaded
            if (currentSpecies.getFunctionalAnnotations() == null) {
                // Show loading indicator
                Window parentWindow = SwingUtilities.getWindowAncestor(this);
                JDialog loadingDialog;
                if (parentWindow instanceof Frame) {
                    loadingDialog = new JDialog((Frame) parentWindow, I18n.t("speciesInfo.dialogTitle.loadingAnnotations"), false);
                } else if (parentWindow instanceof Dialog) {
                    loadingDialog = new JDialog((Dialog) parentWindow, I18n.t("speciesInfo.dialogTitle.loadingAnnotations"), false);
                } else {
                    loadingDialog = new JDialog((Frame) null, I18n.t("speciesInfo.dialogTitle.loadingAnnotations"), false);
                }
                JProgressBar progressBar = new JProgressBar();
                progressBar.setIndeterminate(true);
                progressBar.setString(I18n.t("speciesInfo.status.loadingAnnotations"));
                progressBar.setStringPainted(true);
                
                JPanel panel = new JPanel(new BorderLayout());
                panel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
                panel.add(new JLabel(I18n.t("speciesInfo.message.loadingAnnotations", "name", currentSpecies.getSpeciesName())), BorderLayout.NORTH);
                panel.add(progressBar, BorderLayout.CENTER);
                
                loadingDialog.add(panel);
                loadingDialog.setSize(400, 120);
                loadingDialog.setLocationRelativeTo(this);
                
                // Load annotations in background thread
                SwingWorker<Boolean, Void> worker = new SwingWorker<Boolean, Void>() {
                    @Override
                    protected Boolean doInBackground() throws Exception {
                        return currentSpecies.loadFunctionalAnnotations();
                    }
                    
                    @Override
                    protected void done() {
                        loadingDialog.dispose();
                        try {
                            boolean loaded = get();
                            if (loaded) {
                                // Show annotation type selection dialog
                                AnnotationTypeSelectionDialog selectionDialog = new AnnotationTypeSelectionDialog(
                                    SwingUtilities.getWindowAncestor(SpeciesInfoPanel.this), currentSpecies);
                                selectionDialog.setVisible(true);
                            } else {
                                JOptionPane.showMessageDialog(SpeciesInfoPanel.this,
                                    I18n.t("speciesInfo.message.loadAnnotationsFailed"),
                                    I18n.t("speciesInfo.dialogTitle.loadingError"),
                                    JOptionPane.ERROR_MESSAGE);
                            }
                        } catch (Exception e) {
                            JOptionPane.showMessageDialog(SpeciesInfoPanel.this,
                                I18n.t("speciesInfo.message.loadAnnotationsError", "error", e.getMessage()),
                                I18n.t("speciesInfo.dialogTitle.loadingError"),
                                JOptionPane.ERROR_MESSAGE);
                        }
                        
                        // Refresh buttons in case data was modified
                        updateFileOperationButtons();
                    }
                };
                
                worker.execute();
                loadingDialog.setVisible(true);
            } else {
                // Data already loaded, show dialog directly
                AnnotationTypeSelectionDialog selectionDialog = new AnnotationTypeSelectionDialog(
                    SwingUtilities.getWindowAncestor(this), currentSpecies);
                selectionDialog.setVisible(true);
                
                // Refresh buttons in case data was modified
                updateFileOperationButtons();
            }
        } else {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.noAnnotations"),
                I18n.t("speciesInfo.dialogTitle.noAnnotationData"),
                JOptionPane.WARNING_MESSAGE);
        }
    }
    
    /**
     * Get annotation counts from files without loading the data
     * Uses metadata-driven system for accurate counts
     */
    private Map<AnnotationType, Integer> getAnnotationCountsFromFiles() {
        Map<AnnotationType, Integer> counts = new HashMap<>();
        
        if (currentSpecies == null) {
            // Initialize all counts to 0
            for (AnnotationType type : AnnotationType.values()) {
                counts.put(type, 0);
            }
            return counts;
        }
        
        // Check if annotations are already loaded in memory and have data
        GeneAnnotationData annotationData = currentSpecies.getFunctionalAnnotations();
        if (annotationData != null && annotationData.getAnnotatedGenes() > 0) {
            return annotationData.getAnnotationCounts();
        }
        
        // Use metadata-driven system to get accurate counts
        boolean foundAnyMetadata = false;
        for (AnnotationType type : AnnotationType.values()) {
            AnnotationMetadata metadata = currentSpecies.getAnnotationMetadata(type);
            
            if (metadata != null) {
                // Use accurate count from metadata
                counts.put(type, metadata.getUniqueGenes());
                foundAnyMetadata = true;
            } else {
                // Check type-specific directory structure
                File typeDir = currentSpecies.getAnnotationTypeDirectory(type);
                if (typeDir != null && typeDir.exists()) {
                    File dataFile = new File(typeDir, type.getShortName() + ".tsv");
                    if (dataFile.exists() && dataFile.length() > 0) {
                        // File exists but no metadata - generate on demand
                        logger.info("Generating metadata for count check: " + type.getShortName());
                        AnnotationMetadata newMetadata = AnnotationMetadata.analyzeFile(dataFile, type);
                        currentSpecies.setAnnotationMetadata(type, newMetadata);
                        counts.put(type, newMetadata.getUniqueGenes());
                        foundAnyMetadata = true;
                    } else {
                        counts.put(type, 0);
                    }
                } else {
                    // Fallback: check legacy flat structure
                    File functionalAnnotationDir = currentSpecies.getFunctionalAnnotationDir();
                    if (functionalAnnotationDir != null && functionalAnnotationDir.exists()) {
                        File legacyFile = new File(functionalAnnotationDir, type.getShortName() + ".tsv");
                        if (legacyFile.exists() && legacyFile.length() > 0) {
                            counts.put(type, 1); // Simplified count for legacy files
                        } else {
                            counts.put(type, 0);
                        }
                    } else {
                        counts.put(type, 0);
                    }
                }
            }
        }
        
        // If we didn't find any metadata and no files, but species claims to have annotations,
        // try to trigger metadata loading
        if (!foundAnyMetadata && currentSpecies.hasFunctionalAnnotations()) {
            boolean loaded = currentSpecies.loadFunctionalAnnotations();
            if (loaded) {
                // Recursively call this method to get the counts now that metadata should be available
                return getAnnotationCountsFromFiles();
            }
        }
        
        return counts;
    }
    
    /**
     * Delete all annotations
     */
    private void deleteAllAnnotations() {
        if (currentSpecies == null) {
            return;
        }
        
        // Get annotation counts from files if data is not loaded in memory
        Map<AnnotationType, Integer> counts = getAnnotationCountsFromFiles();
        int totalCount = counts.values().stream().mapToInt(Integer::intValue).sum();
        
        if (totalCount == 0) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesInfo.message.nothingToDelete"),
                I18n.t("speciesInfo.dialogTitle.nothingToDelete"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        
        String message = I18n.t("speciesInfo.message.confirmDeleteAllBody",
            "total", totalCount,
            "go", counts.getOrDefault(AnnotationType.GO, 0),
            "kegg", counts.getOrDefault(AnnotationType.KEGG, 0),
            "interpro", counts.getOrDefault(AnnotationType.INTERPRO, 0),
            "pfam", counts.getOrDefault(AnnotationType.PFAM, 0),
            "custom", counts.getOrDefault(AnnotationType.CUSTOM, 0)
        );
        
        int result = JOptionPane.showConfirmDialog(this, message,
            I18n.t("speciesInfo.dialogTitle.confirmDeleteAll"),
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            
        if (result == JOptionPane.YES_OPTION) {
            try {
                // Delete all annotation files directly
                int deletedFiles = 0;
                for (AnnotationType type : AnnotationType.values()) {
                    if (counts.getOrDefault(type, 0) > 0) {
                        if (deleteAnnotationFile(type)) {
                            deletedFiles++;
                        }
                    }
                }
                
                // If annotations are loaded in memory, also clear them
                GeneAnnotationData annotationData = currentSpecies.getFunctionalAnnotations();
                if (annotationData != null) {
                    annotationData.clearAllAnnotations();
                    // Don't save here since we already deleted files
                }
                
                if (deletedFiles > 0) {
                    
                    // Clear the functional annotations from species
                    currentSpecies.setFunctionalAnnotations(null);
                    
                    // Update buttons
                    updateFileOperationButtons();
                    
                    logger.info("Deleted all annotation files: " + deletedFiles + " files");
                    
                    JOptionPane.showMessageDialog(this,
                        I18n.t("speciesInfo.message.deletedAll", "count", deletedFiles),
                        I18n.t("speciesInfo.dialogTitle.deletionComplete"), JOptionPane.INFORMATION_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("speciesInfo.message.noAnnotationsToDelete"),
                        I18n.t("speciesInfo.dialogTitle.nothingToDelete"), JOptionPane.INFORMATION_MESSAGE);
                }
                
            } catch (Exception e) {
                logger.warning("Error deleting all annotations: " + e.getMessage());
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesInfo.message.deleteAnnotationsFailed", "error", e.getMessage()),
                    I18n.t("speciesInfo.dialogTitle.deleteError"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    /**
     * Delete the physical annotation file for a type
     */
    private boolean deleteAnnotationFile(AnnotationType type) {
        if (currentSpecies == null || currentSpecies.getFunctionalAnnotationDir() == null) {
            return false;
        }
        
        try {
            File annotationFile = new File(currentSpecies.getFunctionalAnnotationDir(), 
                                         type.getShortName() + ".tsv");
            
            if (annotationFile.exists()) {
                if (annotationFile.delete()) {
                    logger.info("Deleted annotation file: " + annotationFile.getAbsolutePath());
                    return true;
                } else {
                    logger.warning("Failed to delete annotation file: " + annotationFile.getAbsolutePath());
                    return false;
                }
            } else {
                logger.info("Annotation file does not exist: " + annotationFile.getAbsolutePath());
                return true; // Consider non-existent file as successfully "deleted"
            }
        } catch (Exception e) {
            logger.warning("Error deleting annotation file: " + e.getMessage());
            return false;
        }
    }
}
