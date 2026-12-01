package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;
import biocjava.bioDoer.Eggnog.EggnogDbConstants;
import biocjava.bioDoer.Kegg.KeggBackEndConstants;
import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.model.GeneAnnotationData;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.AutoFunctionalAnnotationService;
import simplegenomehub.util.fileio.KeggBackendManager;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.Map;

/**
 * Lightweight configuration dialog for automatic eggNOG-based annotation.
 */
public class AutoFunctionalAnnotationDialog extends JDialog {

    private final SpeciesInfo species;

    private JComboBox<String> taxScopeCombo;
    private JSpinner cpuSpinner;
    private JTextField evalueField;
    private JTextField outputPrefixField;
    private JTextField proteinFileField;
    private JComboBox<String> keggModeCombo;
    private JComboBox<String> keggTypeCombo;
    private JTextField customKeggField;
    private JButton browseCustomKeggButton;
    private JTextArea statusArea;
    private JProgressBar progressBar;
    private JButton runButton;
    private JButton cancelButton;
    /** True once a run wrote at least one annotation type; used to open the browser next. */
    private boolean annotationsImported;

    public AutoFunctionalAnnotationDialog(Window parent, SpeciesInfo species) {
        super(parent, I18n.t("dialog.autoAnnotation.title", "name", species.getSpeciesName()), ModalityType.MODELESS);
        this.species = species;
        initializeComponents();
        setupLayout();
        setupEvents();
        installPrimaryRunButtonStyleRefresh();
        setSize(820, 520);
        setMinimumSize(new Dimension(780, 480));
        setLocationRelativeTo(parent);
    }

