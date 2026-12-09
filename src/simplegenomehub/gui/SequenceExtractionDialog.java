/*
 * Sequence Extraction Dialog
 */
package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.AnnotationGeneSubsetWriter;
import simplegenomehub.util.fileio.OutputDirectoryOpener;
import simplegenomehub.util.fileio.TBtoolsSequenceExtractor;
import simplegenomehub.util.fileio.RepresentativeTranscriptSelector;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridBagConstraints;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Dialog for extracting sequences from genome and annotation files
 * Supports transcript, CDS, and protein sequence extraction
 * 
 * @author SimpleGenomeHub
 */
public class SequenceExtractionDialog extends JDialog {

    private SpeciesInfo species;

    // Gene selection
    private JCheckBox allGenesCheck;
    private JTextArea geneIdInputArea;
    private JComboBox<String> geneSetComboBox;
    private JButton clearGeneIdsButton;
    private List<File> availableGeneSetFiles;
    
    // Extraction options
    private JCheckBox extractTranscriptsCheck;
    private JCheckBox extractCdsCheck;
    private JCheckBox extractProteinsCheck;
    private JCheckBox extractPromotersCheck;
    private JTextField promoterLengthField;
    private JCheckBox representativeOnlyCheck;
    
    // Representative transcript options
    private JRadioButton longestTranscriptRadio;
    private JRadioButton longestCdsRadio;
    private JRadioButton highestExpressionRadio;
    private JRadioButton firstAnnotationRadio;
    private ButtonGroup representativeGroup;
    
    // Output options
    private JTextField outputDirField;
    private JButton browseButton;
    
    // Control buttons
    private JButton extractButton;
    private JButton extractGffButton;
    private JButton openOutputDirButton;
    private JButton cancelButton;
    
    // Progress components
    private JProgressBar progressBar;
    private JLabel statusLabel;
    private JTextArea logArea;
    
    /**
     * Constructor
     */
    public SequenceExtractionDialog(Window parent, SpeciesInfo species) {
        super(parent, I18n.t("dialog.sequenceExtraction.title", "name", species.getDisplayName()),
                ModalityType.MODELESS);
        
        this.species = species;
        
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        validateInputs();

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();  // Automatically adjust dialog size based on content
        setLocationRelativeTo(parent);
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        // Gene selection components
        allGenesCheck = new JCheckBox(I18n.t("dialog.sequenceExtraction.check.allGenes"), true);
        geneIdInputArea = new JTextArea(3, 36);
        geneIdInputArea.setLineWrap(true);
        geneIdInputArea.setWrapStyleWord(true);
        geneIdInputArea.setBorder(BorderFactory.createLoweredBevelBorder());
        geneSetComboBox = new JComboBox<>();
        geneSetComboBox.setPreferredSize(new Dimension(190, 30));
        geneSetComboBox.setToolTipText(I18n.t("dialog.sequenceExtraction.tip.geneSet"));
        clearGeneIdsButton = new JButton(I18n.t("common.clear"));
        clearGeneIdsButton.setPreferredSize(SimpleGenomeHubStyle.SIZE_BUTTON_80_X_30);
        availableGeneSetFiles = new ArrayList<>();

        // Extraction type checkboxes
        extractTranscriptsCheck = new JCheckBox(
            I18n.t("dialog.sequenceExtraction.check.extractTranscripts"), true);
        extractCdsCheck = new JCheckBox(
            I18n.t("dialog.sequenceExtraction.check.extractCds"), true);
        extractProteinsCheck = new JCheckBox(
            I18n.t("dialog.sequenceExtraction.check.extractProteins"), true);
        extractPromotersCheck = new JCheckBox(
            I18n.t("dialog.sequenceExtraction.check.extractPromoters"), false);
        promoterLengthField = new JTextField("2000", 8);
        promoterLengthField.setToolTipText(I18n.t("dialog.sequenceExtraction.tip.promoterLength"));
        promoterLengthField.setEnabled(false);
        representativeOnlyCheck = new JCheckBox(
            I18n.t("dialog.sequenceExtraction.check.representativeOnly"), false);
        
        // Representative selection options
        longestTranscriptRadio = new JRadioButton(
            I18n.t("dialog.sequenceExtraction.radio.longestTranscript"), true);
        longestCdsRadio = new JRadioButton(
            I18n.t("dialog.sequenceExtraction.radio.longestCds"));
        highestExpressionRadio = new JRadioButton(
            I18n.t("dialog.sequenceExtraction.radio.highestExpression"));
        firstAnnotationRadio = new JRadioButton(
            I18n.t("dialog.sequenceExtraction.radio.firstAnnotation"));
        
        representativeGroup = new ButtonGroup();
        representativeGroup.add(longestTranscriptRadio);
        representativeGroup.add(longestCdsRadio);
        representativeGroup.add(highestExpressionRadio);
        representativeGroup.add(firstAnnotationRadio);
        
        // Output directory
        outputDirField = new JTextField(40);
        browseButton = new JButton(I18n.t("common.browse"));

        // Control buttons
        extractButton = new JButton(I18n.t("dialog.sequenceExtraction.button.extract"));
        extractGffButton = new JButton(I18n.t("dialog.sequenceExtraction.button.generateGff"));
        openOutputDirButton = new JButton(
            I18n.t("dialog.sequenceExtraction.button.openOutputDir"));
        cancelButton = new JButton(I18n.t("common.cancel"));
        
        // Progress components
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setString("");
        statusLabel = new JLabel(I18n.t("dialog.sequenceExtraction.status.ready"));
        
        logArea = new JTextArea(8, 60);
        logArea.setEditable(false);
        logArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);
        logArea.setBorder(BorderFactory.createLoweredBevelBorder());
        
