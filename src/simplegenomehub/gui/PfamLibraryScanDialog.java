package simplegenomehub.gui;

import simplegenomehub.genefamily.pfam.PfamLibraryManager;
import simplegenomehub.genefamily.pfam.PfamLibraryScanner;
import simplegenomehub.i18n.I18n;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Finds which Pfam family the current seed sequences belong to by scanning a whole profile
 * library.
 *
 * <p>The library is a one-off download of a few hundred megabytes that lives under the
 * application home and is reused afterwards; the dialog says whether it is already there and
 * offers the download when it is not. The scan itself reads the library once, so it takes a
 * minute or two, hence the progress bar and the cancel button.</p>
 */
public class PfamLibraryScanDialog extends JDialog {

    private static final Logger logger = Logger.getLogger(PfamLibraryScanDialog.class.getName());
    private static final String[] COLUMNS = {"Pfam", "Name", "Best E", "Sequences", "Domains"};

    private final File queryFasta;

    private JLabel libraryPathLabel;
    private JLabel libraryDetailLabel;
    private JButton downloadButton;
    private JButton chooseButton;
    private JButton scanButton;
    private JButton useButton;
    private JButton closeButton;
    private DefaultTableModel resultModel;
    private JTable resultTable;
    private JLabel statusLabel;
    private JProgressBar progressBar;
    private JTextArea logArea;

    private File libraryFile;
    private String selectedAccession;
    private SwingWorker<?, ?> activeWorker;
    private final AtomicBoolean downloadCancelled = new AtomicBoolean();
    private PfamLibraryScanner.Control scanControl;
    private boolean running;

    public PfamLibraryScanDialog(Window parent, File queryFasta) {
        super(parent, I18n.t("dialog.pfamScan.title"), ModalityType.APPLICATION_MODAL);
        this.queryFasta = queryFasta;
        initializeComponents();
        setupLayout();
        setupEvents();
        refreshLibraryState();
        setSize(760, 520);
        setMinimumSize(new Dimension(660, 440));
        setLocationRelativeTo(parent);
    }

    /** The accession the user accepted, or {@code null} when the dialog was closed. */
    public String getSelectedAccession() {
        return selectedAccession;
    }

    // ------------------------------------------------------------ construction

    private void initializeComponents() {
        libraryPathLabel = new JLabel(" ");
        libraryPathLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        libraryDetailLabel = new JLabel(" ");
        libraryDetailLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);

        downloadButton = new JButton(I18n.t("dialog.pfamScan.button.download"));
        downloadButton.setToolTipText(I18n.t("dialog.pfamScan.tip.download",
            "size", PfamLibraryManager.describeDownloadSize()));
        chooseButton = new JButton(I18n.t("dialog.pfamScan.button.choose"));

        resultModel = new DefaultTableModel(COLUMNS, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        resultTable = new JTable(resultModel);
        resultTable.setRowHeight(22);
        resultTable.setFillsViewportHeight(true);
        resultTable.getColumnModel().getColumn(0).setPreferredWidth(100);
        resultTable.getColumnModel().getColumn(1).setPreferredWidth(260);
        resultTable.getColumnModel().getColumn(2).setPreferredWidth(110);
        resultTable.getColumnModel().getColumn(3).setPreferredWidth(90);
        resultTable.getColumnModel().getColumn(4).setPreferredWidth(80);

        logArea = new JTextArea(5, 60);
        logArea.setEditable(false);
        logArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);

