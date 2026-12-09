/*
 * Species Import Dialog with Drag-Drop Support
 */
package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;
import simplegenomehub.model.*;
import simplegenomehub.util.fileio.*;
import simplegenomehub.model.SpeciesMetadata;
import simplegenomehub.util.fileio.ChromosomeIdChecker;
import simplegenomehub.util.fileio.TBtoolsGenomeValidator;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.logging.Level;

/**
 * Dialog for importing new species with drag-drop file support
 * Handles validation, processing, and import workflow
 * 
 * @author SimpleGenomeHub
 */
public class SpeciesImportDialog extends JDialog {
    
    private static final Logger logger = Logger.getLogger(SpeciesImportDialog.class.getName());
    
    private SpeciesManager speciesManager;
    
    // Input components
    private JTextField speciesNameField;
    private JTextField versionField;
    private JTextField genomeFileField;
    private JTextField annotationFileField;
    private JTextArea notesArea;
    
    // File selection components
    private JButton browseGenomeButton;
    private JButton browseAnnotationButton;
    
    // Control components
    private JButton validateButton;
    private JButton importButton;
    private JButton cancelButton;
    
    // Status and progress components
    private JLabel statusLabel;
    private JProgressBar progressBar;
    private JTextArea logArea;
    
    // Prepared annotation state from validation.
    //
    // The prepared annotation is kept as a file, not as a byte[], so importing a large
    // annotation no longer needs a second copy of it on the Java heap. GXF Fix is applied
    // to this staged copy during validation, and import only copies the fixed file.
    private File validatedAnnotationFile;
    private String validatedAnnotationFileName;
    private String validatedImportKey;

    /** Temporary directory holding the annotation while validation runs. */
    private File validationStagingDir;

    /** Last failure, shown by done() so the user does not have to read the log. */
    private volatile String pendingValidationError;
    private volatile String pendingImportError;

    /**
     * Aborts the current import step and reports {@code message} to the user.
     *
     * <p>Steps used to {@code return false} after writing a line to the log, which left
     * the reason invisible and the partially imported species behind. Throwing instead
     * makes every failure travel through one handler that reports it and cleans up.</p>
     */
    private static final class ImportFailure extends Exception {
        ImportFailure(String message) {
            super(message);
        }

        ImportFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
    
    // Removed drag-drop panels - using direct file selection only
    
