package simplegenomehub.gui;

import simplegenomehub.util.fileio.GenomeFileExtensions;
import simplegenomehub.util.fileio.OutputDirectoryOpener;
import biocjava.bioIO.FastX.Fasta;
import simplegenomehub.i18n.I18n;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.TbToolsFastaProvider;
import toolsKit.GUItools.DragDropFileEnterListener;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.dnd.DropTarget;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/**
 * Dialog for extracting chromosome region sequences using TBtools SeqExtracterAccordingFAindex
 * Supports two input formats:
 * 1. ChrID    StartPos    EndPos
 * 2. GeneID    ChrID    StartPos    EndPos
 */
public class ChromosomeRegionExtractorDialog extends JDialog {

    private SpeciesInfo speciesInfo;
    private JTextArea regionListTextArea;
    private JTextArea outputTextArea;
    private JTextField outputFileField;
    private JButton extractButton;
    private JButton browseOutputButton;
    private JButton loadRegionFileButton;
    private JComboBox<String> regionSetComboBox;
    private JProgressBar progressBar;
    private JLabel statusLabel;
    private JCheckBox includeGeneNameCheckBox;
    private JCheckBox reverseComplementCheckBox;
    private java.util.List<File> availableRegionSetFiles;
    private JDialog tbToolsProgressDialog;
    
