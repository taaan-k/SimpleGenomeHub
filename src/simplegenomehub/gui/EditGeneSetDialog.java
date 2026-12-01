package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.GeneSetSupport;
import simplegenomehub.util.fileio.SetNoteSupport;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

final class EditGeneSetDialog extends JDialog {

    private static final Logger logger = Logger.getLogger(EditGeneSetDialog.class.getName());

    private final SpeciesInfo species;
    private final File originalFile;
    private final Runnable onUpdateSuccess;
    private final JTextField geneSetNameField;
    private final JTextArea geneIdsArea;
    private final JButton saveButton;
    private final JButton noteButton;
    private boolean geneSetUpdated;
    private Map<String, SetNoteSupport.Note> pendingNotes = new LinkedHashMap<>();

    EditGeneSetDialog(Window parent, SpeciesInfo species, File geneSetFile, Runnable onUpdateSuccess) {
        super(parent, I18n.t("dialog.editGeneSet.title"), ModalityType.MODELESS);
        this.species = species;
        this.originalFile = geneSetFile;
        this.onUpdateSuccess = onUpdateSuccess;
        this.geneSetNameField = new JTextField();
        this.geneIdsArea = new JTextArea(14, 48);
        this.saveButton = new JButton(I18n.t("common.save"));
        this.noteButton = new JButton(I18n.t("dialog.editGeneSet.button.note"));

        initializeComponents();
        setupLayout();
        setupEventHandlers();
        loadExistingContent();
        pendingNotes = new LinkedHashMap<>(SetNoteSupport.read(geneSetFile));

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(640, 520);
        setMinimumSize(new Dimension(560, 460));
        setLocationRelativeTo(parent);
    }

    private void initializeComponents() {
        geneSetNameField.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_12);
        geneSetNameField.setPreferredSize(SimpleGenomeHubStyle.SIZE_FIELD_260_X_30);

        geneIdsArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        geneIdsArea.setLineWrap(false);
        geneIdsArea.setWrapStyleWord(false);
        geneIdsArea.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(SimpleGenomeHubUi.CARD_BORDER, 1),
            BorderFactory.createEmptyBorder(8, 8, 8, 8)
        ));

        saveButton.setEnabled(false);
        saveButton.setBackground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON);
        saveButton.setForeground(SimpleGenomeHubStyle.DIALOG_PRIMARY_BUTTON_TEXT);
        saveButton.setFocusPainted(false);
        saveButton.setPreferredSize(new Dimension(120, 38));

        noteButton.setEnabled(false);
        noteButton.setBackground(SimpleGenomeHubStyle.DIALOG_SECONDARY_BUTTON);
        noteButton.setForeground(SimpleGenomeHubStyle.DIALOG_SECONDARY_BUTTON_TEXT);
        noteButton.setFocusPainted(false);
        noteButton.setPreferredSize(new Dimension(120, 38));
        noteButton.setToolTipText(I18n.t("dialog.editGeneSet.tip.note"));
    }

    private void setupLayout() {
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        root.setBackground(SimpleGenomeHubUi.DIALOG_BACKGROUND);

        JPanel formPanel = new JPanel(new BorderLayout(0, 10));
        formPanel.setOpaque(false);

        JPanel namePanel = new JPanel(new BorderLayout(0, 6));
        namePanel.setOpaque(false);
        JLabel nameLabel = new JLabel(I18n.t("dialog.editGeneSet.label.name"));
        nameLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        namePanel.add(nameLabel, BorderLayout.NORTH);
        namePanel.add(geneSetNameField, BorderLayout.CENTER);
        formPanel.add(namePanel, BorderLayout.NORTH);

        JPanel geneIdPanel = new JPanel(new BorderLayout(0, 6));
        geneIdPanel.setOpaque(false);
        JLabel geneIdLabel = new JLabel(I18n.t("dialog.editGeneSet.label.geneIds"));
        geneIdLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        geneIdPanel.add(geneIdLabel, BorderLayout.NORTH);
        geneIdPanel.add(new JScrollPane(geneIdsArea), BorderLayout.CENTER);
        formPanel.add(geneIdPanel, BorderLayout.CENTER);

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        actionPanel.setOpaque(false);
        actionPanel.add(noteButton);
        actionPanel.add(saveButton);

        root.add(formPanel, BorderLayout.CENTER);
        root.add(actionPanel, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private void setupEventHandlers() {
        DocumentListener updateListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateSaveButtonState();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateSaveButtonState();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateSaveButtonState();
            }
        };

        geneSetNameField.getDocument().addDocumentListener(updateListener);
        geneIdsArea.getDocument().addDocumentListener(updateListener);
        saveButton.addActionListener(e -> saveGeneSet());
        noteButton.addActionListener(e -> editNotes());
    }

    private void loadExistingContent() {
        if (originalFile == null) {
            return;
        }

        String fileName = originalFile.getName();
        geneSetNameField.setText(GeneSetFileSupport.extractDisplayName(fileName));

        try {
            // IDs only: coordinates are re-resolved on save, so the editor stays clean
            geneIdsArea.setText(GeneSetFileSupport.formatGeneIds(
                GeneSetFileSupport.parseGeneIds(GeneSetFileSupport.readGeneSetContent(originalFile))));
            geneIdsArea.setCaretPosition(0);
        } catch (Exception ex) {
            logger.warning("Failed to read gene set file: " + ex.getMessage());
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.editGeneSet.message.loadFailed", "error", ex.getMessage()),
                I18n.t("dialog.editGeneSet.dialogTitle.loadFailed"),
                JOptionPane.ERROR_MESSAGE);
        }

        updateSaveButtonState();
    }

    private void updateSaveButtonState() {
        boolean hasName = !geneSetNameField.getText().trim().isEmpty();
        boolean hasGeneIds = !geneIdsArea.getText().trim().isEmpty();
        saveButton.setEnabled(hasName && hasGeneIds);
        noteButton.setEnabled(hasGeneIds);
    }

    /** Opens the note editor for the ids currently typed; no id is validated here. */
    private void editNotes() {
        List<String> geneIds = GeneSetFileSupport.parseGeneIds(geneIdsArea.getText());
        if (geneIds.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.editGeneSet.message.noIds"),
                I18n.t("dialog.editGeneSet.dialogTitle.noIds"),
                JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        String geneSetName = geneSetNameField.getText().trim();
        Map<String, SetNoteSupport.Note> editedNotes = SetNoteUiSupport.editNotes(
            this,
            I18n.t("dialog.editGeneSet.notesTitle", "name",
                geneSetName.isEmpty()
                    ? I18n.t("dialog.editGeneSet.name.defaultGeneSet")
                    : geneSetName),
            geneIds,
            pendingNotes
        );
        if (editedNotes != null) {
            pendingNotes = editedNotes;
        }
    }

    private void saveGeneSet() {
        String geneSetName = geneSetNameField.getText().trim();
        List<String> geneIds = GeneSetFileSupport.parseGeneIds(geneIdsArea.getText());

        if (geneSetName.isEmpty() || geneIds.isEmpty()) {
            return;
        }

        if (GeneSetFileSupport.containsInvalidFileNameChars(geneSetName)) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.editGeneSet.message.invalidName"),
                I18n.t("dialog.editGeneSet.dialogTitle.invalidName"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        File geneSetDir = species.getGeneSetDir();
        if (geneSetDir == null || !geneSetDir.exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.editGeneSet.message.directoryUnavailable"),
                I18n.t("dialog.editGeneSet.dialogTitle.directoryError"),
                JOptionPane.ERROR_MESSAGE);
            return;
        }

        File targetFile = new File(geneSetDir,
            GeneSetFileSupport.buildStandardFileName(geneSetName, GeneSetFileSupport.SetKind.GENE));
        if (!targetFile.equals(originalFile) && targetFile.exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.editGeneSet.message.nameConflict"),
                I18n.t("dialog.editGeneSet.dialogTitle.nameConflict"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        setControlsEnabled(false);

        SwingWorker<GeneSetGeneIdValidationSupport.ValidationResult, Void> worker =
            new SwingWorker<GeneSetGeneIdValidationSupport.ValidationResult, Void>() {
            @Override
            protected GeneSetGeneIdValidationSupport.ValidationResult doInBackground() throws Exception {
                return GeneSetGeneIdValidationSupport.validateGeneIds(species, geneIds);
            }

            @Override
            protected void done() {
                if (!EditGeneSetDialog.this.isDisplayable()) {
                    return;
                }

                try {
                    GeneSetGeneIdValidationSupport.ValidationResult validationResult = get();
                    if (validationResult.hasIssues()) {
                        GeneSetGeneIdValidationSupport.showValidationResult(
                            EditGeneSetDialog.this, validationResult);
                    }

                    if (!validationResult.getMissingGeneIds().isEmpty()) {
                        return;
                    }

                    GeneSetFileSupport.writeGeneSetEntries(targetFile, validationResult.getResolvedEntries());
                    if (!targetFile.equals(originalFile) && originalFile.exists() && !originalFile.delete()) {
                        throw new IllegalStateException(
                            I18n.t("dialog.editGeneSet.message.removeOriginalFailed"));
                    }

                    List<String> savedIds = new ArrayList<>();
                    for (GeneSetSupport.Entry entry : validationResult.getResolvedEntries()) {
                        savedIds.add(entry.getId());
                    }
                    SetNoteUiSupport.writeNotes(targetFile, savedIds, SetNoteUiSupport.alignToSavedIds(
                        geneIds, validationResult.getResolvedIdsByInputId(), pendingNotes, savedIds));
                    if (!targetFile.equals(originalFile)) {
                        SetNoteSupport.delete(originalFile);
                    }

                    geneSetUpdated = true;
                    JOptionPane.showMessageDialog(EditGeneSetDialog.this,
                        I18n.t("dialog.editGeneSet.message.updated", "file", targetFile.getName()),
                        I18n.t("dialog.editGeneSet.dialogTitle.saveComplete"),
                        JOptionPane.INFORMATION_MESSAGE);
                    dispose();
                    if (onUpdateSuccess != null) {
                        onUpdateSuccess.run();
                    }
                } catch (Exception ex) {
                    logger.warning("Failed to update gene set: " + ex.getMessage());
                    JOptionPane.showMessageDialog(EditGeneSetDialog.this,
                        I18n.t("dialog.editGeneSet.message.updateFailed", "error", ex.getMessage()),
                        I18n.t("dialog.editGeneSet.dialogTitle.saveFailed"),
                        JOptionPane.ERROR_MESSAGE);
                } finally {
                    setControlsEnabled(true);
                }
            }
        };

        worker.execute();
    }

    private void setControlsEnabled(boolean enabled) {
        geneSetNameField.setEnabled(enabled);
        geneIdsArea.setEnabled(enabled);
        saveButton.setEnabled(enabled
            && !geneSetNameField.getText().trim().isEmpty()
            && !geneIdsArea.getText().trim().isEmpty());
        noteButton.setEnabled(enabled && !geneIdsArea.getText().trim().isEmpty());
    }

    boolean isGeneSetUpdated() {
        return geneSetUpdated;
    }
}