    /**
     * Constructor
     */
    public SpeciesImportDialog(Window parent, SpeciesManager speciesManager) {
        super(parent, I18n.t("dialog.speciesImport.title"), ModalityType.APPLICATION_MODAL);
        
        this.speciesManager = speciesManager;
        
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        setupDragDrop(); // Setup drag-drop on text fields
        
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent event) {
                // Closing the dialog must not leave the staged annotation behind.
                clearPreparedAnnotationState();
            }
        });
        pack(); // Auto-size the dialog to fit content
        setLocationRelativeTo(parent);
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        // Input fields
        speciesNameField = new JTextField(30);
        versionField = new JTextField(15);
        genomeFileField = new JTextField(40);
        annotationFileField = new JTextField(40);
        notesArea = new JTextArea(3, 40);
        
        // Configure notes area
        notesArea.setLineWrap(true);
        notesArea.setWrapStyleWord(true);
        notesArea.setBorder(BorderFactory.createLoweredBevelBorder());
        
        // File selection buttons
        browseGenomeButton = new JButton(I18n.t("common.browse"));
        browseAnnotationButton = new JButton(I18n.t("common.browse"));
        
        // Control buttons
        validateButton = new JButton(I18n.t("dialog.speciesImport.button.validate"));
        importButton = new JButton(I18n.t("dialog.speciesImport.button.import"));
        cancelButton = new JButton(I18n.t("common.cancel"));
        
        // Status and progress
        statusLabel = new JLabel(I18n.t("dialog.speciesImport.status.ready"));
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setString("");
        
        // Log area
        logArea = new JTextArea(8, 60);
        logArea.setEditable(false);
        logArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);
        logArea.setBorder(BorderFactory.createLoweredBevelBorder());
        
        // Removed drag-drop panel initialization
        
        // Set button sizes
        browseGenomeButton.setPreferredSize(new Dimension(80, 25));
        browseAnnotationButton.setPreferredSize(new Dimension(80, 25));
        validateButton.setPreferredSize(new Dimension(100, 30));
        importButton.setPreferredSize(new Dimension(120, 30));
        cancelButton.setPreferredSize(new Dimension(80, 30));
        
        // Initially disable import button
        importButton.setEnabled(false);
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setLayout(new BorderLayout());
        
        // Main content panel
        JPanel mainPanel = new JPanel(new BorderLayout());
        mainPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 5, 10));
        
        // Top: File selection
        JPanel filePanel = createFilePanel();
        mainPanel.add(filePanel, BorderLayout.NORTH);
        
        // Center: Species information
        JPanel inputPanel = createInputPanel();
        mainPanel.add(inputPanel, BorderLayout.CENTER);
        
        add(mainPanel, BorderLayout.CENTER);
        
        // Bottom: Control and status
        JPanel bottomPanel = createBottomPanel();
        add(bottomPanel, BorderLayout.SOUTH);
    }
    
    /**
     * Create input fields panel
     */
    private JPanel createInputPanel() {
        JPanel panel = new JPanel();
        panel.setBorder(new TitledBorder(I18n.t("dialog.speciesImport.section.speciesInformation")));
        panel.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        
        // Species name
        gbc.gridx = 0; gbc.gridy = 0; gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(5, 5, 5, 10);
        panel.add(new JLabel(I18n.t("dialog.speciesImport.label.speciesName")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        panel.add(speciesNameField, gbc);
        
        // Version
        gbc.gridx = 0; gbc.gridy = 1; gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.speciesImport.label.version")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        panel.add(versionField, gbc);
        
        // Notes
        gbc.gridx = 0; gbc.gridy = 2; gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.NORTHWEST;
        panel.add(new JLabel(I18n.t("dialog.speciesImport.label.notes")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.BOTH; gbc.weightx = 1.0; gbc.weighty = 0.3;
        panel.add(new JScrollPane(notesArea), gbc);
        
        return panel;
    }
    
    /**
     * Create file selection panel with drag-drop
     */
    private JPanel createFilePanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new TitledBorder(I18n.t("dialog.speciesImport.section.fileSelection")));
        
        // File input section
        JPanel fileInputPanel = new JPanel();
        fileInputPanel.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        
        // Genome file
        gbc.gridx = 0; gbc.gridy = 0; gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(5, 5, 5, 10);
        fileInputPanel.add(new JLabel(I18n.t("dialog.speciesImport.label.genomeFile")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        fileInputPanel.add(genomeFileField, gbc);
        gbc.gridx = 2; gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        gbc.insets = new Insets(5, 5, 5, 5);
        fileInputPanel.add(browseGenomeButton, gbc);
        
        // Annotation file
        gbc.gridx = 0; gbc.gridy = 1; gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(5, 5, 5, 10);
        fileInputPanel.add(new JLabel(I18n.t("dialog.speciesImport.label.annotationFile")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        fileInputPanel.add(annotationFileField, gbc);
        gbc.gridx = 2; gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        gbc.insets = new Insets(5, 5, 5, 5);
        fileInputPanel.add(browseAnnotationButton, gbc);
        
        panel.add(fileInputPanel, BorderLayout.CENTER); // Changed from NORTH to CENTER
        
        return panel;
    }
    
    /**
     * Create bottom panel with controls and status
     */
    private JPanel createBottomPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        
        // Progress and status
        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.setBorder(BorderFactory.createEtchedBorder());
        statusPanel.add(statusLabel, BorderLayout.WEST);
        statusPanel.add(progressBar, BorderLayout.CENTER);
        
        panel.add(statusPanel, BorderLayout.NORTH);
        
        // Log area
        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setBorder(new TitledBorder(I18n.t("dialog.speciesImport.section.importLog")));
        JScrollPane logScrollPane = new JScrollPane(logArea);
        logScrollPane.setPreferredSize(new Dimension(600, 100)); // Reduced size for better fit
        logPanel.add(logScrollPane, BorderLayout.CENTER);
        
        panel.add(logPanel, BorderLayout.CENTER);
        
        // Button panel
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttonPanel.add(validateButton);
        buttonPanel.add(Box.createHorizontalStrut(10));
        buttonPanel.add(importButton);
        buttonPanel.add(cancelButton);
        
        panel.add(buttonPanel, BorderLayout.SOUTH);
        
        return panel;
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        browseGenomeButton.addActionListener(e -> browseForFile(genomeFileField, I18n.t("dialog.speciesImport.dialogTitle.selectGenomeFile"), I18n.t("dialog.speciesImport.filter.fasta"), "fa", "fasta", "fas", "fa.gz", "fasta.gz", "fas.gz"));
        browseAnnotationButton.addActionListener(e -> browseForFile(annotationFileField, I18n.t("dialog.speciesImport.dialogTitle.selectAnnotationFile"), I18n.t("dialog.speciesImport.filter.annotation"), "gff", "gff3", "gtf", "gff.gz", "gff3.gz", "gtf.gz"));
        
        validateButton.addActionListener(e -> validateFilesWithFix());
        importButton.addActionListener(e -> importSpeciesWithPreparedAnnotation());
        cancelButton.addActionListener(e -> dispose());
    }
    
    /**
     * Setup drag and drop functionality on text fields
     */
    private void setupDragDrop() {
        // Enable drag-drop on genome file text field
        genomeFileField.setDropTarget(new DropTarget() {
            @Override
            public synchronized void drop(DropTargetDropEvent dtde) {
                handleFileFieldDrop(dtde, genomeFileField, "genome");
            }
        });
        
        // Enable drag-drop on annotation file text field
        annotationFileField.setDropTarget(new DropTarget() {
            @Override
            public synchronized void drop(DropTargetDropEvent dtde) {
                handleFileFieldDrop(dtde, annotationFileField, "annotation");
            }
        });
    }
    
    /**
     * Handle file drop events on text fields
     */
    private void handleFileFieldDrop(DropTargetDropEvent dtde, JTextField targetField, String fileType) {
        try {
            dtde.acceptDrop(DnDConstants.ACTION_COPY);
            Transferable transferable = dtde.getTransferable();
            
            if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                @SuppressWarnings("unchecked")
                List<File> droppedFiles = (List<File>) transferable.getTransferData(DataFlavor.javaFileListFlavor);
                
                if (!droppedFiles.isEmpty()) {
                    File file = droppedFiles.get(0);
                    
                    // Basic file type validation
                    String fileName = file.getName().toLowerCase();
                    boolean validFile = false;
                    
                    if ("genome".equals(fileType)) {
                        validFile = fileName.endsWith(".fa") || fileName.endsWith(".fasta") || fileName.endsWith(".fas");
                        if (!validFile) {
                            updateStatus(I18n.t("dialog.speciesImport.status.warningGenomeType", "file", file.getName()));
                        }
                    } else if ("annotation".equals(fileType)) {
                        validFile = fileName.endsWith(".gff") || fileName.endsWith(".gff3") || fileName.endsWith(".gtf");
                        if (!validFile) {
                            updateStatus(I18n.t("dialog.speciesImport.status.warningAnnotationType", "file", file.getName()));
                        }
                    }
                    
                    targetField.setText(file.getAbsolutePath());
                    updateStatus(validFile
                        ? I18n.t("dialog.speciesImport.status.fileDropped", "file", file.getName())
                        : I18n.t("dialog.speciesImport.status.fileDroppedCheck", "file", file.getName()));
                    
                    // Auto-populate species name if not set
                    if (speciesNameField.getText().trim().isEmpty()) {
                        String baseName = file.getName().replaceAll("\\.[^.]*$", ""); // Remove extension
                        // Remove common suffixes
                        baseName = baseName.replaceAll("\\.(genome|annotation)$", "");
                        speciesNameField.setText(baseName);
                    }
                }
            }
            
            dtde.dropComplete(true);
            
        } catch (Exception e) {
            logger.warning("Error handling file drop: " + e.getMessage());
            updateStatus(I18n.t("dialog.speciesImport.status.dropError", "error", e.getMessage()));
            dtde.dropComplete(false);
        }
    }
    
    /**
     * Browse for file dialog
     */
    private void browseForFile(JTextField targetField, String title, String description, String... extensions) {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle(title);
        fileChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        
        // Set file filter
        fileChooser.setFileFilter(new javax.swing.filechooser.FileFilter() {
            @Override
            public boolean accept(File f) {
                if (f.isDirectory()) return true;
                String name = f.getName().toLowerCase();
                for (String ext : extensions) {
                    if (name.endsWith("." + ext)) return true;
                }
                return false;
            }
            
            @Override
            public String getDescription() {
                return description + I18n.t("dialog.speciesImport.filter.suffix", "extensions", String.join(", *.", extensions));
            }
        });
        
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            targetField.setText(selectedFile.getAbsolutePath());
            
            // Auto-populate species name if not set
            if (speciesNameField.getText().trim().isEmpty()) {
                String fileName = selectedFile.getName();
                String baseName = fileName.replaceAll("\\.[^.]*$", "");
                speciesNameField.setText(baseName);
            }
        }
    }
    
/**
     * Validates the selected files and prepares the annotation for import.
     *
     * <p>Every check fails explicitly: the reason is shown to the user and the run stops.
     * The prepared annotation is written to a temporary staging directory, so a cancelled
     * or failed validation leaves nothing behind in the data root.</p>
     */
    private void validateFilesWithFix() {
        String speciesName = speciesNameField.getText().trim();
        if (speciesName.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.speciesImport.message.speciesNameBeforeValidation"),
                I18n.t("dialog.speciesImport.dialogTitle.inputRequired"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        String version = versionField.getText().trim();
        if (version.isEmpty()) {
            version = "1.0";
            versionField.setText(version);
        }

        final String validationSpeciesName = speciesName;
        final String validationVersion = version;

        clearLog();
        clearPreparedAnnotationState();
        pendingValidationError = null;
        importButton.setEnabled(false);
        updateStatus(I18n.t("dialog.speciesImport.status.validating"));
        progressBar.setValue(0);

        SwingWorker<Boolean, String> worker = new SwingWorker<Boolean, String>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                boolean preparedForImport = false;
                try {
                    publish(I18n.t("dialog.speciesImport.log.startingValidation"));

                    String genomeFile = genomeFileField.getText().trim();
                    String annotationFile = annotationFileField.getText().trim();

                    if (genomeFile.isEmpty() || annotationFile.isEmpty()) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.log.bothFilesRequired"));
                    }

                    if (speciesManager.hasSpecies(validationSpeciesName, validationVersion)) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.log.speciesExists",
                            "name", validationSpeciesName, "version", validationVersion));
                    }

                    if (speciesManager.getDataRootDirectory() == null) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.message.dataRootNotConfigured"));
                    }

                    File genomeFileObj = new File(genomeFile);
                    File annotationFileObj = new File(annotationFile);

                    publish(I18n.t("dialog.speciesImport.log.validatingGenome"));
                    setProgress(25);
                    GenomeFileValidator.ValidationResult genomeResult = GenomeFileValidator.validateFile(genomeFileObj);
                    if (!genomeResult.isValid()) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.log.genomeValidationFailed",
                            "error", genomeResult.getErrorMessage()));
                    }
                    publish(I18n.t("dialog.speciesImport.log.genomeValidOk", "format", genomeResult.getFormat()));

                    publish(I18n.t("dialog.speciesImport.log.preparingAnnotation"));
                    setProgress(40);
                    File stagedAnnotationFile = prepareStagedAnnotationFile(
                        validationSpeciesName, validationVersion, annotationFileObj);

                    publish(I18n.t("dialog.speciesImport.log.runningGxfFixStaged"));
                    setProgress(50);
                    TBtoolsSequenceExtractor.ExtractionResult fixResult =
                        TBtoolsSequenceExtractor.fixAnnotationFileInPlace(stagedAnnotationFile);
                    if (!fixResult.isSuccess()) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.log.gxfFixFailed",
                            "error", fixResult.getMessage()));
                    }
                    publish(I18n.t("dialog.speciesImport.log.okMessage", "message", fixResult.getMessage()));

                    // Keep the fixed file on disk: import copies it, so a large annotation never has
                    // to be held in memory as a byte array.
                    if (!stagedAnnotationFile.isFile() || stagedAnnotationFile.length() == 0) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.log.fixedAnnotationEmpty"));
                    }

                    publish(I18n.t("dialog.speciesImport.log.validatingFixedAnnotation"));
                    if (TBtoolsSequenceExtractor.isSupportedFormat(stagedAnnotationFile)) {
                        String formatType = TBtoolsSequenceExtractor.getFileFormatString(stagedAnnotationFile);
                        publish(I18n.t("dialog.speciesImport.log.annotationValidDetectedOk", "format", formatType));
                    } else {
                        GenomeFileValidator.ValidationResult annotationResult =
                            GenomeFileValidator.validateFile(stagedAnnotationFile);
                        if (!annotationResult.isValid()) {
                            throw new ImportFailure(I18n.t("dialog.speciesImport.log.annotationValidationFailed",
                                "error", annotationResult.getErrorMessage()));
                        }
                        publish(I18n.t("dialog.speciesImport.log.annotationValidOk", "format", annotationResult.getFormat()));
                    }

                    publish(I18n.t("dialog.speciesImport.log.runningCompatibilityCheck"));
                    setProgress(60);
                    TBtoolsGenomeValidator.TBtoolsValidationResult tbValidation =
                        TBtoolsGenomeValidator.validateGenomeAnnotationMatch(genomeFileObj, stagedAnnotationFile);

                    if (!tbValidation.isValid()) {
                        publish(I18n.t("dialog.speciesImport.log.gxfDetails",
                            "count", tbValidation.getDifferenceGxfSize()));
                        if (!tbValidation.getGxfOnlyIds().isEmpty()) {
                            String missingIds = tbValidation.getGxfOnlyIds().toString();
                            publish(I18n.t("dialog.speciesImport.log.missingIds", "ids",
                                missingIds.substring(0, Math.min(200, missingIds.length()))));
                        }
                        throw new ImportFailure(I18n.t("dialog.speciesImport.log.tbToolsFailed",
                            "error", tbValidation.getMessage()));
                    }

                    publish(I18n.t("dialog.speciesImport.log.tbToolsPassedOk"));
                    publish(I18n.t("dialog.speciesImport.log.statistics", "common", tbValidation.getIntersectionSize(),
                        "genomeOnly", tbValidation.getDifferenceFastaSize()));

                    if (!tbValidation.getIntersectionIds().isEmpty()) {
                        java.util.List<String> commonIdsList = new java.util.ArrayList<>(tbValidation.getIntersectionIds());
                        int showCount = Math.min(5, commonIdsList.size());
                        String idsToShow = commonIdsList.subList(0, showCount).toString();
                        publish(I18n.t("dialog.speciesImport.log.commonIds", "count", showCount,
                            "ids", idsToShow.replaceAll("[\\[\\]]", "")));

                        if (commonIdsList.size() > 5) {
                            publish(I18n.t("dialog.speciesImport.log.moreIds", "count", commonIdsList.size() - 5));
                        }
                    }

                    if (tbValidation.getDifferenceFastaSize() > 0) {
                        publish(I18n.t("dialog.speciesImport.log.unannotatedCount", "count", tbValidation.getDifferenceFastaSize()));
                        if (tbValidation.getDifferenceFastaSize() <= 10 && !tbValidation.getGenomeOnlyIds().isEmpty()) {
                            publish(I18n.t("dialog.speciesImport.log.unannotatedSequences", "ids",
                                tbValidation.getGenomeOnlyIds().toString().replaceAll("[\\[\\]]", "")));
                        }
                    }

                    validatedAnnotationFile = stagedAnnotationFile;
                    validatedAnnotationFileName = stagedAnnotationFile.getName();
                    validatedImportKey = buildImportValidationKey(
                        validationSpeciesName, validationVersion, genomeFile, annotationFile);
                    // Hand the staged file over to the import step instead of deleting it.
                    preparedForImport = true;

                    setProgress(100);
                    publish(I18n.t("dialog.speciesImport.log.validationCompleted"));
                    return true;

                } catch (ImportFailure failure) {
                    pendingValidationError = failure.getMessage();
                    publish(I18n.t("dialog.speciesImport.log.validationFailed", "error", failure.getMessage()));
                    return false;
                } catch (Throwable error) {
                    String message = describeFailure(error);
                    pendingValidationError = message;
                    logger.log(Level.WARNING, "Validation failed", error);
                    publish(I18n.t("dialog.speciesImport.log.validationFailed", "error", message));
                    return false;
                } finally {
                    // A failed validation leaves nothing behind; a successful one keeps the
                    // prepared file so the import step can copy it.
                    if (!preparedForImport) {
                        cleanupValidationStaging();
                    }
                }
            }

            @Override
            protected void process(List<String> chunks) {
                for (String message : chunks) {
                    appendToLog(message);
                }
            }

            @Override
            protected void done() {
                try {
                    boolean valid = get();
                    if (valid) {
                        updateStatus(I18n.t("dialog.speciesImport.status.filesValidated"));
                        importButton.setEnabled(true);
                    } else {
                        updateStatus(I18n.t("dialog.speciesImport.status.validationFailed"));
                        importButton.setEnabled(false);
                        showFailure(I18n.t("dialog.speciesImport.dialogTitle.validationFailed"),
                            pendingValidationError);
                    }
                } catch (Exception e) {
                    updateStatus(I18n.t("dialog.speciesImport.status.validationError", "error", e.getMessage()));
                    importButton.setEnabled(false);
                }
                progressBar.setValue(0);
                progressBar.setString("");
            }
        };

        worker.addPropertyChangeListener(evt -> {
            if ("progress".equals(evt.getPropertyName())) {
                progressBar.setValue((Integer) evt.getNewValue());
            }
        });

        worker.execute();
    }