    public ChromosomeRegionExtractorDialog(Frame parent, SpeciesInfo speciesInfo) {
        super(parent, I18n.t("dialog.regionExtractor.title"), Dialog.ModalityType.MODELESS);
        this.speciesInfo = speciesInfo;
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1000, 700);
        setLocationRelativeTo(parent);
    }
    
    private void initializeComponents() {
        // Region list input area
        regionListTextArea = new JTextArea(15, 50);
        regionListTextArea.setFont(SimpleGenomeHubStyle.FONT_COURIER_NEW_PLAIN_12);
        regionListTextArea.setLineWrap(false);  // Disable line wrapping to preserve formatting
        regionListTextArea.setWrapStyleWord(false);  // Don't wrap at word boundaries
        regionListTextArea.setTabSize(8);  // Larger tab size for better column separation
        
        // Use explicit spaces instead of relying on tabs for the example text
        regionListTextArea.setText(I18n.t("dialog.regionExtractor.placeholder.regions"));
        
        // File selection components
        outputTextArea = new JTextArea(10, 50);
        outputTextArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        outputTextArea.setEditable(false);
        outputTextArea.setLineWrap(false);
        outputTextArea.setWrapStyleWord(false);
        outputFileField = new JTextField(30);
        browseOutputButton = new JButton(I18n.t("common.browse"));
        loadRegionFileButton = new JButton(I18n.t("dialog.regionExtractor.button.loadRegionFile"));
        regionSetComboBox = new JComboBox<>();
        regionSetComboBox.setToolTipText(I18n.t("dialog.regionExtractor.tip.regionSet"));
        availableRegionSetFiles = new ArrayList<>();
        
        // Options
        includeGeneNameCheckBox = new JCheckBox(
            I18n.t("dialog.regionExtractor.check.includeGeneName"), false);
        reverseComplementCheckBox = new JCheckBox(
            I18n.t("dialog.regionExtractor.check.reverseComplement"), true);
        
        // Action buttons
        extractButton = new JButton(I18n.t("dialog.regionExtractor.button.extract"));
        extractButton.setBackground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON);
        extractButton.setForeground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_TEXT);
        extractButton.setBorder(BorderFactory.createLineBorder(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_BORDER, 1));
        extractButton.setFocusPainted(false);
        extractButton.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        extractButton.setPreferredSize(new Dimension(160, 36));
        
        // Status components
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setString(I18n.t("common.ready"));
        statusLabel = new JLabel(I18n.t("dialog.regionExtractor.status.ready"));
        
        // Setup drag and drop for region list
        new DropTarget(regionListTextArea, new DragDropFileEnterListener(regionListTextArea));

        regionSetComboBox.setPreferredSize(new Dimension(220, 28));
        regionSetComboBox.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
        refreshRegionSetOptions();
    }
    
    private void setupLayout() {
        setLayout(new BorderLayout());
        
        // Main panel
        JPanel mainPanel = new JPanel(new BorderLayout());
        mainPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        // Top panel - species info
        JPanel speciesPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        speciesPanel.setBorder(new TitledBorder(
                I18n.t("dialog.regionExtractor.section.species")));
        speciesPanel.add(new JLabel(I18n.t("dialog.regionExtractor.label.species",
            "species", speciesInfo.getSpeciesName(),
            "version", speciesInfo.getVersion())));
        File primaryGenome = TbToolsFastaProvider.findPrimaryGenome(speciesInfo);
        if (primaryGenome != null) {
            speciesPanel.add(new JLabel(I18n.t("dialog.regionExtractor.label.genome",
                "file", primaryGenome.getName())));
        }
        mainPanel.add(speciesPanel, BorderLayout.NORTH);
        
        // Center panel - region input
        JPanel centerPanel = new JPanel(new BorderLayout());
        
        // Region list panel
        JPanel regionPanel = new JPanel(new BorderLayout());
        regionPanel.setBorder(new TitledBorder(
                I18n.t("dialog.regionExtractor.section.regionInput")));
        
        JPanel regionButtonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        regionButtonPanel.add(loadRegionFileButton);
        
        // Add sample data button
        JButton sampleDataButton = new JButton(I18n.t("dialog.regionExtractor.button.sampleData"));
        sampleDataButton.setToolTipText(I18n.t("dialog.regionExtractor.tip.sampleData"));
        sampleDataButton.addActionListener(e -> insertSampleData());
        regionButtonPanel.add(sampleDataButton);

        regionButtonPanel.add(regionSetComboBox);
        
        regionButtonPanel.add(new JLabel(I18n.t("dialog.regionExtractor.label.dropHint")));
        regionPanel.add(regionButtonPanel, BorderLayout.NORTH);
        
        JScrollPane regionScrollPane = new JScrollPane(regionListTextArea);
        regionScrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        regionScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        regionPanel.add(regionScrollPane, BorderLayout.CENTER);

        // Add format cleanup button after layout is complete
        SwingUtilities.invokeLater(() -> addFormatCleanupButton());

        // Options panel
        JPanel optionsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 4));
        optionsPanel.setBorder(new TitledBorder(
                I18n.t("dialog.regionExtractor.section.options")));
        optionsPanel.setOpaque(false);
        optionsPanel.add(includeGeneNameCheckBox);
        optionsPanel.add(reverseComplementCheckBox);
        centerPanel.add(regionPanel, BorderLayout.CENTER);
        centerPanel.add(optionsPanel, BorderLayout.SOUTH);

        JPanel bottomPanel = new JPanel(new BorderLayout(0, 10));
        JPanel outputPreviewPanel = new JPanel(new BorderLayout());
        outputPreviewPanel.setBorder(new TitledBorder(
                I18n.t("dialog.regionExtractor.section.output")));
        JScrollPane outputScrollPane = new JScrollPane(outputTextArea);
        outputScrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        outputScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        outputPreviewPanel.add(outputScrollPane, BorderLayout.CENTER);

        JSplitPane contentSplitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, centerPanel, outputPreviewPanel);
        contentSplitPane.setResizeWeight(0.72);
        contentSplitPane.setDividerLocation(430);
        SimpleGenomeHubUi.styleSplitPane(contentSplitPane);
        mainPanel.add(contentSplitPane, BorderLayout.CENTER);

        JPanel outputPanel = new JPanel(new BorderLayout());
        outputPanel.setBorder(new TitledBorder(
                I18n.t("dialog.regionExtractor.section.outputFile")));
        JPanel outputFieldPanel = new JPanel(new BorderLayout());
        outputFieldPanel.add(outputFileField, BorderLayout.CENTER);
        JPanel outputActionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        outputActionPanel.add(browseOutputButton);
        outputActionPanel.add(extractButton);
        outputFieldPanel.add(outputActionPanel, BorderLayout.EAST);
        outputPanel.add(outputFieldPanel, BorderLayout.CENTER);

        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.add(progressBar, BorderLayout.NORTH);
        statusPanel.add(statusLabel, BorderLayout.SOUTH);
        bottomPanel.add(outputPanel, BorderLayout.NORTH);
        bottomPanel.add(statusPanel, BorderLayout.SOUTH);
        mainPanel.add(bottomPanel, BorderLayout.SOUTH);

        add(mainPanel, BorderLayout.CENTER);
    }
    
    private void setupEventHandlers() {
        loadRegionFileButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                loadRegionFile();
            }
        });
        
        browseOutputButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                selectOutputFile();
            }
        });

        regionSetComboBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                loadSelectedRegionSetIntoInput();
            }
        });
        
        extractButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                performExtraction();
            }
        });
    }
    
    private void loadRegionFile() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle(I18n.t("dialog.regionExtractor.chooser.regionList"));
        fileChooser.setFileFilter(new javax.swing.filechooser.FileFilter() {
            @Override
            public boolean accept(File f) {
                return f.isDirectory() || 
                       f.getName().toLowerCase().endsWith(".txt") ||
                       f.getName().toLowerCase().endsWith(".tsv") ||
                       f.getName().toLowerCase().endsWith(".csv");
            }
            
            @Override
            public String getDescription() {
                return I18n.t("dialog.regionExtractor.filter.textFiles");
            }
        });
        
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            try {
                StringBuilder content = new StringBuilder();
                BufferedReader reader = new BufferedReader(new FileReader(selectedFile));
                String line;
                while ((line = reader.readLine()) != null) {
                    content.append(line).append("\n");
                }
                reader.close();
                regionListTextArea.setText(content.toString());
                statusLabel.setText(I18n.t("dialog.regionExtractor.status.loadedRegionFile",
                        "name", selectedFile.getName()));
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, 
                    I18n.t("dialog.regionExtractor.message.loadFileError", "error", ex.getMessage()),
                    I18n.t("dialog.regionExtractor.loadError.title"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void refreshRegionSetOptions() {
        availableRegionSetFiles = loadRegionSetFiles();

        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement(availableRegionSetFiles.isEmpty()
            ? I18n.t("dialog.regionExtractor.option.noRegionSets")
            : I18n.t("dialog.regionExtractor.option.loadRegionSet"));
        for (File regionSetFile : availableRegionSetFiles) {
            model.addElement(GeneSetFileSupport.extractDisplayName(regionSetFile));
        }

        regionSetComboBox.setModel(model);
        regionSetComboBox.setSelectedIndex(0);
        regionSetComboBox.setEnabled(!availableRegionSetFiles.isEmpty());
    }

    private java.util.List<File> loadRegionSetFiles() {
        java.util.List<File> files = new ArrayList<>();
        File geneSetDir = speciesInfo.getGeneSetDir();
        if (geneSetDir == null || !geneSetDir.isDirectory()) {
            return files;
        }

        File[] regionSetFiles = geneSetDir.listFiles((dir, name) ->
            GeneSetFileSupport.detectSetKind(name) == GeneSetFileSupport.SetKind.REGION);
        if (regionSetFiles == null || regionSetFiles.length == 0) {
            return files;
        }

        java.util.Arrays.sort(regionSetFiles, java.util.Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File regionSetFile : regionSetFiles) {
            files.add(regionSetFile);
        }
        return files;
    }

    private void loadSelectedRegionSetIntoInput() {
        int selectedIndex = regionSetComboBox.getSelectedIndex();
        if (selectedIndex <= 0) {
            return;
        }

        int fileIndex = selectedIndex - 1;
        if (fileIndex < 0 || fileIndex >= availableRegionSetFiles.size()) {
            regionSetComboBox.setSelectedIndex(0);
            return;
        }

        File selectedRegionSetFile = availableRegionSetFiles.get(fileIndex);
        try {
            String content = GeneSetFileSupport.readGeneSetContent(selectedRegionSetFile).trim();
            if (content.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.regionExtractor.message.emptyRegionSet"),
                    I18n.t("dialog.regionExtractor.emptyRegionSet.title"),
                    JOptionPane.WARNING_MESSAGE);
                regionSetComboBox.setSelectedIndex(0);
                return;
            }

            regionListTextArea.setText(content + "\n");
            regionListTextArea.setCaretPosition(0);
            regionListTextArea.requestFocusInWindow();
            statusLabel.setText(I18n.t("dialog.regionExtractor.status.loadedRegionSet",
                    "name", GeneSetFileSupport.extractDisplayName(selectedRegionSetFile)));
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.regionExtractor.message.loadRegionSetFailed", "error", e.getMessage()),
                I18n.t("dialog.regionExtractor.regionSetLoadError.title"),
                JOptionPane.ERROR_MESSAGE);
        }
    }
    
    private void selectOutputFile() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle(I18n.t("dialog.regionExtractor.chooser.outputFasta"));
        fileChooser.setSelectedFile(new File("extracted_sequences.fasta"));
        fileChooser.setFileFilter(new javax.swing.filechooser.FileFilter() {
            @Override
            public boolean accept(File f) {
                return f.isDirectory() || 
                       GenomeFileExtensions.isGenomeFasta(f.getName());
            }
            
            @Override
            public String getDescription() {
                return I18n.t("dialog.regionExtractor.filter.fastaFiles");
            }
        });
        
        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            outputFileField.setText(fileChooser.getSelectedFile().getAbsolutePath());
        }
    }
    
    private void performExtraction() {
        String regionText = regionListTextArea.getText().trim();
        String outputPath = outputFileField.getText().trim();
        
        // Validate inputs
        if (regionText.isEmpty() || regionText.replaceAll("#[^\n]*\n", "").trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, 
                I18n.t("dialog.regionExtractor.message.noRegions"),
                I18n.t("dialog.regionExtractor.inputError.title"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        
        File primaryGenome = TbToolsFastaProvider.findPrimaryGenome(speciesInfo);
        if (primaryGenome == null || !primaryGenome.isFile()) {
            JOptionPane.showMessageDialog(this, 
                I18n.t("dialog.regionExtractor.message.noGenomeFile"),
                I18n.t("dialog.regionExtractor.genomeError.title"), JOptionPane.ERROR_MESSAGE);
            return;
        }

        outputTextArea.setText("");
        
        // Disable controls during extraction
        extractButton.setEnabled(false);
        progressBar.setIndeterminate(true);
        progressBar.setString(I18n.t("dialog.regionExtractor.progress.extracting"));
        statusLabel.setText(I18n.t("dialog.regionExtractor.status.processing"));
        
        // Perform extraction in background thread
        SwingWorker<String, String> worker = new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() throws Exception {
                publish(I18n.t("dialog.regionExtractor.log.initializing"));

                TbToolsFastaProvider provider = null;
                try {
                    publish(I18n.t("dialog.regionExtractor.log.loadingIndex"));
                    provider = TbToolsFastaProvider.open(speciesInfo, new TbToolsFastaProvider.FallbackListener() {
                        @Override
                        public void fallbackStarted(File primaryGenome) {
                            publish(I18n.t("dialog.regionExtractor.log.buildingTbToolsFallback"));
                            SwingUtilities.invokeLater(() -> showTbToolsProgressDialog());
                        }

                        @Override
                        public void fallbackFinished() {
                            SwingUtilities.invokeLater(() -> hideTbToolsProgressDialog());
                        }
                    });
                    publish(provider.isUsingFallback()
                        ? I18n.t("dialog.regionExtractor.log.usingTbToolsFallback")
                        : I18n.t("dialog.regionExtractor.log.usingPrimaryGenome"));

                    // Parse region text and extract sequences
                    StringBuilder extractedContent = new StringBuilder();
                    String[] lines = regionText.split("\n");

                    int processedCount = 0;
                    int totalCount = 0;
                    int extractedSequenceCount = 0;

                    // Count non-comment lines
                    for (String line : lines) {
                        if (!line.trim().isEmpty() && !line.trim().startsWith("#")) {
                            totalCount++;
                        }
                    }

                    publish(I18n.t("dialog.regionExtractor.log.extractingCount",
                        "count", totalCount));

                    for (String line : lines) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) {
                            continue;
                        }

                        processedCount++;
                        publish(I18n.t("dialog.regionExtractor.log.processingRegion",
                            "processed", processedCount, "total", totalCount, "line", line));

                        try {
                            String[] parts = line.split("\\s+");
                            Fasta extractedSeq = null;
                            String fallbackHeader = null;

                            if (parts.length == 3) {
                                // Format: ChrID StartPos EndPos
                                String chrId = parts[0];
                                long startPos = Long.parseLong(parts[1]);
                                long endPos = Long.parseLong(parts[2]);
                                fallbackHeader = chrId + "_" + startPos + "_" + endPos;

                                extractedSeq = provider.getOneFastaSubSeq(chrId, startPos, endPos);
                                if (extractedSeq == null) {
                                    System.err.println("Warning: Could not extract sequence for " + chrId + ":" + startPos + "-" + endPos);
                                }
                            } else if (parts.length == 4) {
                                // Format: GeneID ChrID StartPos EndPos
                                String geneId = parts[0];
                                String chrId = parts[1];
                                long startPos = Long.parseLong(parts[2]);
                                long endPos = Long.parseLong(parts[3]);
                                fallbackHeader = geneId + "_" + chrId + "_" + startPos + "_" + endPos;

                                extractedSeq = provider.getOneFastaSubSeq(geneId, chrId, startPos, endPos);
                                if (extractedSeq == null) {
                                    System.err.println("Warning: Could not extract sequence for " + geneId + " (" + chrId + ":" + startPos + "-" + endPos + ")");
                                }
                            } else {
                                System.err.println("Warning: Invalid format for line: " + line);
                            }

                            if (extractedSeq != null) {
                                String fastaText = GeneSetBlastLauncher.buildFastaEntry(
                                    extractedSeq.getId(),
                                    fallbackHeader != null ? fallbackHeader : extractedSeq.getId(),
                                    extractedSeq.getSeq()
                                );
                                if (!fastaText.isEmpty()) {
                                    if (extractedContent.length() > 0) {
                                        extractedContent.append(System.lineSeparator());
                                    }
                                    extractedContent.append(fastaText);
                                    extractedSequenceCount++;
                                }
                            }

                        } catch (NumberFormatException ex) {
                            System.err.println("Warning: Invalid position numbers in line: " + line);
                        } catch (Exception ex) {
                            System.err.println("Warning: Error processing line: " + line + " - " + ex.getMessage());
                        }
                    }

                    if (extractedSequenceCount == 0) {
                        throw new IllegalStateException(
                            I18n.t("dialog.regionExtractor.message.noSequences")
                        );
                    }

                    if (!outputPath.isEmpty()) {
                        Files.writeString(new File(outputPath).toPath(), extractedContent.toString(), StandardCharsets.UTF_8);
                    }

                    publish(I18n.t("dialog.regionExtractor.log.completed",
                        "processed", processedCount, "count", extractedSequenceCount));
                    return extractedContent.toString();
                } finally {
                    if (provider != null) {
                        provider.close();
                    }
                }
            }
            
            @Override
            protected void process(java.util.List<String> chunks) {
                for (String message : chunks) {
                    statusLabel.setText(message);
                }
            }
            
            @Override
            protected void done() {
                try {
                    String extractedContent = get();
                    progressBar.setIndeterminate(false);
                    outputTextArea.setText(extractedContent);
                    outputTextArea.setCaretPosition(0);
                    progressBar.setValue(100);
                    progressBar.setString(I18n.t("dialog.regionExtractor.progress.completed"));
                    if (outputPath.isEmpty()) {
                        statusLabel.setText(I18n.t("dialog.regionExtractor.status.extractedToOutput"));
                        JOptionPane.showMessageDialog(ChromosomeRegionExtractorDialog.this,
                            I18n.t("dialog.regionExtractor.message.extracted"),
                            I18n.t("dialog.regionExtractor.extractionComplete.title"), JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        statusLabel.setText(I18n.t("dialog.regionExtractor.status.extractedToPath",
                            "path", outputPath));
                        JOptionPane.showMessageDialog(ChromosomeRegionExtractorDialog.this,
                            I18n.t("dialog.regionExtractor.message.extracted"),
                            I18n.t("dialog.regionExtractor.extractionComplete.title"), JOptionPane.INFORMATION_MESSAGE);
                        // Single-file result: reveal it in the folder, selected.
                        OutputDirectoryOpener.autoOpen(new java.io.File(outputPath));
                    }
                } catch (Exception ex) {
                    Throwable cause = rootCause(ex);
                    String message = cause.getMessage() != null ? cause.getMessage() : cause.toString();
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString(I18n.t("dialog.regionExtractor.progress.error"));
                    statusLabel.setText(I18n.t("dialog.regionExtractor.status.error", "error", message));
                    JOptionPane.showMessageDialog(ChromosomeRegionExtractorDialog.this,
                        I18n.t("dialog.regionExtractor.message.extractionError", "error", message),
                        I18n.t("dialog.regionExtractor.extractionError.title"), JOptionPane.ERROR_MESSAGE);
                } finally {
                    hideTbToolsProgressDialog();
                    extractButton.setEnabled(true);
                }
            }
        };
        
        worker.execute();
    }

    /**
     * Shows an indeterminate progress window while the TBtools-compatible genome copy is
     * being generated. TBtools does not report progress for that operation, so the window
     * explains that large genomes can take a while instead of pretending to know a percentage.
     */
    private void showTbToolsProgressDialog() {
        if (tbToolsProgressDialog != null) {
            return;
        }

        JDialog dialog = new JDialog(this,
            I18n.t("dialog.regionExtractor.progress.buildingTbToolsTitle"),
            Dialog.ModalityType.DOCUMENT_MODAL);

        JPanel content = new JPanel(new BorderLayout(10, 14));
        content.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        JLabel message = new JLabel("<html><body style='width:420px'>"
            + I18n.t("dialog.regionExtractor.progress.buildingTbTools") + "</body></html>");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        bar.setStringPainted(false);

        content.add(message, BorderLayout.NORTH);
        content.add(bar, BorderLayout.CENTER);

        dialog.setContentPane(content);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.setResizable(false);
        dialog.pack();
        dialog.setLocationRelativeTo(this);

        tbToolsProgressDialog = dialog;
        dialog.setVisible(true);
    }

    private void hideTbToolsProgressDialog() {
        JDialog dialog = tbToolsProgressDialog;
        tbToolsProgressDialog = null;
        if (dialog != null) {
            dialog.dispose();
        }
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null
                && (current instanceof java.util.concurrent.ExecutionException
                    || current instanceof java.util.concurrent.CompletionException)) {
            current = current.getCause();
        }
        return current == null ? error : current;
    }
    
    /**
     * Add a button to clean up text formatting
     */
    private void addFormatCleanupButton() {
        JButton cleanupButton = new JButton(I18n.t("dialog.regionExtractor.button.formatText"));
        cleanupButton.setToolTipText(I18n.t("dialog.regionExtractor.tip.formatText"));
        cleanupButton.addActionListener(e -> cleanupTextFormatting());
        
        // Find the region button panel and add the cleanup button
        Container parent = regionListTextArea.getParent().getParent();
        if (parent instanceof JPanel) {
            JPanel regionPanel = (JPanel) parent;
            Component[] components = regionPanel.getComponents();
            for (Component comp : components) {
                if (comp instanceof JPanel) {
                    JPanel buttonPanel = (JPanel) comp;
                    if (buttonPanel.getLayout() instanceof FlowLayout) {
                        buttonPanel.add(new JLabel("  |  "));
                        buttonPanel.add(cleanupButton);
                        break;
                    }
                }
            }
        }
    }
    
    /**
     * Clean up text formatting to ensure proper column alignment
     */
    private void cleanupTextFormatting() {
        String text = regionListTextArea.getText();
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        
        // Split into lines and clean each line
        String[] lines = text.split("\n");
        StringBuilder cleanedText = new StringBuilder();
        
        for (String line : lines) {
            if (line.trim().isEmpty() || line.trim().startsWith("#")) {
                // Keep comment lines and empty lines as-is
                cleanedText.append(line).append("\n");
            } else {
                // Clean up data lines by normalizing whitespace
                String cleanedLine = line.trim();
                // Split by any whitespace and rejoin with consistent spacing
                String[] parts = cleanedLine.split("\\s+");
                if (parts.length >= 3) {
                    // Format as fixed-width columns for better alignment
                    StringBuilder formattedLine = new StringBuilder();
                    for (int i = 0; i < parts.length; i++) {
                        if (i == 0) {
                            // First column (ID) - pad to 16 characters
                            formattedLine.append(String.format("%-16s", parts[i]));
                        } else if (i == 1 && parts.length == 4) {
                            // Second column in 4-column format (ChrID) - pad to 12 characters
                            formattedLine.append(String.format("%-12s", parts[i]));
                        } else if (i < parts.length - 1) {
                            // Numeric columns - pad to 12 characters, right-aligned
                            formattedLine.append(String.format("%12s", parts[i]));
                            formattedLine.append("    "); // 4 spaces between columns
                        } else {
                            // Last column
                            formattedLine.append(String.format("%12s", parts[i]));
                        }
                    }
                    cleanedText.append(formattedLine.toString()).append("\n");
                } else {
                    // Keep lines with insufficient columns as-is
                    cleanedText.append(cleanedLine).append("\n");
                }
            }
        }
        
        // Update text
        String newText = cleanedText.toString();
        if (!newText.equals(text)) {
            // Save cursor position
            int caretPosition = regionListTextArea.getCaretPosition();
            
            // Update text
            regionListTextArea.setText(newText);
            
            // Restore cursor position (with bounds checking)
            try {
                if (caretPosition <= newText.length()) {
                    regionListTextArea.setCaretPosition(caretPosition);
                }
            } catch (Exception e) {
                // If position is invalid, place at end
                regionListTextArea.setCaretPosition(newText.length());
            }
            
            statusLabel.setText(I18n.t("dialog.regionExtractor.status.formatted"));
        }
    }
    
    /**
     * Insert sample data with proper formatting
     */
    private void insertSampleData() {
        String currentText = regionListTextArea.getText();
        
        // Clear existing content if it's just the default template
        if (currentText.contains(I18n.t("dialog.regionExtractor.placeholder.regionsMarker"))) {
            currentText = "";
        }
        
        // Sample data with explicit spacing that works well in monospace font
        String sampleData = I18n.t("dialog.regionExtractor.sample.data");
        
        // Add sample data to existing content
        String newText = currentText + (currentText.isEmpty() ? "" : "\n") + sampleData;
        regionListTextArea.setText(newText);
        
        // Move cursor to end
        regionListTextArea.setCaretPosition(newText.length());
        
        statusLabel.setText(I18n.t("dialog.regionExtractor.status.sampleInserted"));
    }
}