        // Set button sizes
        browseButton.setPreferredSize(new Dimension(80, 25));
        extractButton.setPreferredSize(new Dimension(140, 30));
        extractGffButton.setPreferredSize(new Dimension(140, 30));
        openOutputDirButton.setPreferredSize(new Dimension(160, 30));
        cancelButton.setPreferredSize(new Dimension(80, 30));
        
        // Set consistent button font
        Font buttonFont = SimpleGenomeHubStyle.FONT_SANS_PLAIN_11;
        browseButton.setFont(buttonFont);
        geneSetComboBox.setFont(buttonFont);
        clearGeneIdsButton.setFont(buttonFont);
        extractButton.setFont(buttonFont);
        extractGffButton.setFont(buttonFont);
        openOutputDirButton.setFont(buttonFont);
        cancelButton.setFont(buttonFont);

        applyUniformToggleWidths();
        refreshGeneSetOptions();

        // Set default output directory to species directory
        if (species.getSpeciesDir() != null) {
            File extractedDir = new File(species.getSpeciesDir(), "extracted");
            outputDirField.setText(extractedDir.getAbsolutePath());
        } else {
            outputDirField.setText(System.getProperty("user.home") + File.separator + "Desktop");
        }
        
        // Initially disable representative options
        updateRepresentativeOptions();
        updateGeneSelectionControls(true);
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();

        // Options panel (Sequence Types + Representative Selection)
        JPanel optionsPanel = createOptionsPanel();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        gbc.weighty = 0.0;
        gbc.insets = new Insets(10, 10, 5, 10);
        add(optionsPanel, gbc);

        // Output options panel
        JPanel outputPanel = createOutputPanel();
        gbc.gridy = 1;
        gbc.insets = new Insets(0, 10, 5, 10);
        add(outputPanel, gbc);