/**
     * Imports the validated annotation and the genome.
     *
     * <p>Every step either succeeds or aborts the import: the concrete reason is shown in a
     * dialog, and everything this run created — the registered species entry and its
     * directory — is removed before returning. A failed import therefore never leaves a
     * half-built genome behind.</p>
     */
    private void importSpeciesWithPreparedAnnotation() {
        String speciesName = speciesNameField.getText().trim();
        String version = versionField.getText().trim();
        String notes = notesArea.getText().trim();

        if (speciesName.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.speciesImport.message.speciesNameRequired"),
                I18n.t("dialog.speciesImport.dialogTitle.inputRequired"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (version.isEmpty()) {
            version = "1.0";
            versionField.setText(version);
        }

        String currentImportKey = buildImportValidationKey(
            speciesName,
            version,
            genomeFileField.getText().trim(),
            annotationFileField.getText().trim()
        );
        if (validatedAnnotationFile == null
                || !validatedAnnotationFile.isFile()
                || validatedAnnotationFile.length() == 0
                || validatedAnnotationFileName == null
                || validatedImportKey == null
                || !validatedImportKey.equals(currentImportKey)) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.speciesImport.message.validationRequired"),
                I18n.t("dialog.speciesImport.dialogTitle.validationRequired"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        clearLog();
        pendingImportError = null;
        updateStatus(I18n.t("dialog.speciesImport.status.importing"));
        progressBar.setValue(0);
        setControlsEnabled(false);

        final String finalSpeciesName = speciesName;
        final String finalVersion = version;
        final String finalNotes = notes;
        // The already GXF-fixed annotation on disk; import copies it into the species.
        final File finalAnnotationFile = validatedAnnotationFile;
        final String finalAnnotationFileName = validatedAnnotationFileName;

        SwingWorker<Boolean, String> worker = new SwingWorker<Boolean, String>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                SpeciesInfo species = null;
                boolean registered = false;
                try {
                    publish(I18n.t("dialog.speciesImport.log.importStarting",
                        "name", finalSpeciesName, "version", finalVersion));

                    species = new SpeciesInfo(finalSpeciesName, finalVersion);
                    species.setNotes(finalNotes);

                    setProgress(10);
                    publish(I18n.t("dialog.speciesImport.log.creatingDirectories"));
                    String registrationError = speciesManager.addSpeciesSilently(species);
                    if (registrationError != null) {
                        throw new ImportFailure(registrationError);
                    }
                    registered = true;

                    String filePrefix = species.getSpeciesName() + "." + species.getVersion();

                    setProgress(25);
                    publish(I18n.t("dialog.speciesImport.log.copyingGenome"));
                    File sourceGenome = new File(genomeFileField.getText().trim());
                    File targetGenome = new File(species.getSequenceDir(),
                        filePrefix + ".genome." + getFileExtension(sourceGenome));
                    if (!copyFile(sourceGenome, targetGenome)) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.message.copyGenomeFailed",
                            "source", sourceGenome.getAbsolutePath(),
                            "target", targetGenome.getAbsolutePath()));
                    }

                    setProgress(50);
                    publish(I18n.t("dialog.speciesImport.log.cleaningAnnotationDir"));
                    clearDirectoryContents(species.getAnnotationDir());
                    File targetAnnotation = new File(species.getAnnotationDir(), finalAnnotationFileName);
                    publish(I18n.t("dialog.speciesImport.log.writingAnnotation"));
                    try {
                        // Plain copy: the file was already repaired by GXF Fix during
                        // validation, so nothing has to pass through the heap.
                        java.nio.file.Files.copy(finalAnnotationFile.toPath(), targetAnnotation.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (java.io.IOException writeError) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.message.writeAnnotationFailed",
                            "error", writeError.getMessage()), writeError);
                    }

                    setProgress(70);
                    publish(I18n.t("dialog.speciesImport.log.creatingFastaIndex"));
                    if (FastaIndexBuilder.buildIndex(targetGenome)) {
                        publish(I18n.t("dialog.speciesImport.log.fastaIndexCreatedOk"));
                    } else {
                        // The index is an optimisation: extraction and region tools rebuild it.
                        publish(I18n.t("dialog.speciesImport.log.fastaIndexFailed"));
                    }

                    setProgress(75);
                    publish(I18n.t("dialog.speciesImport.log.extractingSequences"));
                    String extractionError =
                        extractCachedSequenceFiles(targetGenome, targetAnnotation, species, filePrefix);
                    if (extractionError != null) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.message.extractSequencesFailed",
                            "error", extractionError));
                    }
                    publish(I18n.t("dialog.speciesImport.log.sequenceFilesGeneratedOk"));

                    setProgress(82);
                    publish(I18n.t("dialog.speciesImport.log.generatingGeneSet"));
                    try {
                        DemoGeneSetGenerator.Result demoResult = DemoGeneSetGenerator.generateDemoGeneSet(species);
                        publish(I18n.t("dialog.speciesImport.log.geneSetCreated",
                            "file", demoResult.getOutputFile().getName(),
                            "count", demoResult.getSelectedTranscriptCount()));
                    } catch (Exception demoException) {
                        // A convenience sample set: its absence never blocks the import.
                        publish(I18n.t("dialog.speciesImport.log.geneSetFailed",
                            "error", demoException.getMessage()));
                        logger.log(Level.WARNING, "Failed to generate demo Gene Set during import", demoException);
                    }

                    setProgress(90);
                    publish(I18n.t("dialog.speciesImport.log.calculatingStatistics"));
                    GenomeData stats = GenomeStatsCalculator.calculateGenomeStats(targetGenome, targetAnnotation);
                    species.setGenomeData(stats);
                    if (stats.saveToFile(species.getStatsFile())) {
                        publish(I18n.t("dialog.speciesImport.log.statisticsSavedOk"));
                    } else {
                        // Statistics are recalculated on demand, so this is reported, not fatal.
                        publish(I18n.t("dialog.speciesImport.log.statisticsSaveFailed"));
                    }

                    setProgress(95);
                    publish(I18n.t("dialog.speciesImport.log.savingMetadata"));
                    SpeciesMetadata metadata = SpeciesMetadata.fromSpeciesInfo(species);
                    if (!metadata.saveToFile(species.getSpeciesDir())) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.message.metadataSaveFailed"));
                    }
                    publish(I18n.t("dialog.speciesImport.log.metadataSavedOk"));

                    setProgress(98);
                    if (!speciesManager.updateSpecies(species)) {
                        throw new ImportFailure(I18n.t("dialog.speciesImport.message.updateSpeciesFailed"));
                    }

                    setProgress(100);
                    publish(I18n.t("dialog.speciesImport.log.importCompleted"));
                    return true;

                } catch (ImportFailure failure) {
                    pendingImportError = failure.getMessage();
                    publish(I18n.t("dialog.speciesImport.log.importFailedWithReason",
                        "error", failure.getMessage()));
                    rollbackImport(species, registered, this::publish);
                    return false;
                } catch (Throwable error) {
                    String message = describeFailure(error);
                    pendingImportError = message;
                    logger.log(Level.SEVERE, "Import failed", error);
                    publish(I18n.t("dialog.speciesImport.log.importFailedWithReason", "error", message));
                    rollbackImport(species, registered, this::publish);
                    return false;
                }
            }

            @Override
            protected void process(List<String> chunks) {
                for (String message : chunks) {
                    appendToLog(message);
                }
            }

            @Override
            protected void done() {
                try {
                    boolean success = get();
                    if (success) {
                        clearPreparedAnnotationState();
                        updateStatus(I18n.t("dialog.speciesImport.status.importCompleted"));
                        JOptionPane.showMessageDialog(SpeciesImportDialog.this,
                            I18n.t("dialog.speciesImport.message.importSuccess"),
                            I18n.t("dialog.speciesImport.dialogTitle.importComplete"), JOptionPane.INFORMATION_MESSAGE);
                        dispose();
                    } else {
                        updateStatus(I18n.t("dialog.speciesImport.status.importFailed"));
                        setControlsEnabled(true);
                        // The prepared annotation file is still valid, so retrying is allowed.
                        importButton.setEnabled(validatedAnnotationFile != null
                            && validatedAnnotationFile.isFile());
                        showFailure(I18n.t("dialog.speciesImport.dialogTitle.importFailed"),
                            pendingImportError);
                    }
                } catch (Exception e) {
                    updateStatus(I18n.t("dialog.speciesImport.status.importError", "error", e.getMessage()));
                    setControlsEnabled(true);
                }
                progressBar.setValue(0);
                progressBar.setString("");
            }
        };

        worker.addPropertyChangeListener(evt -> {
            if ("progress".equals(evt.getPropertyName())) {
                progressBar.setValue((Integer) evt.getNewValue());
            }
        });

        worker.execute();
    }

    /**
     * Removes everything a failed import created: the registry entry, the species
     * directory and any partially written files. Never throws.
     */
    private void rollbackImport(SpeciesInfo species, boolean registered, Consumer<String> log) {
        if (species == null) {
            return;
        }
        try {
            if (registered) {
                boolean discarded =
                    speciesManager.discardSpecies(species.getSpeciesName(), species.getVersion());
                log.accept(discarded
                    ? I18n.t("dialog.speciesImport.log.cleanupDone")
                    : I18n.t("dialog.speciesImport.log.cleanupFailed",
                        "error", I18n.t("dialog.speciesImport.message.speciesNotRegistered")));
            } else if (species.getSpeciesDir() != null && species.getSpeciesDir().exists()) {
                // addSpecies failed after creating part of the tree.
                ValidationStaging.deleteQuietly(species.getSpeciesDir());
                log.accept(I18n.t("dialog.speciesImport.log.cleanupDone"));
            }
        } catch (Throwable cleanupError) {
            logger.log(Level.WARNING, "Could not roll back the failed import", cleanupError);
            log.accept(I18n.t("dialog.speciesImport.log.cleanupFailed",
                "error", describeFailure(cleanupError)));
        }
    }

    /** Turns a throwable into a message that can be shown to the user. */
    private String describeFailure(Throwable error) {
        if (error == null) {
            return I18n.t("dialog.speciesImport.message.unknownError");
        }
        if (error instanceof OutOfMemoryError) {
            return I18n.t("dialog.speciesImport.message.outOfMemory");
        }
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = error.getClass().getSimpleName();
        }
        return message;
    }

    /** Shows a failure the run already reported in the log. */
    private void showFailure(String dialogTitle, String message) {
        if (message == null || message.trim().isEmpty()) {
            return;
        }
        JOptionPane.showMessageDialog(this, message, dialogTitle, JOptionPane.ERROR_MESSAGE);
    }

    private void clearPreparedAnnotationState() {
        validatedAnnotationFile = null;
        validatedAnnotationFileName = null;
        validatedImportKey = null;
        // Removes the staged copy: called when validation restarts, when an import
        // finishes and when this dialog closes.
        cleanupValidationStaging();
    }

    private String buildImportValidationKey(String speciesName, String version, String genomeFile, String annotationFile) {
        return speciesName.trim() + "|" + version.trim() + "|" + genomeFile.trim() + "|" + annotationFile.trim();
    }

    private File prepareStagedAnnotationFile(String speciesName, String version, File sourceAnnotation) throws java.io.IOException {
        // Staging lives outside the data root: validating must never create a species
        // directory that survives a cancelled or failed import.
        cleanupValidationStaging();
        validationStagingDir = ValidationStaging.create(speciesName, version);

        String filePrefix = ValidationStaging.sanitize(speciesName + "." + version);
        File stagedAnnotation = new File(validationStagingDir,
            filePrefix + ".annotation." + getFileExtension(sourceAnnotation));
        if (!copyFile(sourceAnnotation, stagedAnnotation)) {
            throw new java.io.IOException(I18n.t("dialog.speciesImport.message.stageAnnotationFailed"));
        }
        return stagedAnnotation;
    }

    /** Removes the staging directory if one exists. Never throws. */
    private void cleanupValidationStaging() {
        ValidationStaging.deleteQuietly(validationStagingDir);
        validationStagingDir = null;
    }

    private void clearDirectoryContents(File dir) throws java.io.IOException {
        if (dir == null) {
            throw new java.io.IOException(I18n.t("dialog.speciesImport.message.directoryNull"));
        }

        if (!dir.exists()) {
            if (!dir.mkdirs()) {
                throw new java.io.IOException(I18n.t("dialog.speciesImport.message.createDirectoryFailed", "path", dir.getAbsolutePath()));
            }
            return;
        }

        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }

        for (File child : children) {
            deleteRecursively(child);
        }
    }

    private void deleteRecursively(File file) throws java.io.IOException {
        if (file == null || !file.exists()) {
            return;
        }

        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }

        if (!file.delete()) {
            throw new java.io.IOException(I18n.t("dialog.speciesImport.message.deleteFailed", "path", file.getAbsolutePath()));
        }
    }

    /**
     * Copy file with automatic decompression for .gz files
     * If source is .gz, it will be decompressed to target
     * Otherwise, it will be copied normally
     */
    private boolean copyFile(File source, File target) {
        try {
            // Check if source is gzipped
            if (FileReaderUtil.isGzipFile(source)) {
                // Decompress .gz file while copying
                try (java.io.InputStream is = new java.io.FileInputStream(source);
                     java.util.zip.GZIPInputStream gzis = new java.util.zip.GZIPInputStream(is);
                     java.io.OutputStream os = new java.io.FileOutputStream(target)) {

                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = gzis.read(buffer)) > 0) {
                        os.write(buffer, 0, len);
                    }
                }
                logger.info("Decompressed and copied: " + source.getName() + " -> " + target.getName());
            } else {
                // Normal file copy
                java.nio.file.Files.copy(source.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                logger.info("Copied: " + source.getName() + " -> " + target.getName());
            }
            return true;
        } catch (Exception e) {
            logger.severe("Failed to copy file: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Get file extension (ignoring .gz compression)
     * For example: "genome.fasta.gz" returns "fasta"
     */
    private String getFileExtension(File file) {
        // Use FileReaderUtil to get original extension (without .gz)
        String extension = FileReaderUtil.getOriginalFileExtension(file);
        return extension.isEmpty() ? "txt" : extension;
    }
    
    /**
     * Enable/disable controls
     */
    private void setControlsEnabled(boolean enabled) {
        speciesNameField.setEnabled(enabled);
        versionField.setEnabled(enabled);
        notesArea.setEnabled(enabled);
        genomeFileField.setEnabled(enabled);
        annotationFileField.setEnabled(enabled);
        browseGenomeButton.setEnabled(enabled);
        browseAnnotationButton.setEnabled(enabled);
        validateButton.setEnabled(enabled);
        importButton.setEnabled(enabled && validatedAnnotationFile != null
            && validatedAnnotationFile.isFile());
    }
    
    /**
     * Update status label
     */
    private void updateStatus(String message) {
        statusLabel.setText(message);
    }
    
    /**
     * Clear log area
     */
    private void clearLog() {
        logArea.setText("");
    }
    
    /**
     * Append message to log
     */
    private void appendToLog(String message) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(message + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }
    
    /**
     * Custom drag-drop panel
     */
    private static class DropTargetPanel extends JPanel {
        private String message;
        
        public DropTargetPanel(String message) {
            this.message = message;
            setBackground(Color.LIGHT_GRAY);
            setBorder(BorderFactory.createDashedBorder(Color.GRAY, 2, 5, 5, false));
            setPreferredSize(new Dimension(200, 80));
        }
        
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            g.setColor(Color.DARK_GRAY);
            FontMetrics fm = g.getFontMetrics();
            int x = (getWidth() - fm.stringWidth(message)) / 2;
            int y = (getHeight() + fm.getAscent()) / 2;
            g.drawString(message, x, y);
        }
    }
    
    /**
     * Extract cached sequence files (transcripts, CDS, proteins) during import
     */
/**
     * Builds the sequence caches. Returns {@code null} on success, or the concrete reason
     * of the first failed extraction so the caller can report it and roll back.
     */
    private String extractCachedSequenceFiles(File genomeFile, File annotationFile,
            SpeciesInfo species, String filePrefix) {
        try {
            File sequenceDir = species.getSequenceDir();
            boolean allSuccess = true;
            String firstError = null;

            logger.info("Processing annotation file in "
                + TBtoolsSequenceExtractor.getFileFormatString(annotationFile) + " format");

            File transcriptFile = new File(sequenceDir, filePrefix + ".transcripts.fasta");
            TBtoolsSequenceExtractor.ExtractionResult transcriptResult =
                TBtoolsSequenceExtractor.extractRepresentativeTranscripts(
                    genomeFile, annotationFile, transcriptFile, "LONGEST_CDS");
            if (transcriptResult.isSuccess()) {
                logger.info("Extracted " + transcriptResult.getSequencesExtracted()
                    + " representative transcripts");
            } else {
                logger.warning("Failed to extract transcripts: " + transcriptResult.getMessage());
                allSuccess = false;
                if (firstError == null) firstError = transcriptResult.getMessage();
            }

            File allTranscriptFile = new File(sequenceDir, filePrefix + ".all_transcripts.fasta");
            TBtoolsSequenceExtractor.ExtractionResult allTranscriptResult =
                TBtoolsSequenceExtractor.extractAllTranscripts(
                    genomeFile, annotationFile, allTranscriptFile);
            if (allTranscriptResult.isSuccess()) {
                logger.info("Extracted " + allTranscriptResult.getSequencesExtracted()
                    + " total transcripts");
            } else {
                logger.warning("Failed to extract all transcripts: " + allTranscriptResult.getMessage());
                allSuccess = false;
                if (firstError == null) firstError = allTranscriptResult.getMessage();
            }

            File cdsFile = new File(sequenceDir, filePrefix + ".cds.fasta");
            TBtoolsSequenceExtractor.ExtractionResult cdsResult =
                TBtoolsSequenceExtractor.extractRepresentativeCDS(
                    genomeFile, annotationFile, cdsFile, "LONGEST_CDS");
            if (cdsResult.isSuccess()) {
                logger.info("Extracted " + cdsResult.getSequencesExtracted()
                    + " representative CDS sequences");
            } else {
                logger.warning("Failed to extract CDS: " + cdsResult.getMessage());
                allSuccess = false;
                if (firstError == null) firstError = cdsResult.getMessage();
            }

            File allCdsFile = new File(sequenceDir, filePrefix + ".all_cds.fasta");
            TBtoolsSequenceExtractor.ExtractionResult allCdsResult =
                TBtoolsSequenceExtractor.extractAllCDS(
                    genomeFile, annotationFile, allCdsFile);
            if (allCdsResult.isSuccess()) {
                logger.info("Extracted " + allCdsResult.getSequencesExtracted()
                    + " total CDS sequences");
            } else {
                logger.warning("Failed to extract all CDS: " + allCdsResult.getMessage());
                allSuccess = false;
                if (firstError == null) firstError = allCdsResult.getMessage();
            }

            File proteinFile = new File(sequenceDir, filePrefix + ".proteins.fasta");
            TBtoolsSequenceExtractor.ExtractionResult proteinResult =
                TBtoolsSequenceExtractor.extractRepresentativeProteins(
                    genomeFile, annotationFile, proteinFile, "LONGEST_CDS");
            if (proteinResult.isSuccess()) {
                logger.info("Extracted " + proteinResult.getSequencesExtracted()
                    + " representative proteins");
            } else {
                logger.warning("Failed to extract proteins: " + proteinResult.getMessage());
                allSuccess = false;
                if (firstError == null) firstError = proteinResult.getMessage();
            }

            File allProteinFile = new File(sequenceDir, filePrefix + ".all_proteins.fasta");
            TBtoolsSequenceExtractor.ExtractionResult allProteinResult =
                TBtoolsSequenceExtractor.extractAllProteins(
                    genomeFile, annotationFile, allProteinFile);
            if (allProteinResult.isSuccess()) {
                logger.info("Extracted " + allProteinResult.getSequencesExtracted()
                    + " total proteins");
            } else {
                logger.warning("Failed to extract all proteins: " + allProteinResult.getMessage());
                allSuccess = false;
                if (firstError == null) firstError = allProteinResult.getMessage();
            }

            // Abort only when every cache came out empty: that means the annotation and the
            // genome do not belong together. A partial failure (an annotation without CDS,
            // for example) is logged but leaves a usable species.
            if (!hasAnySequenceRecords(
                    transcriptFile, allTranscriptFile, cdsFile, allCdsFile, proteinFile, allProteinFile)) {
                logger.warning("No sequence cache contains a record; genome and annotation likely mismatch");
                return firstError != null
                    ? firstError
                    : I18n.t("dialog.speciesImport.message.noSequenceCaches");
            }
            if (!allSuccess) {
                logger.info("Some sequence caches are empty, but usable sequences were extracted");
            }
            return null;

        } catch (Throwable e) {
            logger.log(Level.WARNING, "Error extracting cached sequence files", e);
            return describeFailure(e);
        }
    }

    /**
     * True when at least one of the generated caches holds a FASTA record.
     *
     * <p>The import must only be aborted when <em>nothing</em> could be extracted, which
     * is the signature of a genome/annotation ID mismatch. An annotation without CDS
     * (non-coding models) legitimately produces no protein cache while transcripts still
     * work, and such a species stays perfectly usable.</p>
     */
    private boolean hasAnySequenceRecords(File... candidates) {
        for (File candidate : candidates) {
            if (candidate == null || !candidate.isFile() || candidate.length() == 0) {
                continue;
            }
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.FileReader(candidate))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith(">")) {
                        return true;
                    }
                }
            } catch (java.io.IOException e) {
                logger.log(Level.FINE, "Could not inspect " + candidate.getName(), e);
            }
        }
        return false;
    }
}