        statusLabel = new JLabel(I18n.t("dialog.pfamScan.status.ready"));
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);

        scanButton = new JButton(I18n.t("dialog.pfamScan.button.scan"));
        scanButton.setToolTipText(I18n.t("dialog.pfamScan.tip.scan"));
        useButton = new JButton(I18n.t("dialog.pfamScan.button.use"));
        useButton.setEnabled(false);
        closeButton = new JButton(I18n.t("common.close"));
    }

    private void setupLayout() {
        setLayout(new BorderLayout(10, 8));
        JPanel root = new JPanel(new BorderLayout(10, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 8, 10));

        JPanel library = new JPanel(new BorderLayout(6, 4));
        library.setBorder(new TitledBorder(I18n.t("dialog.pfamScan.section.library")));
        JPanel libraryText = new JPanel(new GridLayout(2, 1, 0, 2));
        libraryText.add(libraryPathLabel);
        libraryText.add(libraryDetailLabel);
        library.add(libraryText, BorderLayout.CENTER);
        JPanel libraryButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        libraryButtons.add(downloadButton);
        libraryButtons.add(chooseButton);
        library.add(libraryButtons, BorderLayout.SOUTH);

        JPanel results = new JPanel(new BorderLayout(4, 4));
        results.setBorder(new TitledBorder(I18n.t("dialog.pfamScan.section.candidates")));
        results.add(new JScrollPane(resultTable), BorderLayout.CENTER);
        JLabel hint = new JLabel(I18n.t("dialog.pfamScan.hint.useFamily"));
        hint.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
        results.add(hint, BorderLayout.SOUTH);

        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.add(library, BorderLayout.NORTH);
        center.add(results, BorderLayout.CENTER);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(I18n.t("dialog.pfamScan.tab.candidates"), center);
        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);
        tabs.addTab(I18n.t("dialog.pfamScan.tab.log"), logPanel);

        JPanel statusRow = new JPanel(new BorderLayout(8, 0));
        statusRow.add(statusLabel, BorderLayout.WEST);
        statusRow.add(progressBar, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(scanButton);
        buttons.add(useButton);
        buttons.add(closeButton);

        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.add(statusRow, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);

        root.add(tabs, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        add(root, BorderLayout.CENTER);
    }

    private void setupEvents() {
        downloadButton.addActionListener(e -> downloadLibrary());
        chooseButton.addActionListener(e -> chooseLibrary());
        scanButton.addActionListener(e -> scanLibrary());
        useButton.addActionListener(e -> acceptSelection());
        closeButton.addActionListener(e -> dispose());
        resultTable.getSelectionModel().addListSelectionListener(e -> updateControlState());
        resultTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2 && resultTable.getSelectedRow() >= 0) {
                    acceptSelection();
                }
            }
        });
        getRootPane().setDefaultButton(useButton);
    }

    // ------------------------------------------------------------------ state

    private void refreshLibraryState() {
        PfamLibraryManager.Resolution resolution = PfamLibraryManager.resolve(libraryFile);
        libraryFile = resolution.exists() ? resolution.getFile() : null;
        if (resolution.exists()) {
            libraryPathLabel.setText(resolution.getFile().getAbsolutePath());
            String meta = PfamLibraryManager.readMetaSummary();
            libraryDetailLabel.setText(meta.isEmpty()
                ? I18n.t("dialog.pfamScan.status.libraryFound")
                : I18n.t("dialog.pfamScan.status.libraryFoundWithMeta", "meta", meta));
        } else {
            libraryPathLabel.setText(I18n.t("dialog.pfamScan.status.notDownloaded",
                "path", PfamLibraryManager.getDefaultLibraryFile().getAbsolutePath()));
            libraryDetailLabel.setText(resolution.getMessage());
        }
        downloadButton.setText(resolution.exists()
            ? I18n.t("dialog.pfamScan.button.downloadAgain")
            : I18n.t("dialog.pfamScan.button.download"));
        updateControlState();
    }

    private void updateControlState() {
        boolean hasLibrary = libraryFile != null && PfamLibraryManager.isUsableLibrary(libraryFile);
        scanButton.setEnabled(!running && hasLibrary);
        downloadButton.setEnabled(!running);
        chooseButton.setEnabled(!running);
        closeButton.setEnabled(!running);
        useButton.setEnabled(!running && resultTable.getSelectedRow() >= 0);
    }

    private void setRunning(boolean value) {
        running = value;
        progressBar.setVisible(value);
        progressBar.setIndeterminate(false);
        progressBar.setString("");
        if (value) {
            statusLabel.setText(I18n.t("dialog.pfamScan.status.working"));
        }
        updateControlState();
        if (!value) {
            activeWorker = null;
        }
    }

    private void appendLog(String message) {
        if (message == null || message.trim().isEmpty()) {
            return;
        }
        logArea.append(message.trim());
        logArea.append("\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    // --------------------------------------------------------------- actions

    private void chooseLibrary() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(I18n.t("dialog.pfamScan.chooser.chooseHmm"));
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("dialog.pfamScan.filter.hmmerLibrary"), "hmm"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File picked = chooser.getSelectedFile();
        if (!PfamLibraryManager.isUsableLibrary(picked)) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.pfamScan.message.notALibrary",
                    "path", picked.getAbsolutePath()),
                I18n.t("dialog.pfamScan.notALibrary.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        PfamLibraryManager.remember(picked);
        libraryFile = picked;
        refreshLibraryState();
        appendLog(I18n.t("dialog.pfamScan.log.using", "path", picked.getAbsolutePath()));
    }

    private void downloadLibrary() {
        if (running) {
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this,
            I18n.t("dialog.pfamScan.message.confirmDownload",
                "url", PfamLibraryManager.DOWNLOAD_URL,
                "size", PfamLibraryManager.describeDownloadSize(),
                "dir", PfamLibraryManager.getDefaultDirectory().getAbsolutePath()),
            I18n.t("dialog.pfamScan.confirmDownload.title"),
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        downloadCancelled.set(false);
        SwingWorker<File, String> worker = new SwingWorker<File, String>() {
            @Override
            protected File doInBackground() throws Exception {
                return PfamLibraryManager.download(new PfamLibraryManager.Progress() {
                    @Override
                    public void message(String text) {
                        publish(text);
                    }

                    @Override
                    public void bytes(long downloaded, long total) {
                        int percent = total > 0 ? (int) Math.min(100L, downloaded * 100L / total) : -1;
                        SwingUtilities.invokeLater(() -> {
                            if (percent >= 0) {
                                progressBar.setIndeterminate(false);
                                progressBar.setValue(percent);
                                progressBar.setString(I18n.t(
                                    "dialog.pfamScan.progress.downloadedOfTotal",
                                    "downloaded", Math.round(downloaded / (1024.0 * 1024.0)),
                                    "total", Math.round(total / (1024.0 * 1024.0))));
                            } else {
                                progressBar.setIndeterminate(true);
                                progressBar.setString(I18n.t(
                                    "dialog.pfamScan.progress.mb",
                                    "downloaded", Math.round(downloaded / (1024.0 * 1024.0))));
                            }
                        });
                    }
                }, downloadCancelled::get);
            }

            @Override
            protected void process(List<String> chunks) {
                for (String message : chunks) {
                    appendLog(message);
                    statusLabel.setText(message);
                }
            }

            @Override
            protected void done() {
                try {
                    File downloaded = get();
                    libraryFile = downloaded;
                    refreshLibraryState();
                    statusLabel.setText(I18n.t("dialog.pfamScan.status.libraryReady"));
                    appendLog(I18n.t("dialog.pfamScan.log.libraryReady",
                        "path", downloaded.getAbsolutePath()));
                } catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException
                        && ex.getCause() != null ? ex.getCause() : ex;
                    String message = cause == null ? "" : String.valueOf(cause.getMessage());
                    if (message.toLowerCase().contains("cancel")) {
                        statusLabel.setText(I18n.t("dialog.pfamScan.status.downloadCancelled"));
                        appendLog(I18n.t("dialog.pfamScan.status.downloadCancelled"));
                    } else {
                        statusLabel.setText(I18n.t("dialog.pfamScan.status.downloadFailed"));
                        reportFailure(I18n.t("dialog.pfamScan.message.downloadFailed"), ex);
                    }
                } finally {
                    setRunning(false);
                }
            }
        };
        activeWorker = worker;
        setRunning(true);
        progressBar.setIndeterminate(true);
        progressBar.setString(I18n.t("dialog.pfamScan.progress.starting"));
        worker.execute();
    }

    private void scanLibrary() {
        if (running || libraryFile == null) {
            return;
        }
        if (queryFasta == null || !queryFasta.isFile()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.pfamScan.message.nothingToScan"),
                I18n.t("dialog.pfamScan.nothingToScan.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        resultModel.setRowCount(0);
        scanControl = new PfamLibraryScanner.Control();
        final int threads = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        SwingWorker<List<PfamLibraryScanner.FamilyHit>, String> worker =
            new SwingWorker<List<PfamLibraryScanner.FamilyHit>, String>() {
                @Override
                protected List<PfamLibraryScanner.FamilyHit> doInBackground() throws Exception {
                    File work = new File(System.getProperty("java.io.tmpdir", "."),
                        "SimpleGenomeHub-pfam-scan-" + System.currentTimeMillis());
                    work.mkdirs();
                    try {
                        return PfamLibraryScanner.scan(libraryFile, queryFasta, work, threads,
                            this::publish, scanControl);
                    } finally {
                        simplegenomehub.genefamily.GeneFamilyStorage.deleteRecursively(work);
                    }
                }

                @Override
                protected void process(List<String> chunks) {
                    for (String message : chunks) {
                        appendLog(message);
                        statusLabel.setText(message);
                    }
                }

                @Override
                protected void done() {
                    try {
                        List<PfamLibraryScanner.FamilyHit> families = get();
                        fillTable(families);
                        statusLabel.setText(families.isEmpty()
                            ? I18n.t("dialog.pfamScan.status.noFamily")
                            : I18n.t("dialog.pfamScan.status.candidateFamilies",
                                "count", families.size()));
                    } catch (java.util.concurrent.CancellationException ex) {
                        statusLabel.setText(I18n.t("dialog.pfamScan.status.cancelled"));
                    } catch (Exception ex) {
                        statusLabel.setText(I18n.t("dialog.pfamScan.status.scanFailed"));
                        reportFailure(I18n.t("dialog.pfamScan.message.scanFailed"), ex);
                    } finally {
                        setRunning(false);
                    }
                }
            };
        activeWorker = worker;
        setRunning(true);
        progressBar.setIndeterminate(true);
        progressBar.setString(I18n.t("dialog.pfamScan.progress.scanning"));
        worker.execute();
    }

    private void fillTable(List<PfamLibraryScanner.FamilyHit> families) {
        resultModel.setRowCount(0);
        for (PfamLibraryScanner.FamilyHit hit : families) {
            resultModel.addRow(new Object[]{
                hit.getAccession(),
                hit.getName(),
                hit.getEvalueLabel(),
                String.valueOf(hit.getSequenceCount()),
                String.valueOf(hit.getDomainCount())
            });
        }
        if (resultModel.getRowCount() > 0) {
            resultTable.setRowSelectionInterval(0, 0);
        }
        updateControlState();
    }

    private void acceptSelection() {
        int row = resultTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        selectedAccession = String.valueOf(resultModel.getValueAt(row, 0));
        dispose();
    }

    private void reportFailure(String title, Throwable error) {
        Throwable cause = error instanceof java.util.concurrent.ExecutionException
            && error.getCause() != null ? error.getCause() : error;
        String message = cause == null
            ? I18n.t("dialog.pfamScan.message.unknownError") : cause.getMessage();
        logger.log(Level.SEVERE, title, cause);
        appendLog(I18n.t("dialog.pfamScan.log.error", "error", message));
        JOptionPane.showMessageDialog(this, title + ":\n" + message,
            I18n.t("dialog.pfamScan.messageBox.title"), JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void dispose() {
        if (activeWorker != null && !activeWorker.isDone()) {
            downloadCancelled.set(true);
            if (scanControl != null) {
                scanControl.cancel();
            }
            activeWorker.cancel(true);
        }
        super.dispose();
    }
}