        // Bottom panel (Status, Progress, Log, Buttons)
        JPanel bottomPanel = createBottomPanel();
        gbc.gridy = 2;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;
        gbc.insets = new Insets(5, 10, 10, 10);
        add(bottomPanel, gbc);
    }
    
    /**
     * Create extraction options panel
     */
    private JPanel createOptionsPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();

        JPanel geneSelectionPanel = createGeneSelectionPanel();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        gbc.weighty = 0.0;
        gbc.insets = new Insets(0, 0, 10, 0);
        panel.add(geneSelectionPanel, gbc);

        // Sequence types panel
        JPanel typesPanel = new JPanel(new BorderLayout(0, 10));
        typesPanel.setBorder(new TitledBorder(
            I18n.t("dialog.sequenceExtraction.section.sequenceTypes")));

        JPanel typesGrid = createTwoColumnTogglePanel(
            extractTranscriptsCheck,
            extractCdsCheck,
            extractProteinsCheck,
            extractPromotersCheck
        );
        typesPanel.add(typesGrid, BorderLayout.NORTH);

        // Add parameter panel for promoter length
        JPanel typesDetailPanel = new JPanel();
        typesDetailPanel.setOpaque(false);
        typesDetailPanel.setLayout(new BoxLayout(typesDetailPanel, BoxLayout.Y_AXIS));

        JPanel promoterParamPanel = new JPanel();
        promoterParamPanel.setLayout(new BoxLayout(promoterParamPanel, BoxLayout.X_AXIS));
        promoterParamPanel.setOpaque(false);
        promoterParamPanel.add(new JLabel(I18n.t("dialog.sequenceExtraction.label.upstream")));
        promoterParamPanel.add(Box.createHorizontalStrut(5));
        promoterParamPanel.add(promoterLengthField);
        promoterParamPanel.add(Box.createHorizontalStrut(5));
        promoterParamPanel.add(new JLabel(I18n.t("dialog.sequenceExtraction.label.bp")));
        promoterParamPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        typesDetailPanel.add(promoterParamPanel);

        typesDetailPanel.add(Box.createVerticalStrut(10));
        representativeOnlyCheck.setAlignmentX(Component.LEFT_ALIGNMENT);
        typesDetailPanel.add(representativeOnlyCheck);
        typesPanel.add(typesDetailPanel, BorderLayout.CENTER);

        // Add types panel to main panel
        gbc.gridy = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        gbc.weighty = 0.0;  // Don't expand vertically
        gbc.insets = new Insets(0, 0, 10, 0);
        panel.add(typesPanel, gbc);

        // Representative selection options
        JPanel representativePanel = new JPanel(new BorderLayout(0, 10));
        representativePanel.setBorder(new TitledBorder(
            I18n.t("dialog.sequenceExtraction.section.representative")));

        JPanel representativeGrid = createTwoColumnTogglePanel(
            longestTranscriptRadio,
            longestCdsRadio,
            highestExpressionRadio,
            firstAnnotationRadio
        );
        representativePanel.add(representativeGrid, BorderLayout.NORTH);

        // Add description
        JTextArea descArea = new JTextArea(
            I18n.t("dialog.sequenceExtraction.desc.representative"));
        descArea.setEditable(false);
        descArea.setOpaque(false);
        descArea.setFont(SimpleGenomeHubStyle.plain(descArea.getFont(), 11f));
        descArea.setLineWrap(true);
        descArea.setWrapStyleWord(true);
        descArea.setBorder(BorderFactory.createEmptyBorder(10, 10, 5, 10));
        representativePanel.add(descArea, BorderLayout.CENTER);

        // Add representative panel to main panel
        gbc.gridy = 2;
        gbc.weighty = 0.0;  // Don't expand vertically
        gbc.insets = new Insets(0, 0, 0, 0);
        panel.add(representativePanel, gbc);

        return panel;
    }

    private JPanel createGeneSelectionPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 6));
        panel.setBorder(new TitledBorder(
            I18n.t("dialog.sequenceExtraction.section.geneSelection")));

        JPanel modePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        modePanel.setOpaque(false);
        modePanel.add(allGenesCheck);
        panel.add(modePanel, BorderLayout.NORTH);

        JPanel lookupPanel = new JPanel(new BorderLayout(6, 0));
        lookupPanel.setOpaque(false);
        lookupPanel.add(new JLabel(I18n.t("dialog.sequenceExtraction.label.sequenceIdLookup")),
            BorderLayout.WEST);
        lookupPanel.add(new JScrollPane(geneIdInputArea), BorderLayout.CENTER);

        JPanel controlsPanel = new JPanel();
        controlsPanel.setOpaque(false);
        controlsPanel.setLayout(new BoxLayout(controlsPanel, BoxLayout.Y_AXIS));
        geneSetComboBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        clearGeneIdsButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        controlsPanel.add(geneSetComboBox);
        controlsPanel.add(Box.createVerticalStrut(6));
        controlsPanel.add(clearGeneIdsButton);
        lookupPanel.add(controlsPanel, BorderLayout.EAST);

        panel.add(lookupPanel, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createTwoColumnTogglePanel(AbstractButton... buttons) {
        JPanel panel = new JPanel(new GridLayout(0, 2, 12, 8));
        panel.setOpaque(false);
        for (AbstractButton button : buttons) {
            button.setHorizontalAlignment(SwingConstants.LEFT);
            panel.add(button);
        }
        return panel;
    }

    private void applyUniformToggleWidths() {
        AbstractButton[] buttons = new AbstractButton[] {
            extractTranscriptsCheck,
            extractCdsCheck,
            extractProteinsCheck,
            extractPromotersCheck,
            representativeOnlyCheck,
            longestTranscriptRadio,
            longestCdsRadio,
            highestExpressionRadio,
            firstAnnotationRadio
        };

        int maxWidth = 0;
        int maxHeight = 0;
        for (AbstractButton button : buttons) {
            Dimension preferredSize = button.getPreferredSize();
            maxWidth = Math.max(maxWidth, preferredSize.width);
            maxHeight = Math.max(maxHeight, preferredSize.height);
        }

        Dimension uniformSize = new Dimension(maxWidth, maxHeight);
        for (AbstractButton button : buttons) {
            button.setPreferredSize(uniformSize);
            button.setMinimumSize(uniformSize);
            button.setMaximumSize(uniformSize);
        }
    }
    
    /**
     * Create output options panel
     */
    private JPanel createOutputPanel() {
        JPanel panel = new JPanel();
        panel.setBorder(new TitledBorder(
            I18n.t("dialog.sequenceExtraction.section.output")));
        panel.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();

        // Label
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = new Insets(5, 5, 5, 5);
        panel.add(new JLabel(I18n.t("dialog.sequenceExtraction.label.outputDirectory")), gbc);

        // TextField - expands horizontally
        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        panel.add(outputDirField, gbc);

        // Button - no expansion
        gbc.gridx = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0.0;
        panel.add(browseButton, gbc);

        return panel;
    }
    
    /**
     * Create bottom panel with progress and controls
     */
    private JPanel createBottomPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();

        // Status and progress panel
        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.setBorder(BorderFactory.createEtchedBorder());
        statusPanel.add(statusLabel, BorderLayout.WEST);
        statusPanel.add(progressBar, BorderLayout.CENTER);

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        gbc.weighty = 0.0;
        gbc.insets = new Insets(0, 0, 5, 0);
        panel.add(statusPanel, gbc);

        // Log area panel
        JPanel logPanel = new JPanel(new GridBagLayout());
        logPanel.setBorder(new TitledBorder(
            I18n.t("dialog.sequenceExtraction.section.log")));
        GridBagConstraints logGbc = new GridBagConstraints();

        JScrollPane logScrollPane = new JScrollPane(logArea);
        logScrollPane.setPreferredSize(new Dimension(620, 120));

        logGbc.gridx = 0;
        logGbc.gridy = 0;
        logGbc.fill = GridBagConstraints.BOTH;
        logGbc.weightx = 1.0;
        logGbc.weighty = 1.0;
        logPanel.add(logScrollPane, logGbc);

        gbc.gridy = 1;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;
        gbc.insets = new Insets(0, 0, 5, 0);
        panel.add(logPanel, gbc);

        // Control buttons panel
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttonPanel.add(extractButton);
        buttonPanel.add(extractGffButton);
        buttonPanel.add(openOutputDirButton);
        buttonPanel.add(cancelButton);

        gbc.gridy = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weighty = 0.0;
        gbc.insets = new Insets(0, 0, 0, 0);
        panel.add(buttonPanel, gbc);

        return panel;
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        allGenesCheck.addActionListener(e -> updateGeneSelectionControls(true));
        geneSetComboBox.addActionListener(e -> loadSelectedGeneSet());
        clearGeneIdsButton.addActionListener(e -> clearGeneSelection());

        representativeOnlyCheck.addActionListener(e -> updateRepresentativeOptions());

        extractPromotersCheck.addActionListener(e -> {
            promoterLengthField.setEnabled(extractPromotersCheck.isSelected());
        });

        browseButton.addActionListener(e -> browseForOutputDirectory());
        
        extractButton.addActionListener(e -> performExtraction());
        
        extractGffButton.addActionListener(e -> generateRepresentativeGff());
        
        openOutputDirButton.addActionListener(e -> openOutputDirectory());
        
        cancelButton.addActionListener(e -> dispose());
    }
    
    /**
     * Update representative options availability
     */
    private void updateRepresentativeOptions() {
        boolean enabled = representativeOnlyCheck.isSelected();
        longestTranscriptRadio.setEnabled(enabled);
        longestCdsRadio.setEnabled(enabled);
        highestExpressionRadio.setEnabled(enabled);
        firstAnnotationRadio.setEnabled(enabled);
    }

    private void refreshGeneSetOptions() {
        availableGeneSetFiles.clear();
        for (File setFile : GeneSetImportSupport.loadAvailableSetFiles(species)) {
            if (GeneSetFileSupport.detectSetKind(setFile) == GeneSetFileSupport.SetKind.GENE) {
                availableGeneSetFiles.add(setFile);
            }
        }

        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement(availableGeneSetFiles.isEmpty()
            ? I18n.t("dialog.sequenceExtraction.option.noGeneSets")
            : I18n.t("dialog.sequenceExtraction.option.loadGeneSet"));
        for (File setFile : availableGeneSetFiles) {
            model.addElement(getGeneSetDisplayName(setFile));
        }
        geneSetComboBox.setModel(model);
        geneSetComboBox.setSelectedIndex(0);
    }

    private void loadSelectedGeneSet() {
        int selectedIndex = geneSetComboBox.getSelectedIndex();
        if (selectedIndex <= 0) {
            return;
        }

        int fileIndex = selectedIndex - 1;
        if (fileIndex >= availableGeneSetFiles.size()) {
            geneSetComboBox.setSelectedIndex(0);
            return;
        }

        File setFile = availableGeneSetFiles.get(fileIndex);
        try {
            List<String> ids = GeneSetFileSupport.parseGeneIds(
                GeneSetFileSupport.readGeneSetContent(setFile));
            if (ids.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.sequenceExtraction.message.emptyGeneSet"),
                    I18n.t("dialog.sequenceExtraction.emptyGeneSet.title"), JOptionPane.WARNING_MESSAGE);
                geneSetComboBox.setSelectedIndex(0);
                return;
            }
            geneIdInputArea.setText(String.join("\n", ids));
            geneIdInputArea.setCaretPosition(0);
            geneIdInputArea.requestFocusInWindow();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.loadGeneSetFailed", "error", ex.getMessage()),
                I18n.t("dialog.sequenceExtraction.loadError.title"), JOptionPane.ERROR_MESSAGE);
            geneSetComboBox.setSelectedIndex(0);
        }
    }

    private String getGeneSetDisplayName(File setFile) {
        String name = setFile.getName();
        String suffix = ".gene.txt";
        return name.toLowerCase().endsWith(suffix)
            ? name.substring(0, name.length() - suffix.length())
            : name;
    }

    private void clearGeneSelection() {
        geneIdInputArea.setText("");
        if (geneSetComboBox.getItemCount() > 0) {
            geneSetComboBox.setSelectedIndex(0);
        }
        geneIdInputArea.requestFocusInWindow();
    }

    private void updateGeneSelectionControls(boolean controlsEnabled) {
        boolean customSelectionEnabled = controlsEnabled && !allGenesCheck.isSelected();
        geneIdInputArea.setEnabled(customSelectionEnabled);
        geneSetComboBox.setEnabled(customSelectionEnabled && !availableGeneSetFiles.isEmpty());
        clearGeneIdsButton.setEnabled(customSelectionEnabled);
    }

    private Set<String> resolveTargetGeneIds() {
        if (allGenesCheck.isSelected()) {
            return Collections.emptySet();
        }

        List<String> inputIds = parseTargetIds(geneIdInputArea.getText());
        if (inputIds.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.noGeneIds"),
                I18n.t("dialog.sequenceExtraction.noGeneIds.title"), JOptionPane.WARNING_MESSAGE);
            return null;
        }

        try {
            GeneSetImportSupport.GeneIdResolution resolution =
                GeneSetImportSupport.resolveGeneIds(species, inputIds);
            List<String> missingIds = resolution.getMissingIds();
            if (!missingIds.isEmpty()) {
                showMissingGeneIds(missingIds);
                return null;
            }

            LinkedHashSet<String> resolvedGeneIds =
                new LinkedHashSet<>(resolution.getResolvedGeneIds());
            if (resolvedGeneIds.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.sequenceExtraction.message.noGenesFound"),
                    I18n.t("dialog.sequenceExtraction.noGenesFound.title"), JOptionPane.WARNING_MESSAGE);
                return null;
            }
            return resolvedGeneIds;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.resolveFailed", "error", ex.getMessage()),
                I18n.t("dialog.sequenceExtraction.resolveError.title"), JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    private List<String> parseTargetIds(String rawInput) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (rawInput == null) {
            return new ArrayList<>();
        }
        for (String rawId : rawInput.split("[,;\\n\\r\\s]+")) {
            String id = rawId.trim();
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return new ArrayList<>(ids);
    }

    private void showMissingGeneIds(List<String> missingIds) {
        JTextArea messageArea = new JTextArea(12, 48);
        messageArea.setEditable(false);
        messageArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        messageArea.setText(I18n.t("dialog.sequenceExtraction.message.missingIds",
            "ids", String.join("\n", missingIds)));
        messageArea.setCaretPosition(0);
        JOptionPane.showMessageDialog(this, new JScrollPane(messageArea),
            I18n.t("dialog.sequenceExtraction.missingIds.title"), JOptionPane.WARNING_MESSAGE);
    }
    
    /**
     * Browse for output directory
     */
    private void browseForOutputDirectory() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setDialogTitle(I18n.t("dialog.sequenceExtraction.chooser.selectOutputDir"));
        
        String currentPath = outputDirField.getText();
        if (!currentPath.isEmpty()) {
            File currentDir = new File(currentPath);
            if (currentDir.exists()) {
                fileChooser.setCurrentDirectory(currentDir);
            }
        }
        
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedDir = fileChooser.getSelectedFile();
            outputDirField.setText(selectedDir.getAbsolutePath());
        }
    }
    
    /**
     * Open output directory in system file explorer
     */
    private void openOutputDirectory() {
        String outputPath = outputDirField.getText().trim();
        if (outputPath.isEmpty()) {
            JOptionPane.showMessageDialog(this, 
                I18n.t("dialog.sequenceExtraction.message.noOutputDir"), 
                I18n.t("dialog.sequenceExtraction.noOutputDir.title"), 
                JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        File outputDir = new File(outputPath);
        if (!outputDir.exists()) {
            int result = JOptionPane.showConfirmDialog(this,
                I18n.t("dialog.sequenceExtraction.message.outputDirNotExist"),
                I18n.t("dialog.sequenceExtraction.createDir.title"),
                JOptionPane.YES_NO_OPTION);
            
            if (result == JOptionPane.YES_OPTION) {
                if (!outputDir.mkdirs()) {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("dialog.sequenceExtraction.message.createDirFailed"),
                        I18n.t("common.error"),
                        JOptionPane.ERROR_MESSAGE);
                    return;
                }
            } else {
                return;
            }
        }
        
        try {
            OutputDirectoryOpener.openDirectory(outputDir);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.openDirFailed", "error", e.getMessage()),
                I18n.t("common.error"),
                JOptionPane.ERROR_MESSAGE);
        }
    }
    
    /**
     * Validate inputs
     */
    private void validateInputs() {
        // Check if species has necessary files
        boolean hasGenome = species.hasGenomeFiles();
        boolean hasAnnotation = species.hasAnnotationFiles();
        
        if (!hasGenome || !hasAnnotation) {
            String message = I18n.t("dialog.sequenceExtraction.message.missingFiles.header");
            if (!hasGenome) message += I18n.t("dialog.sequenceExtraction.message.missingFiles.genome");
            if (!hasAnnotation) message += I18n.t("dialog.sequenceExtraction.message.missingFiles.annotation");
            message += I18n.t("dialog.sequenceExtraction.message.missingFiles.footer");
            
            JOptionPane.showMessageDialog(this, message,
                I18n.t("dialog.sequenceExtraction.missingFiles.title"), JOptionPane.WARNING_MESSAGE);
            
            extractButton.setEnabled(false);
        }
    }
    
    /**
     * Perform sequence extraction
     */
    private void performExtraction() {
        // Validate selections
        if (!extractTranscriptsCheck.isSelected() &&
            !extractCdsCheck.isSelected() &&
            !extractProteinsCheck.isSelected() &&
            !extractPromotersCheck.isSelected()) {

            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.selectSequenceType"),
                I18n.t("dialog.sequenceExtraction.noSelection.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        Set<String> targetGeneIds = resolveTargetGeneIds();
        if (targetGeneIds == null) {
            return;
        }
        
        String outputPath = outputDirField.getText().trim();
        if (outputPath.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.specifyOutputDir"),
                I18n.t("dialog.sequenceExtraction.noOutputDir.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        File outputDir = new File(outputPath);
        if (!outputDir.exists()) {
            if (!outputDir.mkdirs()) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.sequenceExtraction.message.createDirFailed"),
                    I18n.t("dialog.sequenceExtraction.createDirFailed.title"), JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        
        // Disable controls during extraction
        setControlsEnabled(false);
        clearLog();
        updateStatus(I18n.t("dialog.sequenceExtraction.status.starting"));
        progressBar.setValue(0);
        
        // Get input files
        File genomeFile = getGenomeFile();
        File annotationFile = getAnnotationFile();
        
        if (genomeFile == null || annotationFile == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.filesNotFound"),
                I18n.t("dialog.sequenceExtraction.filesNotFound.title"), JOptionPane.ERROR_MESSAGE);
            setControlsEnabled(true);
            return;
        }
        
        // Reasons collected for the final error dialog; the log alone is easy to miss.
        final List<String> failureDetails = Collections.synchronizedList(new ArrayList<>());

        SwingWorker<Boolean, String> worker = new SwingWorker<Boolean, String>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                File selectedAnnotationFile = null;
                try {
                    File extractionAnnotationFile = annotationFile;
                    if (!targetGeneIds.isEmpty()) {
                        publish(I18n.t("dialog.sequenceExtraction.log.preparingAnnotation",
                            "count", targetGeneIds.size()));
                        selectedAnnotationFile = AnnotationGeneSubsetWriter.createSubset(
                            annotationFile, targetGeneIds);
                        extractionAnnotationFile = selectedAnnotationFile;
                    }

                    AtomicInteger completedTasks = new AtomicInteger(0);
                    int totalTasks = 0;
                    
                    // Count total tasks
                    if (extractTranscriptsCheck.isSelected()) totalTasks++;
                    if (extractCdsCheck.isSelected()) totalTasks++;
                    if (extractProteinsCheck.isSelected()) totalTasks++;
                    if (extractPromotersCheck.isSelected()) totalTasks++;
                    
                    boolean success = true;
                    
                    // Extract transcripts
                    if (extractTranscriptsCheck.isSelected()) {
                        publish(I18n.t("dialog.sequenceExtraction.log.extractingTranscripts"));
                        String transcriptFileName = species.getSpeciesDirectoryName() +
                            (representativeOnlyCheck.isSelected() ? "_representative_transcripts.fasta" : "_transcripts.fasta");
                        File outputFile = new File(outputDir, transcriptFileName);

                        TBtoolsSequenceExtractor.ExtractionResult result;
                        if (representativeOnlyCheck.isSelected()) {
                            String criteria = getSelectionCriteria();
                            publish(I18n.t("dialog.sequenceExtraction.log.usingRepresentativeCriteria",
                                "criteria", criteria));
                            result = TBtoolsSequenceExtractor.extractRepresentativeTranscripts(
                                genomeFile, extractionAnnotationFile, outputFile, criteria);
                        } else {
                            result = TBtoolsSequenceExtractor.extractAllTranscripts(
                                genomeFile, extractionAnnotationFile, outputFile);
                        }

                        if (result.isSuccess()) {
                            publish(I18n.t("dialog.sequenceExtraction.log.extractedTranscripts",
                                "file", outputFile.getName(),
                                "count", result.getSequencesExtracted()));
                            publishExtractionNote(result);
                        } else {
                            publish(I18n.t("dialog.sequenceExtraction.log.transcriptFailed",
                                "error", result.getMessage()));
                            failureDetails.add(I18n.t("dialog.sequenceExtraction.log.transcriptFailed",
                                "error", result.getMessage()));
                            success = false;
                        }

                        setProgress((completedTasks.incrementAndGet() * 100) / totalTasks);
                    }
                    
                    // Extract CDS
                    if (extractCdsCheck.isSelected()) {
                        publish(I18n.t("dialog.sequenceExtraction.log.extractingCds"));
                        String cdsFileName = species.getSpeciesDirectoryName() +
                            (representativeOnlyCheck.isSelected() ? "_representative_cds.fasta" : "_cds.fasta");
                        File outputFile = new File(outputDir, cdsFileName);

                        TBtoolsSequenceExtractor.ExtractionResult result;
                        if (representativeOnlyCheck.isSelected()) {
                            String criteria = getSelectionCriteria();
                            result = TBtoolsSequenceExtractor.extractRepresentativeCDS(
                                genomeFile, extractionAnnotationFile, outputFile, criteria);
                        } else {
                            result = TBtoolsSequenceExtractor.extractAllCDS(
                                genomeFile, extractionAnnotationFile, outputFile);
                        }

                        if (result.isSuccess()) {
                            publish(I18n.t("dialog.sequenceExtraction.log.extractedCds",
                                "file", outputFile.getName(),
                                "count", result.getSequencesExtracted()));
                            publishExtractionNote(result);
                        } else {
                            publish(I18n.t("dialog.sequenceExtraction.log.cdsFailed",
                                "error", result.getMessage()));
                            failureDetails.add(I18n.t("dialog.sequenceExtraction.log.cdsFailed",
                                "error", result.getMessage()));
                            success = false;
                        }

                        setProgress((completedTasks.incrementAndGet() * 100) / totalTasks);
                    }
                    
                    // Extract proteins
                    if (extractProteinsCheck.isSelected()) {
                        publish(I18n.t("dialog.sequenceExtraction.log.extractingProteins"));
                        String proteinFileName = species.getSpeciesDirectoryName() +
                            (representativeOnlyCheck.isSelected() ? "_representative_proteins.fasta" : "_proteins.fasta");
                        File outputFile = new File(outputDir, proteinFileName);

                        TBtoolsSequenceExtractor.ExtractionResult result;
                        if (representativeOnlyCheck.isSelected()) {
                            String criteria = getSelectionCriteria();
                            result = TBtoolsSequenceExtractor.extractRepresentativeProteins(
                                genomeFile, extractionAnnotationFile, outputFile, criteria);
                        } else {
                            result = TBtoolsSequenceExtractor.extractAllProteins(
                                genomeFile, extractionAnnotationFile, outputFile);
                        }

                        if (result.isSuccess()) {
                            publish(I18n.t("dialog.sequenceExtraction.log.extractedProteins",
                                "file", outputFile.getName(),
                                "count", result.getSequencesExtracted()));
                            publishExtractionNote(result);
                        } else {
                            publish(I18n.t("dialog.sequenceExtraction.log.proteinFailed",
                                "error", result.getMessage()));
                            failureDetails.add(I18n.t("dialog.sequenceExtraction.log.proteinFailed",
                                "error", result.getMessage()));
                            success = false;
                        }

                        setProgress((completedTasks.incrementAndGet() * 100) / totalTasks);
                    }

                    // Extract promoter sequences if selected
                    if (extractPromotersCheck.isSelected()) {
                        publish(I18n.t("dialog.sequenceExtraction.log.extractingPromoters"));

                        try {
                            int promoterLength = getPromoterLength();
                            publish(I18n.t("dialog.sequenceExtraction.log.promoterLength",
                                "length", promoterLength));

                            String promoterFileName = species.getSpeciesDirectoryName() + "_promoters.fasta";
                            File outputFile = new File(outputDir, promoterFileName);

                            TBtoolsSequenceExtractor.ExtractionResult result =
                                TBtoolsSequenceExtractor.extractPromoters(
                                    genomeFile, extractionAnnotationFile, outputFile, promoterLength);

                            if (result.isSuccess()) {
                                publish(I18n.t("dialog.sequenceExtraction.log.extractedPromoters",
                                    "file", outputFile.getName(),
                                    "count", result.getSequencesExtracted()));
                            } else {
                                publish(I18n.t("dialog.sequenceExtraction.log.promoterFailed",
                                    "error", result.getMessage()));
                                failureDetails.add(I18n.t("dialog.sequenceExtraction.log.promoterFailed",
                                    "error", result.getMessage()));
                                success = false;
                            }
                        } catch (NumberFormatException e) {
                            publish(I18n.t("dialog.sequenceExtraction.log.invalidPromoterLength",
                                    "error", e.getMessage()));
                            failureDetails.add(I18n.t("dialog.sequenceExtraction.log.invalidPromoterLength",
                                    "error", e.getMessage()));
                            success = false;
                        } catch (Exception e) {
                            publish(I18n.t("dialog.sequenceExtraction.log.promoterError",
                                    "error", e.getMessage()));
                            failureDetails.add(I18n.t("dialog.sequenceExtraction.log.promoterError",
                                    "error", e.getMessage()));
                            success = false;
                        }

                        setProgress((completedTasks.incrementAndGet() * 100) / totalTasks);
                    }

                    if (success) {
                        publish(I18n.t("dialog.sequenceExtraction.log.extractionSuccess"));
                    } else {
                        publish(I18n.t("dialog.sequenceExtraction.log.extractionErrors"));
                    }
                    
                    return success;
                    
                } catch (Exception e) {
                    publish(I18n.t("dialog.sequenceExtraction.log.error", "error", e.getMessage()));
                    return false;
                } finally {
                    deleteTemporaryFile(selectedAnnotationFile);
                }
            }
            
            @Override
            protected void process(java.util.List<String> chunks) {
                for (String message : chunks) {
                    appendToLog(message);
                }
            }
            
            @Override
            protected void done() {
                try {
                    boolean success = get();
                    if (success) {
                        updateStatus(I18n.t("dialog.sequenceExtraction.status.completed"));
                        JOptionPane.showMessageDialog(SequenceExtractionDialog.this,
                            I18n.t("dialog.sequenceExtraction.message.extractionComplete",
                                "path", outputDir.getAbsolutePath()),
                            I18n.t("dialog.sequenceExtraction.extractionComplete.title"),
                            JOptionPane.INFORMATION_MESSAGE);
                        // Reveal the produced files without making the user find the folder.
                        OutputDirectoryOpener.autoOpen(outputDir);
                    } else {
                        updateStatus(I18n.t("dialog.sequenceExtraction.status.completedWithErrors"));
                        showFailureReport(failureDetails,
                            I18n.t("dialog.sequenceExtraction.status.completedWithErrors"));
                    }
                } catch (Exception e) {
                    updateStatus(I18n.t("dialog.sequenceExtraction.status.failed", "error", e.getMessage()));
                    showFailureReport(failureDetails, e.getMessage());
                } finally {
                    setControlsEnabled(true);
                    progressBar.setValue(0);
                    progressBar.setString("");
                }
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
     * Genome FASTA of this species.
     *
     * <p>Delegating to {@link SpeciesInfo#getGenomeFile()} keeps the file preference
     * (imported {@code *.genome.*} first, derived files excluded, accepted extensions
     * such as {@code .fna}) identical to every other part of the application. The old
     * local scan could pick a {@code .cds.fasta} or an unsupported spelling.</p>
     */
    private File getGenomeFile() {
        return species.getGenomeFile();
    }

    /**
     * Annotation file of this species, using the same preference rules as the rest of
     * the application instead of an unsorted directory listing.
     */
    private File getAnnotationFile() {
        return species.getAnnotationFile();
    }

    /**
     * Shows why an extraction did not finish.
     *
     * <p>The log area is easy to overlook, and a failed run used to end with only a
     * status label, so users reported "extraction produces nothing" without ever
     * seeing the reason. The collected reasons are repeated in a modal dialog.</p>
     */
    private void showFailureReport(List<String> details, String fallback) {
        StringBuilder report = new StringBuilder();
        if (details != null) {
            synchronized (details) {
                for (String detail : details) {
                    if (detail == null || detail.trim().isEmpty()) {
                        continue;
                    }
                    if (report.length() > 0) {
                        report.append('\n');
                    }
                    report.append(detail.trim());
                }
            }
        }
        if (report.length() == 0) {
            report.append(fallback == null ? "" : fallback);
        }

        JTextArea reportArea = new JTextArea(report.toString(), 10, 60);
        reportArea.setEditable(false);
        reportArea.setLineWrap(true);
        reportArea.setWrapStyleWord(true);
        reportArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        reportArea.setCaretPosition(0);

        JOptionPane.showMessageDialog(this, new JScrollPane(reportArea),
            I18n.t("dialog.sequenceExtraction.extractionFailed.title"), JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Get and validate promoter length input
     */
    private int getPromoterLength() throws NumberFormatException {
        String text = promoterLengthField.getText().trim();
        int length = Integer.parseInt(text);
        if (length <= 0) {
            throw new NumberFormatException(
                I18n.t("dialog.sequenceExtraction.message.promoterLengthPositive"));
        }
        if (length > 10000) {
            throw new NumberFormatException(
                I18n.t("dialog.sequenceExtraction.message.promoterLengthTooLarge"));
        }
        return length;
    }

    /**
     * Get selection criteria (simplified for now)
     */
    private String getSelectionCriteria() {
        if (longestTranscriptRadio.isSelected()) {
            return "LONGEST_TRANSCRIPT";
        } else if (longestCdsRadio.isSelected()) {
            return "LONGEST_CDS";
        } else if (highestExpressionRadio.isSelected()) {
            return "HIGHEST_EXPRESSION";
        } else {
            return "FIRST_IN_ANNOTATION";
        }
    }
    
    /**
     * Enable/disable controls
     */
    private void setControlsEnabled(boolean enabled) {
        allGenesCheck.setEnabled(enabled);
        updateGeneSelectionControls(enabled);
        extractTranscriptsCheck.setEnabled(enabled);
        extractCdsCheck.setEnabled(enabled);
        extractProteinsCheck.setEnabled(enabled);
        extractPromotersCheck.setEnabled(enabled);
        promoterLengthField.setEnabled(enabled && extractPromotersCheck.isSelected());
        representativeOnlyCheck.setEnabled(enabled);
        longestTranscriptRadio.setEnabled(enabled && representativeOnlyCheck.isSelected());
        longestCdsRadio.setEnabled(enabled && representativeOnlyCheck.isSelected());
        highestExpressionRadio.setEnabled(enabled && representativeOnlyCheck.isSelected());
        firstAnnotationRadio.setEnabled(enabled && representativeOnlyCheck.isSelected());
        outputDirField.setEnabled(enabled);
        browseButton.setEnabled(enabled);
        extractButton.setEnabled(enabled);
        extractGffButton.setEnabled(enabled);
    }
    
    /**
     * Update status
     */
    private void updateStatus(String message) {
        statusLabel.setText(message);
    }
    
    /**
     * Clear log
     */
    private void clearLog() {
        logArea.setText("");
    }
    
    /**
     * Append to log
     */
    private void appendToLog(String message) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(message + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    /**
     * Reports a note attached to a successful extraction, such as "transcripts were
     * taken from CDS records because the annotation has no exon rows". Without this
     * the fallback happened silently.
     */
    private void publishExtractionNote(TBtoolsSequenceExtractor.ExtractionResult result) {
        if (result == null) {
            return;
        }
        String note = result.getMessage();
        if (note != null && !note.trim().isEmpty()) {
            appendToLog(note.trim());
        }
    }
    private void deleteTemporaryFile(File file) {
        if (file != null && file.exists() && !file.delete()) {
            file.deleteOnExit();
        }
    }
    
    /**
     * Generate representative transcript GFF3 file
     */
    private void generateRepresentativeGff() {
        Set<String> targetGeneIds = resolveTargetGeneIds();
        if (targetGeneIds == null) {
            return;
        }

        String outputPath = outputDirField.getText().trim();
        if (outputPath.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.specifyOutputDir"),
                I18n.t("dialog.sequenceExtraction.noOutputDir.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        File outputDir = new File(outputPath);
        if (!outputDir.exists()) {
            if (!outputDir.mkdirs()) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("dialog.sequenceExtraction.message.createDirFailed"),
                    I18n.t("dialog.sequenceExtraction.createDirFailed.title"), JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        
        // Disable controls during generation
        setControlsEnabled(false);
        clearLog();
        updateStatus(I18n.t("dialog.sequenceExtraction.status.gffStarting"));
        progressBar.setValue(0);
        
        // Get input files
        File genomeFile = getGenomeFile();
        File annotationFile = getAnnotationFile();
        
        if (genomeFile == null || annotationFile == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.sequenceExtraction.message.filesNotFound"),
                I18n.t("dialog.sequenceExtraction.filesNotFound.title"), JOptionPane.ERROR_MESSAGE);
            setControlsEnabled(true);
            return;
        }
        
        SwingWorker<Boolean, String> worker = new SwingWorker<Boolean, String>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                File selectedAnnotationFile = null;
                try {
                    publish(I18n.t("dialog.sequenceExtraction.log.startingGff"));

                    File generationAnnotationFile = annotationFile;
                    if (!targetGeneIds.isEmpty()) {
                        publish(I18n.t("dialog.sequenceExtraction.log.preparingAnnotation",
                            "count", targetGeneIds.size()));
                        selectedAnnotationFile = AnnotationGeneSubsetWriter.createSubset(
                            annotationFile, targetGeneIds);
                        generationAnnotationFile = selectedAnnotationFile;
                    }
                    
                    setProgress(25);
                    
                    // Convert selection criteria to enum
                    RepresentativeTranscriptSelector.SelectionCriteria criteria = convertSelectionCriteria(getSelectionCriteria());
                    publish(I18n.t("dialog.sequenceExtraction.log.usingCriteria",
                                "criteria", criteria));
                    
                    setProgress(50);
                    
                    // Generate GFF3 output file
                    File outputFile = new File(outputDir, species.getSpeciesDirectoryName() + "_representative.gff3");
                    
                    publish(I18n.t("dialog.sequenceExtraction.log.writingGff",
                                "file", outputFile.getName()));
                    
                    setProgress(75);
                    
                    // Use the existing RepresentativeTranscriptSelector to generate the annotation
                    boolean success = RepresentativeTranscriptSelector.generateRepresentativeAnnotation(
                        generationAnnotationFile, outputFile, criteria);
                    
                    setProgress(100);
                    
                    if (success) {
                        publish(I18n.t("dialog.sequenceExtraction.log.gffSuccess"));
                        publish(I18n.t("dialog.sequenceExtraction.log.outputFile",
                                    "path", outputFile.getAbsolutePath()));
                    } else {
                        publish(I18n.t("dialog.sequenceExtraction.log.gffFailed"));
                        return false;
                    }
                    
                    return true;
                    
                } catch (Exception e) {
                    publish(I18n.t("dialog.sequenceExtraction.log.error", "error", e.getMessage()));
                    return false;
                } finally {
                    deleteTemporaryFile(selectedAnnotationFile);
                }
            }
            
            @Override
            protected void process(java.util.List<String> chunks) {
                for (String message : chunks) {
                    appendToLog(message);
                }
            }
            
            @Override
            protected void done() {
                try {
                    boolean success = get();
                    if (success) {
                        updateStatus(I18n.t("dialog.sequenceExtraction.status.gffCompleted"));
                        JOptionPane.showMessageDialog(SequenceExtractionDialog.this,
                            I18n.t("dialog.sequenceExtraction.message.generationComplete",
                                "path", outputDir.getAbsolutePath()),
                            I18n.t("dialog.sequenceExtraction.generationComplete.title"),
                            JOptionPane.INFORMATION_MESSAGE);
                        OutputDirectoryOpener.autoOpen(outputDir);
                    } else {
                        updateStatus(I18n.t("dialog.sequenceExtraction.status.gffFailed"));
                    }
                } catch (Exception e) {
                    updateStatus(I18n.t("dialog.sequenceExtraction.status.gffError", "error", e.getMessage()));
                } finally {
                    setControlsEnabled(true);
                    progressBar.setValue(0);
                    progressBar.setString("");
                }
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
     * Convert string criteria to SelectionCriteria enum
     */
    private RepresentativeTranscriptSelector.SelectionCriteria convertSelectionCriteria(String criteria) {
        switch (criteria) {
            case "LONGEST_TRANSCRIPT":
                return RepresentativeTranscriptSelector.SelectionCriteria.LONGEST_TRANSCRIPT;
            case "LONGEST_CDS":
                return RepresentativeTranscriptSelector.SelectionCriteria.LONGEST_CDS;
            case "HIGHEST_EXPRESSION":
                return RepresentativeTranscriptSelector.SelectionCriteria.MOST_EXONS; // Map to closest available
            case "FIRST_IN_ANNOTATION":
            default:
                return RepresentativeTranscriptSelector.SelectionCriteria.CANONICAL; // Map to default
        }
    }
}