    private void initializeComponents() {
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();

        taxScopeCombo = new JComboBox<>(EggnogDbConstants.allTaxScopes());
        taxScopeCombo.setSelectedItem(config.getProperty(SimpleGenomeHubConfig.EGGNOG_TAX_SCOPE));
        SimpleGenomeHubUi.setComboBoxDisplayWidth(taxScopeCombo, 260);

        cpuSpinner = new JSpinner(new SpinnerNumberModel(
            config.getIntProperty(SimpleGenomeHubConfig.EGGNOG_CPU, 8), 1, 256, 1));
        evalueField = new JTextField(config.getProperty(SimpleGenomeHubConfig.EGGNOG_EVALUE) != null
            ? config.getProperty(SimpleGenomeHubConfig.EGGNOG_EVALUE) : "0.001", 12);
        outputPrefixField = new JTextField(buildDefaultOutputPrefix(), 24);

        proteinFileField = new JTextField(resolveProteinPath(), 42);
        proteinFileField.setEditable(false);

        keggModeCombo = new JComboBox<>(new String[]{"Preset Backend", "Custom Backend"});
        String savedMode = config.getProperty(SimpleGenomeHubConfig.EGGNOG_KEGG_BACKEND_MODE);
        keggModeCombo.setSelectedItem("CUSTOM".equalsIgnoreCase(savedMode) ? "Custom Backend" : "Preset Backend");
        SimpleGenomeHubUi.setComboBoxDisplayWidth(keggModeCombo, 180);

        keggTypeCombo = new JComboBox<>(KeggBackEndConstants.BACKEND_TYPES);
        String savedType = config.getProperty(SimpleGenomeHubConfig.EGGNOG_KEGG_BACKEND_TYPE);
        keggTypeCombo.setSelectedItem(savedType != null && !savedType.isEmpty() ? savedType : "Plants");
        SimpleGenomeHubUi.setComboBoxDisplayWidth(keggTypeCombo, 220);

        customKeggField = new JTextField(36);
        String savedCustom = config.getProperty(SimpleGenomeHubConfig.KEGG_CUSTOM_BACKEND_PATH);
        if (savedCustom != null) {
            customKeggField.setText(savedCustom);
        }
        browseCustomKeggButton = new JButton(I18n.t("common.browse"));

        statusArea = new JTextArea(12, 60);
        statusArea.setEditable(false);
        statusArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);
        statusArea.setText(I18n.t("dialog.autoAnnotation.header.intro"));

        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);

        runButton = new JButton(I18n.t("dialog.autoAnnotation.button.run"));
        cancelButton = new JButton(I18n.t("common.cancel"));
        normalizeBottomButtonSizes();
        applyPrimaryRunButtonStyle();

        updateKeggControls();
    }

    private void setupLayout() {
        setLayout(new BorderLayout(10, 10));

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(createConfigPanel(), BorderLayout.NORTH);
        root.add(createStatusPanel(), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(8, 8));
        bottom.add(progressBar, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancelButton);
        buttons.add(runButton);
        bottom.add(buttons, BorderLayout.EAST);

        add(root, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
    }

    private JPanel createConfigPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(new TitledBorder(I18n.t("dialog.autoAnnotation.section.configuration")));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.inputProteins")), gbc);
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0; gbc.gridwidth = 3;
        panel.add(proteinFileField, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0; gbc.gridwidth = 1;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.taxScope")), gbc);
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        panel.add(taxScopeCombo, gbc);
        gbc.gridx = 2; gbc.gridy = 1; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.cpu")), gbc);
        gbc.gridx = 3; gbc.gridy = 1; gbc.weightx = 0.3;
        panel.add(cpuSpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.evalue")), gbc);
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        panel.add(evalueField, gbc);
        gbc.gridx = 2; gbc.gridy = 2; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.outputPrefix")), gbc);
        gbc.gridx = 3; gbc.gridy = 2; gbc.weightx = 1.0;
        panel.add(outputPrefixField, gbc);

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.keggMode")), gbc);
        gbc.gridx = 1; gbc.gridy = 3; gbc.weightx = 1.0;
        panel.add(keggModeCombo, gbc);
        gbc.gridx = 2; gbc.gridy = 3; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.backendType")), gbc);
        gbc.gridx = 3; gbc.gridy = 3; gbc.weightx = 1.0;
        panel.add(keggTypeCombo, gbc);

        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0;
        panel.add(new JLabel(I18n.t("dialog.autoAnnotation.label.customBackend")), gbc);
        gbc.gridx = 1; gbc.gridy = 4; gbc.gridwidth = 2; gbc.weightx = 1.0;
        panel.add(customKeggField, gbc);
        gbc.gridx = 3; gbc.gridy = 4; gbc.gridwidth = 1; gbc.weightx = 0;
        panel.add(browseCustomKeggButton, gbc);

        return panel;
    }

    private JPanel createStatusPanel() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setBorder(new TitledBorder(I18n.t("dialog.autoAnnotation.section.runStatus")));
        wrapper.add(new JScrollPane(statusArea), BorderLayout.CENTER);
        return wrapper;
    }

    private void setupEvents() {
        cancelButton.addActionListener(e -> dispose());
        browseCustomKeggButton.addActionListener(e -> browseCustomKeggBackend());
        keggModeCombo.addActionListener(e -> updateKeggControls());
        runButton.addActionListener(e -> startRun());
    }

    private void browseCustomKeggBackend() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("dialog.autoAnnotation.filter.keggBackendFiles"), "TBtoolsKeggBackEnd", "txt", "tsv"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            customKeggField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void updateKeggControls() {
        boolean presetMode = isPresetKeggMode();
        keggTypeCombo.setEnabled(presetMode);
        customKeggField.setEnabled(!presetMode);
        browseCustomKeggButton.setEnabled(!presetMode);
    }

    private boolean isPresetKeggMode() {
        return "Preset Backend".equals(String.valueOf(keggModeCombo.getSelectedItem()));
    }

    private void startRun() {
        runButton.setEnabled(false);
        progressBar.setVisible(true);
        progressBar.setIndeterminate(true);
        appendStatus(I18n.t("dialog.autoAnnotation.log.starting"));

        AutoFunctionalAnnotationService.Parameters parameters;
        try {
            parameters = buildParameters();
        } catch (Exception ex) {
            runButton.setEnabled(true);
            progressBar.setVisible(false);
            JOptionPane.showMessageDialog(this, ex.getMessage(), I18n.t("dialog.autoAnnotation.dialogTitle.invalidConfiguration"), JOptionPane.ERROR_MESSAGE);
            return;
        }

        persistSelections(parameters);

        SwingWorker<AutoFunctionalAnnotationService.Result, String> worker =
            new SwingWorker<AutoFunctionalAnnotationService.Result, String>() {
                @Override
                protected AutoFunctionalAnnotationService.Result doInBackground() throws Exception {
                    return AutoFunctionalAnnotationService.run(
                        AutoFunctionalAnnotationDialog.this,
                        species,
                        parameters,
                        message -> publish(message)
                    );
                }

                @Override
                protected void process(java.util.List<String> chunks) {
                    for (String chunk : chunks) {
                        appendStatus(chunk);
                        progressBar.setString(chunk);
                    }
                }

                @Override
                protected void done() {
                    progressBar.setVisible(false);
                    progressBar.setIndeterminate(false);
                    runButton.setEnabled(true);
                    try {
                        AutoFunctionalAnnotationService.Result result = get();
                        StringBuilder summary = new StringBuilder();
                        summary.append(I18n.t("dialog.autoAnnotation.log.completed"));
                        summary.append(I18n.t("dialog.autoAnnotation.log.rawOutputs", "path", result.getRawOutputDir().getAbsolutePath())).append("\n");
                        for (Map.Entry<GeneAnnotationData.AnnotationType, Integer> entry : result.getImportedCounts().entrySet()) {
                            if (entry.getValue() != null && entry.getValue() > 0) {
                                summary.append(entry.getKey().getShortName())
                                    .append(": ")
                                    .append(entry.getValue())
                                    .append("\n");
                            }
                        }
                        appendStatus(summary.toString());
                        annotationsImported = hasImportedCounts(result);
                        JOptionPane.showMessageDialog(AutoFunctionalAnnotationDialog.this,
                            summary.toString(), I18n.t("dialog.autoAnnotation.dialogTitle.complete"), JOptionPane.INFORMATION_MESSAGE);
                        dispose();
                    } catch (Exception ex) {
                        appendStatus(I18n.t("dialog.autoAnnotation.log.failed", "error", ex.getMessage()));
                        JOptionPane.showMessageDialog(AutoFunctionalAnnotationDialog.this,
                            ex.getMessage(), I18n.t("dialog.autoAnnotation.dialogTitle.failed"), JOptionPane.ERROR_MESSAGE);
                    }
                }
            };
        worker.execute();
    }

    /** True when the finished run added annotations, so the caller can open the annotation browser. */
    public boolean hasImportedAnnotations() {
        return annotationsImported;
    }

    private static boolean hasImportedCounts(AutoFunctionalAnnotationService.Result result) {
        if (result == null || result.getImportedCounts() == null) {
            return false;
        }
        for (Integer count : result.getImportedCounts().values()) {
            if (count != null && count > 0) {
                return true;
            }
        }
        return false;
    }

    private AutoFunctionalAnnotationService.Parameters buildParameters() {
        String evalue = evalueField.getText().trim();
        if (evalue.isEmpty()) {
            throw new IllegalArgumentException(I18n.t("dialog.autoAnnotation.message.evalueRequired"));
        }
        Double.parseDouble(evalue);

        String prefix = outputPrefixField.getText().trim();
        if (prefix.isEmpty()) {
            throw new IllegalArgumentException(I18n.t("dialog.autoAnnotation.message.outputPrefixRequired"));
        }

        KeggBackendManager.BackendMode mode = isPresetKeggMode()
            ? KeggBackendManager.BackendMode.PRESET
            : KeggBackendManager.BackendMode.CUSTOM;

        File customBackend = null;
        if (mode == KeggBackendManager.BackendMode.CUSTOM) {
            String path = customKeggField.getText().trim();
            if (path.isEmpty()) {
                throw new IllegalArgumentException(I18n.t("dialog.autoAnnotation.message.customBackendRequired"));
            }
            customBackend = new File(path);
            if (!customBackend.isFile()) {
                throw new IllegalArgumentException(I18n.t("dialog.autoAnnotation.message.customBackendMissing"));
            }
        }

        return new AutoFunctionalAnnotationService.Parameters(
            String.valueOf(taxScopeCombo.getSelectedItem()),
            ((Number) cpuSpinner.getValue()).intValue(),
            evalue,
            prefix,
            mode,
            String.valueOf(keggTypeCombo.getSelectedItem()),
            customBackend
        );
    }

    private void persistSelections(AutoFunctionalAnnotationService.Parameters parameters) {
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
        config.setProperty(SimpleGenomeHubConfig.EGGNOG_TAX_SCOPE, parameters.getTaxScope());
        config.setIntProperty(SimpleGenomeHubConfig.EGGNOG_CPU, parameters.getCpu());
        config.setProperty(SimpleGenomeHubConfig.EGGNOG_EVALUE, parameters.getEvalue());
        config.setProperty(SimpleGenomeHubConfig.EGGNOG_KEGG_BACKEND_MODE, parameters.getKeggBackendMode().name());
        config.setProperty(SimpleGenomeHubConfig.EGGNOG_KEGG_BACKEND_TYPE, parameters.getKeggBackendType());
        if (parameters.getCustomKeggBackendFile() != null) {
            config.setProperty(SimpleGenomeHubConfig.KEGG_CUSTOM_BACKEND_PATH,
                parameters.getCustomKeggBackendFile().getAbsolutePath());
        }
    }

    private String buildDefaultOutputPrefix() {
        String proteinPath = resolveProteinPath();
        if (proteinPath != null && !proteinPath.trim().isEmpty()) {
            String fileName = new File(proteinPath).getName().trim();
            if (!fileName.isEmpty()) {
                String stem = stripFastaExtension(fileName);
                if (!stem.isEmpty()) {
                    return stem + "_eggnog_auto";
                }
            }
        }
        return species.getSpeciesDirectoryName() + "_eggnog_auto";
    }

    private String stripFastaExtension(String fileName) {
        String lower = fileName.toLowerCase();
        String[] extensions = {".fasta", ".fa", ".fas", ".faa", ".fsa", ".fna", ".ffn", ".pep"};
        for (String extension : extensions) {
            if (lower.endsWith(extension) && fileName.length() > extension.length()) {
                return fileName.substring(0, fileName.length() - extension.length());
            }
        }
        int dotIndex = fileName.lastIndexOf('.');
        return dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
    }

    private String resolveProteinPath() {
        File proteinFile = new File(species.getSequenceDir(), species.getSpeciesDirectoryName() + ".proteins.fasta");
        return proteinFile.getAbsolutePath();
    }

    private void appendStatus(String message) {
        statusArea.append(message);
        if (!message.endsWith("\n")) {
            statusArea.append("\n");
        }
        statusArea.setCaretPosition(statusArea.getDocument().getLength());
    }

    private void installPrimaryRunButtonStyleRefresh() {
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                SwingUtilities.invokeLater(() -> applyPrimaryRunButtonStyle());
            }
        });
    }

    private void applyPrimaryRunButtonStyle() {
        runButton.setBackground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON);
        runButton.setForeground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_TEXT);
        runButton.setBorder(BorderFactory.createLineBorder(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_BORDER, 1));
        runButton.setFocusPainted(false);
        runButton.setOpaque(true);
    }

    private void normalizeBottomButtonSizes() {
        int buttonHeight = Math.max(
            Math.max(cancelButton.getPreferredSize().height, runButton.getPreferredSize().height),
            30
        );
        Dimension cancelSize = new Dimension(100, buttonHeight);
        Dimension runSize = new Dimension(176, buttonHeight);

        cancelButton.setPreferredSize(cancelSize);
        cancelButton.setMinimumSize(cancelSize);

        runButton.setPreferredSize(runSize);
        runButton.setMinimumSize(runSize);
    }
}
