package simplegenomehub.gui;

import simplegenomehub.util.SpeciesDataEvents;

import simplegenomehub.i18n.I18n;
import simplegenomehub.model.PopulationVcfMetadata;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.PopulationImportGuard;
import simplegenomehub.util.fileio.VcfImportService;
import simplegenomehub.util.fileio.VcfImportService.ImportResult;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Genome-bound VCF import dialog. Recognizes the file header, compares declared chromosomes
 * with the reference genome and stores the file plus its statistics in the data unit's
 * {@code Population/VCF} directory. Population calculations are deliberately not included.
 */
public class VcfImportDialog extends JDialog {
    private static final Logger LOGGER = Logger.getLogger(VcfImportDialog.class.getName());

    private final SpeciesInfo targetSpecies;
    private final File vcfDirectory;
    private final Runnable onImported;
    private final VcfFileDropPanel fileDropPanel;
    private final JButton importButton = new JButton(I18n.t("common.import"));
    private final JButton cancelButton = new JButton(I18n.t("common.cancel"));
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final AtomicBoolean cancelRequested = new AtomicBoolean();
    private boolean importing;
    private boolean closeAfterCancellation;
    /** File written by the last successful import; used by the caller to open the workspace. */
    private File importedFile;

    public VcfImportDialog(Window owner, SpeciesInfo species, Runnable onImported) {
        // Modeless on purpose: the main window stays usable while this dialog is open. Operations
        // that would move, delete or re-root the bound genome are refused by PopulationImportGuard.
        super(owner, I18n.t("dialog.vcfImport.title"), ModalityType.MODELESS);
        if (species == null || species.getPopulationVcfDir() == null) {
            throw new IllegalArgumentException(I18n.t("dialog.vcfImport.message.genomeRequired"));
        }
        this.targetSpecies = species;
        this.vcfDirectory = species.getPopulationVcfDir();
        this.onImported = onImported;
        this.fileDropPanel = new VcfFileDropPanel(species,
            I18n.t("dialog.vcfImport.section.vcfFile"),
            I18n.t("dialog.vcfImport.placeholder.dropFile"),
            I18n.t("dialog.vcfImport.message.recognizedHint"));
        setupLayout();
        setupEventHandlers();
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(520, 420));
        setSize(640, 500);
        setLocationRelativeTo(owner);
    }

    private void setupLayout() {
        JPanel content = new JPanel(new BorderLayout(10, 12));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(content);

        JPanel genomePanel = new JPanel(new BorderLayout());
        genomePanel.setBorder(BorderFactory.createTitledBorder(I18n.t("dialog.vcfImport.section.selectedGenome")));
        JTextField genomeField = new JTextField(I18n.t("dialog.vcfImport.label.genomeName",
            "name", targetSpecies.getSpeciesName(), "version", targetSpecies.getVersion()));
        genomeField.setEditable(false);
        genomeField.setToolTipText(targetSpecies.getSpeciesDir().getAbsolutePath());
        genomePanel.add(genomeField);
        content.add(genomePanel, BorderLayout.NORTH);

        content.add(fileDropPanel, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(0, 8));
        JLabel storageLabel = new JLabel(I18n.t("dialog.vcfImport.label.storage"));
        storageLabel.setToolTipText(vcfDirectory.getAbsolutePath());
        footer.add(storageLabel, BorderLayout.NORTH);
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);
        footer.add(progressBar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        importButton.setEnabled(false);
        buttons.add(cancelButton);
        buttons.add(importButton);
        footer.add(buttons, BorderLayout.SOUTH);
        content.add(footer, BorderLayout.SOUTH);
    }

    private void setupEventHandlers() {
        importButton.addActionListener(e -> performImport());
        cancelButton.addActionListener(e -> dispose());
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { dispose(); }
        });
        fileDropPanel.setChangeListener(() -> {
            if (!importing) {
                importButton.setEnabled(fileDropPanel.hasUsableFile());
            }
        });
    }

    private void performImport() {
        if (importing || !fileDropPanel.hasUsableFile()) return;
        final VcfFileDropPanel.Recognized recognized = fileDropPanel.getRecognized();

        // Re-resolve the destination: the genome may have been renamed while this dialog was open.
        final File destinationDirectory = targetSpecies.getPopulationVcfDir();
        final File speciesDirectory = targetSpecies.getSpeciesDir();
        if (destinationDirectory == null || !destinationDirectory.isDirectory()
                || speciesDirectory == null || !speciesDirectory.isDirectory()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.vcfImport.genomeUnavailable.message"),
                I18n.t("dialog.vcfImport.genomeUnavailable.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!PopulationImportGuard.tryBegin(speciesDirectory, "vcfImport")) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.vcfImport.importBusy.message",
                    "reason", PopulationImportGuard.describeBusyFor(speciesDirectory)),
                I18n.t("dialog.vcfImport.importBusy.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        importing = true;
        cancelRequested.set(false);
        fileDropPanel.setInteractionEnabled(false);
        importButton.setEnabled(false);
        progressBar.setValue(0);
        progressBar.setString(I18n.t("dialog.vcfImport.message.startingImport"));
        progressBar.setVisible(true);

        SwingWorker<ImportResult, String> worker = new SwingWorker<ImportResult, String>() {
            @Override protected ImportResult doInBackground() throws Exception {
                try {
                    return VcfImportService.importFile(recognized.getInfo(), destinationDirectory,
                        recognized.getReference(),
                        (percent, phase) -> {
                            setProgress(percent);
                            publish(phase);
                        }, cancelRequested::get);
                } finally {
                    // Released as soon as the worker stops, even if the dialog is gone.
                    PopulationImportGuard.end(speciesDirectory);
                }
            }

            @Override protected void process(List<String> phases) {
                if (!phases.isEmpty() && !cancelRequested.get()) {
                    progressBar.setString(I18n.t("dialog.vcfImport.progress.phase",
                        "phase", phases.get(phases.size() - 1), "percent", progressBar.getValue()));
                }
            }

            @Override protected void done() {
                importing = false;
                try {
                    ImportResult imported = get();
                    importedFile = imported.getVcfFile();
                    SpeciesDataEvents.fireChanged();
                    if (onImported != null) {
                        try {
                            onImported.run();
                        } catch (RuntimeException ex) {
                            LOGGER.log(Level.WARNING, "VCF imported, but genome display refresh failed", ex);
                        }
                    }
                    JOptionPane.showMessageDialog(VcfImportDialog.this,
                        buildCompletionMessage(imported),
                        I18n.t("dialog.vcfImport.importComplete.title"), JOptionPane.INFORMATION_MESSAGE);
                    dispose();
                } catch (Exception ex) {
                    Throwable cause = errorCause(ex);
                    if (!(cause instanceof InterruptedIOException)) {
                        LOGGER.log(Level.WARNING, "VCF import failed", cause);
                        JOptionPane.showMessageDialog(VcfImportDialog.this,
                            I18n.t("dialog.vcfImport.importFailed.message", "error", cause.getMessage()),
                            I18n.t("dialog.vcfImport.importFailed.title"), JOptionPane.ERROR_MESSAGE);
                    }
                    if (closeAfterCancellation) {
                        dispose();
                    } else {
                        fileDropPanel.setInteractionEnabled(true);
                        fileDropPanel.setStatusMessage(I18n.t("dialog.vcfImport.message.cancelledOrFailed"));
                        cancelButton.setEnabled(true);
                        progressBar.setVisible(false);
                        importButton.setEnabled(fileDropPanel.hasUsableFile());
                    }
                }
            }
        };
        worker.addPropertyChangeListener(event -> {
            if ("progress".equals(event.getPropertyName())) {
                progressBar.setValue((Integer) event.getNewValue());
            }
        });
        worker.execute();
    }

    private String buildCompletionMessage(ImportResult imported) {
        PopulationVcfMetadata metadata = imported.getMetadata();
        String multiallelicText = metadata.multiallelicCount > 0
            ? I18n.t("dialog.vcfImport.complete.multiallelic", "count", metadata.multiallelicCount)
            : "";
        String warningsText = "";
        if (!metadata.warnings.isEmpty()) {
            StringBuilder warnings = new StringBuilder(I18n.t("dialog.vcfImport.complete.warningsHeader"));
            for (String warning : metadata.warnings) {
                warnings.append(I18n.t("dialog.vcfImport.complete.warningItem", "warning", warning));
            }
            warningsText = warnings.toString();
        }
        return I18n.t("dialog.vcfImport.complete.message",
            "path", imported.getVcfFile().getAbsolutePath(),
            "samples", metadata.sampleCount,
            "records", metadata.totalRecords,
            "snps", metadata.snpCount,
            "indels", metadata.indelCount,
            "multiallelic", multiallelicText,
            "status", metadata.checkStatus,
            "matched", metadata.matchedChromosomeCount,
            "total", metadata.chromosomes.size(),
            "warnings", warningsText);
    }

    private static Throwable errorCause(Exception exception) {
        return exception instanceof ExecutionException && exception.getCause() != null
            ? exception.getCause() : exception;
    }

    /**
     * File written by the last successful import, or null when nothing was imported. The caller
     * uses it after the dialog closes to open the population workspace on the new dataset.
     */
    public File getImportedFile() {
        return importedFile;
    }

    @Override public void dispose() {
        if (importing) {
            closeAfterCancellation = true;
            cancelRequested.set(true);
            cancelButton.setEnabled(false);
            progressBar.setString(I18n.t("dialog.vcfImport.message.cancellingImport"));
            return; // Wait for the worker to close streams and remove the staged files.
        }
        fileDropPanel.disposePanel();
        super.dispose();
    }
}
