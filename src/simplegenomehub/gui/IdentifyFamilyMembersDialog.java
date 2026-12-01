package simplegenomehub.gui;

import simplegenomehub.genefamily.GeneFamilyStorage;
import simplegenomehub.genefamily.SpeciesProteome;
import simplegenomehub.genefamily.identify.FamilyIdentificationService;
import simplegenomehub.genefamily.model.FamilyCandidate;
import simplegenomehub.genefamily.model.FamilySeed;
import simplegenomehub.genefamily.model.IdentificationRequest;
import simplegenomehub.genefamily.model.IdentificationResult;
import simplegenomehub.genefamily.pfam.PfamLibraryManager;
import simplegenomehub.genefamily.pfam.PfamLibraryScanner;
import simplegenomehub.genefamily.seed.PfamSeedFetcher;
import simplegenomehub.genefamily.seed.SeedResolver;
import simplegenomehub.genomebrowser.GenomeBrowserFrame;
import simplegenomehub.i18n.I18n;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.model.SpeciesManager;
import simplegenomehub.util.fileio.GeneSetSupport;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Identifies the members of one gene family.
 *
 * <p>Two queries are collected, one per block:</p>
 *
 * <pre>
 * seed sequences  ->  BLASTP  -+
 *                              +--> merge --> candidate members
 * family HMM      ->  HMMER   -+
 * </pre>
 *
 * <p>Seed sequences are either pasted FASTA text or gene identifiers resolved against a genome;
 * the model is either a Pfam accession or a local {@code .hmm}. Either side may be omitted, but
 * at least one has to be present. Thresholds live in collapsed sections because the defaults work
 * for most families, and the right hand side is reserved for the result.</p>
 */
public class IdentifyFamilyMembersDialog extends JDialog {

    private static final Logger logger = Logger.getLogger(IdentifyFamilyMembersDialog.class.getName());

    private final SpeciesInfo species;
    private final SpeciesManager speciesManager;

    // Seed tab 1: pasted FASTA
    private JTextArea fastaTextArea;
    private JLabel fastaStatusLabel;

    // Seed tab 2: gene identifiers
    private JComboBox<SpeciesInfo> idGenomeCombo;
    private JTextArea geneIdArea;
    private JComboBox<File> geneSetCombo;
    private JButton loadGeneSetButton;
    private JLabel geneIdStatusLabel;

    // Model tabs
    private JCheckBox hmmEnabledCheck;
    private JTextField pfamAccessionField;
    private JButton fetchButton;
    private JButton findPfamButton;
    private JLabel pfamStatusLabel;
    /**
     * True once the label holds a fetched Pfam description. Kept as state instead of testing the
     * text for the check mark, so translating the label cannot break the fetch logic.
     */
    private boolean pfamFetched;
    private JTextField localHmmField;
    private JLabel localHmmStatusLabel;

    // Advanced sections
    private CollapsibleSectionPanel blastAdvancedSection;
    private CollapsibleSectionPanel hmmAdvancedSection;
    private CollapsibleSectionPanel runOptionsSection;
    private JSpinner threadSpinner;
    private JComboBox<SpeciesProteome.ProteinSet> proteinSetCombo;
    private JRadioButton modelCutoffRadio;
    private JRadioButton evalueCutoffRadio;
    private JTextField hmmEvalueField;
    private JTextField domainCoverageField;
    private JCheckBox completeDomainCheck;
    private JTextField blastIdentityField;
    private JTextField blastCoverageField;
    private JTextField blastEvalueField;
    private JSpinner blastMaxTargetsSpinner;
    private JComboBox<String> mergeCombo;

    // Results
    private MemberTableModel memberTableModel;
    private JTable memberTable;
    private JTextArea logArea;
    private JLabel summaryLabel;
    private JLabel statusLabel;
    private JProgressBar progressBar;

    /** Width of the square action column: fixed, so the button stays a square button. */
    private static final int ACTION_COLUMN_WIDTH = 30;

    // Actions
    private JButton startButton;
    private JButton cancelButton;
    private JButton saveGeneSetButton;
    private JTextField geneSetNameField;
    private String lastAutoGeneSetName = "";

    // State
    private IdentificationResult lastResult;
    /** Family picked by a library scan during the run, shown afterwards in the Pfam field. */
    private volatile String discoveredAccession;
    private FamilyIdentificationService.Control control;
    private transient SwingWorker<?, String> activeWorker;
    private JScrollPane inputScroll;
    private JSplitPane inputSplit;
    /** Temporary working directory of this dialog; removed when the dialog closes. */
    private File workspace;
    private JTabbedPane seedTabs;
    private JTabbedPane modelTabs;
    private boolean running;

    public IdentifyFamilyMembersDialog(Window parent, SpeciesInfo species, SpeciesManager speciesManager) {
        super(parent, I18n.t("dialog.familyIdentify.windowTitle")
            + (species == null ? "" : " - " + species.getSpeciesName()), ModalityType.MODELESS);
        this.species = species;
        this.speciesManager = speciesManager;
        initializeComponents();
        setupLayout();
        setupEvents();
        applyKnownStyle();
        pack();
        Dimension packed = getSize();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment()
            .getMaximumWindowBounds();
        int width = Math.max(1000, Math.min(packed.width, Math.max(760, screen.width - 60)));
        int height = Math.max(600, Math.min(packed.height, Math.max(520, screen.height - 60)));
        setSize(width, height);
        setMinimumSize(new Dimension(Math.min(880, width), Math.min(540, height)));
        setLocationRelativeTo(parent);
        refreshSeedState();
        // Applies the initial state of the HMM block: off, therefore greyed out.
        onHmmToggled();
    }

    // ------------------------------------------------------------ construction

    private void initializeComponents() {
        fastaTextArea = new JTextArea(6, 24);
        fastaTextArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);
        fastaTextArea.setLineWrap(false);
        fastaTextArea.setToolTipText(I18n.t("dialog.familyIdentify.tip.fastaInput"));
        fastaStatusLabel = newStatusLabel(I18n.t("dialog.familyIdentify.status.noSequences"));

        idGenomeCombo = new JComboBox<>();
        idGenomeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof SpeciesInfo) {
                    SpeciesInfo genome = (SpeciesInfo) value;
                    String label = genome.getDisplayName();
                    int dash = label.indexOf(" - ");
                    setText(dash > 0 ? label.substring(0, dash) : label);
                    setToolTipText(genome.getDisplayName());
                }
                return this;
            }
        });
        SimpleGenomeHubUi.setComboBoxDisplayWidth(idGenomeCombo, 220);
        geneIdArea = new JTextArea(4, 16);
        geneIdArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);
        geneIdArea.setLineWrap(false);
        geneIdArea.setToolTipText(I18n.t("dialog.familyIdentify.tip.geneIdInput"));
        geneIdStatusLabel = newStatusLabel(I18n.t("dialog.familyIdentify.status.noIdentifiers"));
        geneSetCombo = new JComboBox<>();
        geneSetCombo.setToolTipText(I18n.t("dialog.familyIdentify.tip.geneSetCombo"));
        // Show the set's name; the full path only appears as a tooltip.
        geneSetCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof File) {
                    File file = (File) value;
                    setText(GeneSetFileSupport.extractDisplayName(file));
                    setToolTipText(file.getAbsolutePath());
                }
                return this;
            }
        });
        geneSetCombo.setPreferredSize(new Dimension(150, 26));
        loadGeneSetButton = new JButton(I18n.t("dialog.familyIdentify.button.load"));
        loadGeneSetButton.setToolTipText(I18n.t("dialog.familyIdentify.tip.loadGeneSet"));

        hmmEnabledCheck = new JCheckBox(I18n.t("dialog.familyIdentify.check.enableHmm"));
        hmmEnabledCheck.setSelected(false);
        hmmEnabledCheck.setToolTipText(I18n.t("dialog.familyIdentify.tip.enableHmm"));

        pfamAccessionField = new JTextField(12);
        pfamAccessionField.setToolTipText(I18n.t("dialog.familyIdentify.tip.pfamAccession"));
        fetchButton = new JButton(I18n.t("dialog.familyIdentify.button.fetch"));
        findPfamButton = new JButton(I18n.t("dialog.familyIdentify.button.findFamily"));
        findPfamButton.setToolTipText(I18n.t("dialog.familyIdentify.tip.findFamily"));
        fetchButton.setToolTipText(I18n.t("dialog.familyIdentify.tip.fetch"));
        pfamStatusLabel = newStatusLabel(I18n.t("dialog.familyIdentify.status.noModel"));
        localHmmField = new JTextField(20);
        localHmmField.setEditable(false);
        localHmmStatusLabel = newStatusLabel(I18n.t("dialog.familyIdentify.status.noHmmFile"));

        // ----- advanced
        blastAdvancedSection = new CollapsibleSectionPanel(
            I18n.t("dialog.familyIdentify.section.blastAdvanced"), false);
        hmmAdvancedSection = new CollapsibleSectionPanel(
            I18n.t("dialog.familyIdentify.section.hmmAdvanced"), false);
        runOptionsSection = new CollapsibleSectionPanel(
            I18n.t("dialog.familyIdentify.section.runOptions"), false);

        int defaultThreads = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        threadSpinner = new JSpinner(new SpinnerNumberModel(defaultThreads, 1, 256, 1));
        proteinSetCombo = new JComboBox<>();
        SimpleGenomeHubUi.setComboBoxDisplayWidth(proteinSetCombo, 200);
        for (SpeciesProteome.ProteinSet set : SpeciesProteome.availableSets(species)) {
            proteinSetCombo.addItem(set);
        }

        modelCutoffRadio = new JRadioButton(I18n.t("dialog.familyIdentify.radio.modelCutoff"), true);
        evalueCutoffRadio = new JRadioButton(I18n.t("dialog.familyIdentify.radio.evalue"));
        ButtonGroup cutoffGroup = new ButtonGroup();
        cutoffGroup.add(modelCutoffRadio);
        cutoffGroup.add(evalueCutoffRadio);
        hmmEvalueField = new JTextField("1e-5", 7);
        domainCoverageField = new JTextField("0.50", 5);
        domainCoverageField.setToolTipText(I18n.t("dialog.familyIdentify.tip.domainCoverage"));
        completeDomainCheck = new JCheckBox(
            I18n.t("dialog.familyIdentify.check.completeDomain"), true);
        completeDomainCheck.setOpaque(false);
        completeDomainCheck.setToolTipText(I18n.t("dialog.familyIdentify.tip.completeDomain"));

        blastIdentityField = new JTextField("30", 4);
        blastCoverageField = new JTextField("0", 4);
        blastCoverageField.setToolTipText(I18n.t("dialog.familyIdentify.tip.blastCoverage"));
        blastEvalueField = new JTextField("1e-5", 7);
        blastMaxTargetsSpinner = new JSpinner(new SpinnerNumberModel(500, 1, 20000, 100));

        // The items are display text only: the run reads the selected index, never the item.
        mergeCombo = new JComboBox<>(new String[]{
            I18n.t("dialog.familyIdentify.combo.merge.union"),
            I18n.t("dialog.familyIdentify.combo.merge.intersection")});
        mergeCombo.setSelectedIndex(0);

        // ----- results
        memberTableModel = new MemberTableModel();
        memberTable = new JTable(memberTableModel);
        memberTable.setRowHeight(24);
        memberTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        memberTable.setFillsViewportHeight(true);
        memberTable.setPreferredScrollableViewportSize(new Dimension(680, 300));
        configureMemberColumns();

        logArea = new JTextArea(8, 60);
        logArea.setEditable(false);
        logArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_11);

        summaryLabel = new JLabel(" ");
        summaryLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        statusLabel = new JLabel(I18n.t("dialog.familyIdentify.status.ready"));
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);

        startButton = new JButton(I18n.t("common.start"));
        startButton.setToolTipText(I18n.t("dialog.familyIdentify.tip.start"));
        cancelButton = new JButton(I18n.t("common.cancel"));
        cancelButton.setEnabled(false);
        cancelButton.setToolTipText(I18n.t("dialog.familyIdentify.tip.cancel"));
        geneSetNameField = new JTextField(14);
        geneSetNameField.setToolTipText(I18n.t("dialog.familyIdentify.tip.geneSetName"));
        saveGeneSetButton = new JButton(I18n.t("dialog.familyIdentify.button.saveGeneSet"));
        saveGeneSetButton.setToolTipText(I18n.t("dialog.familyIdentify.tip.saveGeneSet"));
        saveGeneSetButton.setEnabled(false);
    }

    private JLabel newStatusLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
        return label;
    }

    private void configureMemberColumns() {
        // The action column sits first, immediately before the tick box: the two per-row
        // decisions ("where is it" and "keep it") belong side by side at the left edge, where the
        // eye lands when scanning a result table.
        int[] widths = {ACTION_COLUMN_WIDTH, 40, 40, 190, 190, 170, 110, 90, 90, 90, 90, 90, 200};
        for (int i = 0; i < widths.length && i < memberTable.getColumnCount(); i++) {
            TableColumn column = memberTable.getColumnModel().getColumn(i);
            column.setPreferredWidth(widths[i]);
        }
        // The action column is an action, not data: it is rendered as one small square button and
        // answered by a click listener, so the model never carries a fake value that could be
        // exported. A fixed width keeps it square and keeps it from being dragged wider.
        int actionIndex = MemberTableModel.COL_SHOW_IN_GENOME;
        if (actionIndex < memberTable.getColumnCount()) {
            TableColumn actionColumn = memberTable.getColumnModel().getColumn(actionIndex);
            actionColumn.setMinWidth(ACTION_COLUMN_WIDTH);
            actionColumn.setMaxWidth(ACTION_COLUMN_WIDTH);
            actionColumn.setPreferredWidth(ACTION_COLUMN_WIDTH);
            actionColumn.setResizable(false);
            actionColumn.setCellRenderer(new GenomeActionRenderer(memberTableModel));
        }
        // Columns keep the order they are declared in — the table reads left to right (locate,
        // tick, identify, then the evidence) — but their widths stay adjustable by dragging the
        // borders in the header.
        memberTable.getTableHeader().setReorderingAllowed(false);
        memberTable.getTableHeader().setResizingAllowed(true);
    }

    /** Left: genome line, the two query blocks and Start. Right: the result. */
    private void setupLayout() {
        setLayout(new BorderLayout(10, 8));
        JPanel root = new JPanel(new BorderLayout(10, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 8, 10));

        JComponent inputColumn = createInputColumn();
        inputColumn.setMinimumSize(new Dimension(300, 240));
        JComponent resultPanel = createResultPanel();
        resultPanel.setMinimumSize(new Dimension(380, 240));

        inputSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, inputColumn, resultPanel);
        inputSplit.setBorder(BorderFactory.createEmptyBorder());
        inputSplit.setOpaque(false);
        inputSplit.setContinuousLayout(true);
        // The input column keeps its width when the window grows; the result takes the extra room.
        inputSplit.setResizeWeight(0.0);
        SimpleGenomeHubUi.styleSplitPane(inputSplit);

        root.add(inputSplit, BorderLayout.CENTER);
        root.add(createStatusBar(), BorderLayout.SOUTH);
        add(root, BorderLayout.CENTER);
    }

    private JComponent createInputColumn() {
        JPanel scrollContent = new JPanel(new GridBagLayout());
        GridBagConstraints row = columnRow();
        addColumnRow(scrollContent, row, 0, createSeedBlock());
        addColumnRow(scrollContent, row, 1, createModelBlock());
        addColumnRow(scrollContent, row, 2, createRunOptionsSection());
        addColumnFiller(scrollContent, 3);

        inputScroll = new JScrollPane(scrollContent);
        inputScroll.setBorder(null);
        inputScroll.setOpaque(false);
        inputScroll.getViewport().setOpaque(false);
        inputScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        inputScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        inputScroll.getVerticalScrollBar().setUnitIncrement(16);

        // Equal halves of the column width, so both buttons span the panel.
        JPanel startBar = new JPanel(new GridLayout(1, 2, 6, 0));
        startBar.add(startButton);
        startBar.add(cancelButton);

        JPanel column = new JPanel(new BorderLayout(0, 6));
        column.add(createGenomeLine(), BorderLayout.NORTH);
        column.add(inputScroll, BorderLayout.CENTER);
        column.add(startBar, BorderLayout.SOUTH);
        return column;
    }

    /** One line saying which genome the searches run against. */
    private JComponent createGenomeLine() {
        JPanel panel = new JPanel(new BorderLayout(4, 0));
        String name = species == null ? "-" : species.getDisplayName();
        // "Name (version) - import date": the date is noise in a one-line header.
        int dash = name.indexOf(" - ");
        if (dash > 0) {
            name = name.substring(0, dash);
        }
        JLabel label = new JLabel(I18n.t("dialog.familyIdentify.label.genomeLine", "name", name));
        label.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_12);
        label.setForeground(SimpleGenomeHubUi.TITLE_BLUE);
        label.setToolTipText(species == null ? null : species.getDisplayName());
        panel.add(label, BorderLayout.WEST);
        return panel;
    }

    private GridBagConstraints columnRow() {
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.anchor = GridBagConstraints.NORTHWEST;
        row.insets = new Insets(2, 0, 2, 0);
        return row;
    }

    private void addColumnRow(JPanel panel, GridBagConstraints template, int row, Component component) {
        GridBagConstraints constraints = (GridBagConstraints) template.clone();
        constraints.gridy = row;
        constraints.weighty = 0;
        panel.add(component, constraints);
    }

    private void addColumnFiller(JPanel panel, int row) {
        GridBagConstraints filler = columnRow();
        filler.gridy = row;
        filler.weighty = 1;
        filler.fill = GridBagConstraints.BOTH;
        panel.add(new JPanel(), filler);
    }

    private JPanel createSeedBlock() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(new TitledBorder(I18n.t("dialog.familyIdentify.section.seed")));

        seedTabs = new JTabbedPane();
        seedTabs.addTab(I18n.t("dialog.familyIdentify.tab.fasta"), createFastaTab());
        seedTabs.addTab(I18n.t("dialog.familyIdentify.tab.geneIds"), createGeneIdTab());
        panel.add(seedTabs, BorderLayout.CENTER);
        panel.add(createBlastAdvancedSection(), BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createFastaTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JScrollPane scroll = new JScrollPane(fastaTextArea);
        scroll.setPreferredSize(new Dimension(320, 110));
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(fastaStatusLabel, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createGeneIdTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel genomeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        genomeRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.genome")));
        genomeRow.add(idGenomeCombo);

        JPanel lists = new JPanel(new BorderLayout(6, 0));
        JScrollPane idScroll = new JScrollPane(geneIdArea);
        idScroll.setPreferredSize(new Dimension(200, 90));
        lists.add(idScroll, BorderLayout.CENTER);

        lists.add(createGeneSetColumn(), BorderLayout.EAST);

        JPanel body = new JPanel(new BorderLayout(0, 4));
        body.add(genomeRow, BorderLayout.NORTH);
        body.add(lists, BorderLayout.CENTER);
        body.add(geneIdStatusLabel, BorderLayout.SOUTH);

        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    /**
     * Gene-set picker beside the identifier list.
     *
     * <p>Every row is stretched to the column width, so the drop-down and the Load button end up
     * exactly the same length instead of the button hugging its text.</p>
     */
    private JPanel createGeneSetColumn() {
        JPanel column = new JPanel(new GridBagLayout());
        column.setPreferredSize(new Dimension(158, 96));

        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.anchor = GridBagConstraints.WEST;
        row.insets = new Insets(0, 0, 3, 0);

        GridBagConstraints labelRow = (GridBagConstraints) row.clone();
        labelRow.gridy = 0;
        column.add(new JLabel(I18n.t("dialog.familyIdentify.label.geneSet")), labelRow);

        GridBagConstraints comboRow = (GridBagConstraints) row.clone();
        comboRow.gridy = 1;
        column.add(geneSetCombo, comboRow);

        GridBagConstraints buttonRow = (GridBagConstraints) row.clone();
        buttonRow.gridy = 2;
        column.add(loadGeneSetButton, buttonRow);

        GridBagConstraints filler = (GridBagConstraints) row.clone();
        filler.gridy = 3;
        filler.weighty = 1;
        filler.fill = GridBagConstraints.BOTH;
        column.add(new JPanel(), filler);
        return column;
    }

    private CollapsibleSectionPanel createBlastAdvancedSection() {
        JPanel content = new JPanel(new GridBagLayout());
        GridBagConstraints row = columnRow();

        JPanel identityRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        identityRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.identity")));
        identityRow.add(blastIdentityField);
        identityRow.add(new JLabel("%"));
        identityRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.coverage")));
        identityRow.add(blastCoverageField);
        identityRow.add(new JLabel("%"));
        addBlockRow(content, 0, identityRow);

        JPanel evalueRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        evalueRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.evalueThreshold")));
        evalueRow.add(blastEvalueField);
        evalueRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.maxTargets")));
        evalueRow.add(blastMaxTargetsSpinner);
        addBlockRow(content, 1, evalueRow);
        addBlockFiller(content, 2);

        blastAdvancedSection.setContent(content);
        blastAdvancedSection.addExpansionListener(() -> SwingUtilities.invokeLater(this::fitToInputs));
        return blastAdvancedSection;
    }

    private JPanel createModelBlock() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(new TitledBorder(I18n.t("dialog.familyIdentify.section.model")));

        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setOpaque(false);
        JLabel hint = new JLabel(I18n.t("dialog.familyIdentify.hint.modelOff"));
        hint.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
        header.add(hint, BorderLayout.WEST);
        header.add(hmmEnabledCheck, BorderLayout.EAST);

        modelTabs = new JTabbedPane();
        modelTabs.addTab(I18n.t("dialog.familyIdentify.tab.pfam"), createPfamTab());
        modelTabs.addTab(I18n.t("dialog.familyIdentify.tab.local"), createLocalHmmTab());
        panel.add(header, BorderLayout.NORTH);
        panel.add(modelTabs, BorderLayout.CENTER);
        panel.add(createHmmAdvancedSection(), BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createPfamTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row.add(new JLabel("PF"));
        row.add(pfamAccessionField);
        row.add(fetchButton);
        row.add(findPfamButton);

        JLabel hint = new JLabel(I18n.t("dialog.familyIdentify.hint.pfamEmpty"));
        hint.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);

        JPanel top = new JPanel(new BorderLayout(0, 2));
        top.add(row, BorderLayout.NORTH);
        top.add(hint, BorderLayout.CENTER);

        panel.add(top, BorderLayout.NORTH);
        panel.add(pfamStatusLabel, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createLocalHmmTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel row = new JPanel(new BorderLayout(4, 0));
        row.add(localHmmField, BorderLayout.CENTER);
        JButton browse = new JButton(I18n.t("common.browse"));
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(I18n.t("dialog.familyIdentify.chooser.chooseHmm"));
            chooser.setFileFilter(new FileNameExtensionFilter(
                I18n.t("dialog.familyIdentify.filter.hmmerProfile"), "hmm", "gz"));
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                localHmmField.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });
        row.add(browse, BorderLayout.EAST);

        panel.add(row, BorderLayout.NORTH);
        panel.add(localHmmStatusLabel, BorderLayout.SOUTH);
        return panel;
    }

    private CollapsibleSectionPanel createHmmAdvancedSection() {
        JPanel content = new JPanel(new GridBagLayout());

        JPanel cutoffRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        cutoffRow.add(modelCutoffRadio);
        cutoffRow.add(evalueCutoffRadio);
        cutoffRow.add(hmmEvalueField);
        addBlockRow(content, 0, cutoffRow);

        JPanel coverageRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        coverageRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.domainCoverage")));
        coverageRow.add(domainCoverageField);
        addBlockRow(content, 1, coverageRow);

        JPanel completeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        completeRow.add(completeDomainCheck);
        addBlockRow(content, 2, completeRow);
        addBlockFiller(content, 3);

        hmmAdvancedSection.setContent(content);
        hmmAdvancedSection.addExpansionListener(() -> SwingUtilities.invokeLater(this::fitToInputs));
        return hmmAdvancedSection;
    }

    private CollapsibleSectionPanel createRunOptionsSection() {
        JPanel content = new JPanel(new GridBagLayout());

        JPanel threadsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        JLabel threadsLabel = new JLabel(I18n.t("dialog.familyIdentify.label.cpuThreads"));
        threadsLabel.setToolTipText(I18n.t("dialog.familyIdentify.tip.cpuThreads"));
        threadsRow.add(threadsLabel);
        threadsRow.add(threadSpinner);
        JLabel threadsHint = new JLabel(I18n.t("dialog.familyIdentify.label.tools"));
        threadsHint.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_11);
        threadsRow.add(threadsHint);
        addBlockRow(content, 0, threadsRow);

        JPanel proteinRow = new JPanel(new BorderLayout(4, 0));
        proteinRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.proteinSet")), BorderLayout.WEST);
        proteinRow.add(proteinSetCombo, BorderLayout.CENTER);
        addBlockRow(content, 1, proteinRow);

        JPanel mergeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        mergeRow.add(new JLabel(I18n.t("dialog.familyIdentify.label.combineSearches")));
        mergeRow.add(mergeCombo);
        addBlockRow(content, 2, mergeRow);
        addBlockFiller(content, 3);

        runOptionsSection.setContent(content);
        runOptionsSection.addExpansionListener(() -> SwingUtilities.invokeLater(this::fitToInputs));
        return runOptionsSection;
    }

    private void addBlockRow(JPanel panel, int row, Component component) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = row;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(2, 4, 2, 4);
        panel.add(component, constraints);
    }

    /** Absorbs leftover height so the rows stay at the top of a stretched grid block. */
    private void addBlockFiller(JPanel panel, int row) {
        GridBagConstraints filler = new GridBagConstraints();
        filler.gridx = 0;
        filler.gridy = row;
        filler.weightx = 1;
        filler.weighty = 1;
        filler.fill = GridBagConstraints.BOTH;
        panel.add(new JPanel(), filler);
    }

    private JPanel createResultPanel() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(new TitledBorder(I18n.t("dialog.familyIdentify.section.result")));

        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.add(summaryLabel, BorderLayout.WEST);
        JPanel selectionButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton selectAll = new JButton(I18n.t("common.selectAll"));
        selectAll.addActionListener(e -> {
            memberTableModel.setAllSelected(true);
            updateMemberSummary();
        });
        JButton selectNone = new JButton(I18n.t("common.selectNone"));
        selectNone.addActionListener(e -> {
            memberTableModel.setAllSelected(false);
            updateMemberSummary();
        });
        selectionButtons.add(selectAll);
        selectionButtons.add(selectNone);
        header.add(selectionButtons, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(I18n.t("dialog.familyIdentify.tab.members"), new JScrollPane(memberTable));
        tabs.addTab(I18n.t("dialog.familyIdentify.tab.log"), new JScrollPane(logArea));
        panel.add(tabs, BorderLayout.CENTER);

        // Name field immediately left of the button, the pair aligned to the right edge.
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        footer.add(new JLabel(I18n.t("dialog.familyIdentify.label.geneSetName")));
        footer.add(geneSetNameField);
        footer.add(saveGeneSetButton);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createStatusBar() {
        JPanel panel = new JPanel(new BorderLayout(8, 0));
        panel.add(statusLabel, BorderLayout.WEST);
        panel.add(progressBar, BorderLayout.CENTER);
        return panel;
    }

    // ---------------------------------------------------------------- events

    private void setupEvents() {
        fastaTextArea.getDocument().addDocumentListener(new DocumentChangeAdapter() {
            @Override
            public void changed() {
                refreshSeedState();
            }
        });
        geneIdArea.getDocument().addDocumentListener(new DocumentChangeAdapter() {
            @Override
            public void changed() {
                refreshSeedState();
            }
        });
        seedTabs.addChangeListener(e -> refreshSeedState());
        modelTabs.addChangeListener(e -> refreshModelState());

        idGenomeCombo.addActionListener(e -> {
            refreshGeneSetOptions();
            refreshSeedState();
        });
        loadGeneSetButton.addActionListener(e -> loadSelectedGeneSet());

        pfamAccessionField.getDocument().addDocumentListener(new DocumentChangeAdapter() {
            @Override
            public void changed() {
                refreshModelState();
            }
        });
        localHmmField.getDocument().addDocumentListener(new DocumentChangeAdapter() {
            @Override
            public void changed() {
                refreshModelState();
            }
        });
        hmmEnabledCheck.addActionListener(e -> onHmmToggled());
        fetchButton.addActionListener(e -> fetchModel());
        findPfamButton.addActionListener(e -> findPfamFamily());
        modelCutoffRadio.addActionListener(e -> updateControlState());
        evalueCutoffRadio.addActionListener(e -> updateControlState());

        memberTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                int row = memberTable.rowAtPoint(event.getPoint());
                int column = memberTable.columnAtPoint(event.getPoint());
                if (row < 0 || row >= memberTableModel.getRowCount()) {
                    return;
                }
                if (column == MemberTableModel.COL_SHOW_IN_GENOME) {
                    memberTable.setRowSelectionInterval(row, row);
                    showCandidateInGenome(row);
                } else if (column == MemberTableModel.COL_USE) {
                    memberTable.setRowSelectionInterval(row, row);
                    memberTableModel.toggle(row);
                    updateMemberSummary();
                }
            }

            @Override
            public void mouseMoved(java.awt.event.MouseEvent event) {
                int column = memberTable.columnAtPoint(event.getPoint());
                memberTable.setCursor(column == MemberTableModel.COL_SHOW_IN_GENOME
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            }
        });
        memberTable.getInputMap(JComponent.WHEN_FOCUSED)
            .put(KeyStroke.getKeyStroke("SPACE"), "toggleSelection");
        memberTable.getActionMap().put("toggleSelection", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                memberTableModel.toggle(memberTable.getSelectedRow());
                updateMemberSummary();
            }
        });

        geneSetNameField.getDocument().addDocumentListener(new DocumentChangeAdapter() {
            @Override
            public void changed() {
                updateControlState();
            }
        });

        startButton.addActionListener(e -> startRun());
        cancelButton.addActionListener(e -> cancelRun());
        saveGeneSetButton.addActionListener(e -> saveAsGeneSet());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (running) {
                    cancelRun();
                }
            }

            @Override
            public void windowClosed(WindowEvent event) {
                if (running) {
                    cancelRun();
                }
                discardWorkspaceLater();
            }
        });

        loadGenomesForIdentifiers();
    }

    /** FASTA tab vs Gene IDs tab: refresh the status line and the gene set list. */
    private void refreshSeedState() {
        boolean fastaTab = seedTabs != null && seedTabs.getSelectedIndex() == 0;
        if (fastaTab) {
            int count = countFastaRecords(fastaTextArea.getText());
            fastaStatusLabel.setText(count > 0
                ? I18n.t("dialog.familyIdentify.status.sequencesPasted", "count", count)
                : (fastaTextArea.getText().trim().isEmpty()
                    ? I18n.t("dialog.familyIdentify.status.noSequences")
                    : I18n.t("dialog.familyIdentify.status.noFastaRecord")));
        } else {
            int count = countIds(geneIdArea.getText());
            geneIdStatusLabel.setText(count > 0
                ? I18n.t("dialog.familyIdentify.status.identifiersEntered", "count", count,
                    "genome", describeGenome((SpeciesInfo) idGenomeCombo.getSelectedItem()))
                : I18n.t("dialog.familyIdentify.status.noIdentifiers"));
        }
        updateControlState();
    }

    /**
     * Greys out or re-enables the whole HMM block.
     *
     * <p>The second search is opt-in: with the box cleared the block cannot be edited, no Pfam
     * model is resolved, and a run performs BLASTP only.</p>
     */
    private void onHmmToggled() {
        boolean enabled = hmmEnabledCheck.isSelected();
        setEnabledDeep(modelTabs, enabled);
        hmmAdvancedSection.setHeaderEnabled(enabled);
        if (!enabled) {
            hmmAdvancedSection.setExpanded(false);
        }
        refreshModelState();
        updateControlState();
    }

    private void setEnabledDeep(Component component, boolean enabled) {
        component.setEnabled(enabled);
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                setEnabledDeep(child, enabled);
            }
        }
    }

    /** Pfam tab vs Local tab: what will actually be used as the model. */
    private void refreshModelState() {
        if (hmmEnabledCheck != null && !hmmEnabledCheck.isSelected()) {
            pfamFetched = false;
            pfamStatusLabel.setText(I18n.t("dialog.familyIdentify.status.hmmOff"));
            localHmmStatusLabel.setText(I18n.t("dialog.familyIdentify.status.hmmOff"));
            updateControlState();
            return;
        }
        boolean pfamTab = modelTabs != null && modelTabs.getSelectedIndex() == 0;
        if (pfamTab) {
            String accession = pfamAccessionField.getText().trim();
            if (accession.isEmpty()) {
                pfamFetched = false;
                pfamStatusLabel.setText(I18n.t("dialog.familyIdentify.status.noModelOnlyBlast"));
            } else if (pfamFetched) {
                // keep the fetched description
            } else {
                pfamStatusLabel.setText(
                    I18n.t("dialog.familyIdentify.status.notFetched", "accession", accession));
            }
            fetchButton.setEnabled(!running);
        } else {
            File file = new File(localHmmField.getText().trim());
            localHmmStatusLabel.setText(file.isFile()
                ? I18n.t("dialog.familyIdentify.status.hmmFileSelected", "file", file.getName())
                : I18n.t("dialog.familyIdentify.status.noHmmFileOnlyBlast"));
        }
        updateControlState();
    }

    private void loadGenomesForIdentifiers() {
        idGenomeCombo.removeAllItems();
        if (speciesManager != null) {
            for (SpeciesInfo candidate : speciesManager.getAllSpecies()) {
                idGenomeCombo.addItem(candidate);
            }
        } else if (species != null) {
            idGenomeCombo.addItem(species);
        }
        if (species != null) {
            idGenomeCombo.setSelectedItem(species);
        }
        refreshGeneSetOptions();
    }

    private void refreshGeneSetOptions() {
        geneSetCombo.removeAllItems();
        SpeciesInfo selected = (SpeciesInfo) idGenomeCombo.getSelectedItem();
        if (selected == null) {
            return;
        }
        for (File file : GeneSetImportSupport.loadAvailableSetFiles(selected)) {
            if (GeneSetFileSupport.detectSetKind(file) == GeneSetFileSupport.SetKind.GENE) {
                geneSetCombo.addItem(file);
            }
        }
        loadGeneSetButton.setEnabled(geneSetCombo.getItemCount() > 0);
    }

    private void loadSelectedGeneSet() {
        File geneSet = (File) geneSetCombo.getSelectedItem();
        if (geneSet == null) {
            return;
        }
        try {
            List<GeneSetSupport.Entry> entries = GeneSetSupport.readEntries(geneSet);
            StringBuilder builder = new StringBuilder();
            for (GeneSetSupport.Entry entry : entries) {
                if (!entry.getId().isEmpty()) {
                    builder.append(entry.getId()).append('\n');
                }
            }
            geneIdArea.setText(builder.toString());
            geneIdArea.setCaretPosition(0);
        } catch (Exception ex) {
            reportFailure(I18n.t("dialog.familyIdentify.error.readGeneSet"), ex);
        }
    }

    /**
     * Opens the genome browser on one candidate.
     *
     * <p>The browser resolves the identifier with its own annotation index, so the gene, the
     * representative transcript and the protein name all work; the coordinates of the hit are
     * the fallback for annotations that name the protein differently. A hit that has neither is
     * reported instead of opening a browser on the wrong place.</p>
     */
    private void showCandidateInGenome(int row) {
        if (row < 0 || row >= memberTableModel.getRowCount()) {
            return;
        }
        FamilyCandidate candidate = memberTableModel.getCandidates().get(row);
        if (species == null) {
            return;
        }
        if (!isLocatable(candidate)) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.nothingToShow"),
                I18n.t("dialog.familyIdentify.title.nothingToShow"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        File genome = species.getGenomeFile();
        if (genome == null || !genome.isFile()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.genomeFastaMissing",
                    "name", species.getSpeciesName()),
                I18n.t("dialog.familyIdentify.title.genomeBrowser"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        File annotation = species.getAnnotationFile();
        if (annotation != null && !annotation.isFile()) {
            annotation = null;
        }
        String identifier = !candidate.getGeneId().isEmpty() ? candidate.getGeneId()
            : (!candidate.getTranscriptId().isEmpty() ? candidate.getTranscriptId()
                : candidate.getRawHitId());
        String title = I18n.t("dialog.familyIdentify.title.browserWindow",
            "name", species.getSpeciesName(), "version", species.getVersion());
        GenomeBrowserFrame.openForGene(SwingUtilities.getWindowAncestor(this), genome, annotation,
            title, identifier, candidate.getChromosome(),
            clampToInt(candidate.getStart()), clampToInt(candidate.getEnd()),
            species, speciesManager);
        appendLog("Genome browser: "
            + (candidate.hasCoordinate() ? candidate.getLocationLabel() + " " : "") + identifier);
    }

    /** Genome-browser coordinates are ints; a hit outside that range is clamped, never wrapped. */
    private static int clampToInt(long value) {
        if (value <= 0) {
            return 0;
        }
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    private static int countFastaRecords(String text) {
        if (text == null) {
            return 0;
        }
        int count = 0;
        for (String line : text.replace("\r\n", "\n").split("\n")) {
            if (line.trim().startsWith(">")) {
                count++;
            }
        }
        return count;
    }

    private static List<String> parseIds(String text) {
        List<String> ids = new ArrayList<>();
        if (text == null) {
            return ids;
        }
        for (String line : text.replace("\r\n", "\n").split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            // Allow comma or whitespace separated lists on one line.
            for (String token : trimmed.split("[,\\s]+")) {
                if (!token.isEmpty() && !ids.contains(token)) {
                    ids.add(token);
                }
            }
        }
        return ids;
    }

    private static int countIds(String text) {
        return parseIds(text).size();
    }

    private static String describeGenome(SpeciesInfo genome) {
        return genome == null
            ? I18n.t("dialog.familyIdentify.label.selectedGenome") : genome.getSpeciesName();
    }

    /**
     * Folder name for this family's outputs.
     *
     * <p>Nothing is saved as a gene set until the interactive filter is in place, so the name only
     * has to identify the working folder: the Pfam accession when there is one, otherwise the HMM
     * file's name, otherwise a generic folder shared by all runs.</p>
     */
    private String deriveRunName() {
        if (modelTabs != null && modelTabs.getSelectedIndex() == 0) {
            String accession = pfamAccessionField.getText().trim();
            if (!accession.isEmpty()) {
                return GeneFamilyStorage.sanitizeFamilyName(accession);
            }
        } else {
            File hmm = new File(localHmmField.getText().trim());
            if (hmm.isFile()) {
                String name = hmm.getName();
                int dot = name.lastIndexOf('.');
                if (dot > 0) {
                    name = name.substring(0, dot);
                }
                return GeneFamilyStorage.sanitizeFamilyName(name);
            }
        }
        return "GeneFamily";
    }

    // ------------------------------------------------------------------ state

    private boolean hasSeedInput() {
        if (seedTabs == null) {
            return false;
        }
        if (seedTabs.getSelectedIndex() == 0) {
            return countFastaRecords(fastaTextArea.getText()) > 0;
        }
        return countIds(geneIdArea.getText()) > 0;
    }

    private boolean hasModelInput() {
        if (modelTabs == null) {
            return false;
        }
        if (modelTabs.getSelectedIndex() == 0) {
            return !pfamAccessionField.getText().trim().isEmpty();
        }
        return new File(localHmmField.getText().trim()).isFile();
    }

    private void updateControlState() {
        boolean hmmOn = hmmEnabledCheck != null && hmmEnabledCheck.isSelected();
        // A ready model alone is enough for an HMM-only run; otherwise the seeds drive BLASTP.
        boolean canSearch = hasSeedInput() || (hmmOn && hasModelInput());
        startButton.setEnabled(!running && canSearch);
        startButton.setToolTipText(canSearch ? null
            : I18n.t("dialog.familyIdentify.tip.startDisabled"));
        cancelButton.setEnabled(running);
        hmmEvalueField.setEnabled(hmmOn && evalueCutoffRadio.isSelected());
        fetchButton.setEnabled(!running && hmmOn
            && modelTabs != null && modelTabs.getSelectedIndex() == 0);
        findPfamButton.setEnabled(!running && hmmOn);
        saveGeneSetButton.setEnabled(!running && lastResult != null
            && !geneSetNameField.getText().trim().isEmpty());
        proteinSetCombo.setEnabled(!running && proteinSetCombo.getItemCount() > 0);
    }

    private void updateMemberSummary() {
        if (memberTableModel.getRowCount() == 0) {
            summaryLabel.setText(" ");
            return;
        }
        int selected = 0;
        for (FamilyCandidate candidate : memberTableModel.getCandidates()) {
            if (candidate.isSelected()) {
                selected++;
            }
        }
        summaryLabel.setText(I18n.t("dialog.familyIdentify.label.summary",
            "total", memberTableModel.getRowCount(), "selected", selected));
    }

    private SeedResolver.Request buildSeedRequest() {
        SeedResolver.Request request = new SeedResolver.Request();
        if (seedTabs.getSelectedIndex() == 0) {
            if (countFastaRecords(fastaTextArea.getText()) > 0) {
                request.setSequenceChoice(SeedResolver.SequenceChoice.FASTA_TEXT);
                request.setSeedFastaText(fastaTextArea.getText());
            }
        } else {
            List<String> ids = parseIds(geneIdArea.getText());
            if (!ids.isEmpty()) {
                request.setSequenceChoice(SeedResolver.SequenceChoice.GENE_IDS);
                request.setSequenceSpecies((SpeciesInfo) idGenomeCombo.getSelectedItem());
                request.setTranscriptIds(resolveIdentifiers(ids));
            }
        }
        if (hmmEnabledCheck.isSelected()) {
            if (modelTabs.getSelectedIndex() == 0) {
                if (!pfamAccessionField.getText().trim().isEmpty()) {
                    request.setModelChoice(SeedResolver.ModelChoice.PFAM);
                    request.setPfamAccession(pfamAccessionField.getText().trim());
                }
            } else if (new File(localHmmField.getText().trim()).isFile()) {
                request.setModelChoice(SeedResolver.ModelChoice.LOCAL_HMM);
                request.setLocalHmmFile(new File(localHmmField.getText().trim()));
            }
        }
        return request;
    }

    /** True when the HMM box is ticked but neither an accession nor a file was supplied. */
    private boolean needsFamilyLookup() {
        return hmmEnabledCheck.isSelected() && !hasModelInput();
    }

    /**
     * Expands the entered identifiers to transcripts against the chosen genome.
     *
     * <p>The same resolver the gene-set editor uses, so a gene ID becomes all of its transcripts
     * and names of the form {@code gene.t1} are kept as they are. Identifiers the genome does not
     * know are dropped here and reported by the resolver as a count.</p>
     */
    private List<String> resolveIdentifiers(List<String> inputIds) {
        SpeciesInfo genome = (SpeciesInfo) idGenomeCombo.getSelectedItem();
        if (genome == null) {
            genome = species;
        }
        try {
            GeneSetGeneIdValidationSupport.ValidationResult validation =
                GeneSetGeneIdValidationSupport.validateGeneIds(genome, inputIds);
            List<String> resolved = validation.getResolvedGeneIds();
            if (!resolved.isEmpty()) {
                if (!validation.getMissingGeneIds().isEmpty()) {
                    appendLog(validation.getMissingGeneIds().size() + " identifier(s) were not "
                        + "found in " + genome.getSpeciesName() + " and were skipped.");
                }
                return resolved;
            }
            appendLog("No entered identifier matched " + genome.getSpeciesName()
                + "; they are passed through unchanged.");
        } catch (Exception ex) {
            logger.log(Level.WARNING, "Identifier resolution failed", ex);
            appendLog("Identifier resolution failed (" + ex.getMessage()
                + "); identifiers are passed through unchanged.");
        }
        return inputIds;
    }

    private String buildSeedKey() {
        StringBuilder builder = new StringBuilder();
        if (seedTabs.getSelectedIndex() == 0) {
            builder.append("T:").append(fastaTextArea.getText().hashCode());
        } else {
            builder.append("I:").append(geneIdArea.getText().hashCode())
                .append('@').append(Integer.toHexString(describeGenome(
                    (SpeciesInfo) idGenomeCombo.getSelectedItem()).hashCode()));
        }
        builder.append('|');
        if (modelTabs.getSelectedIndex() == 0) {
            builder.append("P:").append(pfamAccessionField.getText().trim().toUpperCase());
        } else {
            builder.append("H:").append(localHmmField.getText().trim());
        }
        return builder.toString();
    }

    /**
     * Finds the family in the Pfam library, then resolves both search queries with it.
     *
     * <p>Runs on the worker thread; the library is downloaded first when the user agreed and it
     * is missing. When nothing matches, the HMM search is dropped instead of failing the run, so
     * the BLASTP result is still delivered.</p>
     */
    private FamilySeed lookupAndResolve(String family, boolean mustDownload, File existingLibrary,
                                        IdentificationRequest template, Consumer<String> progress)
            throws Exception {
        File workspace = workspaceOf(family);
        progress.accept("Preparing seed sequences for the family lookup...");
        SeedResolver.Request sequenceOnly = buildSeedRequest();
        sequenceOnly.setModelChoice(SeedResolver.ModelChoice.NONE);
        sequenceOnly.setPfamAccession("");
        FamilySeed sequenceSeed = SeedResolver.resolve(species, workspace, sequenceOnly, progress);
        File peptides = sequenceSeed.getSeedPeptideFile();
        if (peptides == null || !peptides.isFile()) {
            throw new IOException("No seed sequences are available to look the family up with.");
        }

        File library = existingLibrary;
        if (mustDownload || library == null) {
            progress.accept("Downloading the Pfam library (" + PfamLibraryManager.describeDownloadSize()
                + "). This happens once; later runs reuse it.");
            library = PfamLibraryManager.download(new PfamLibraryManager.Progress() {
                private long lastMegabyte = -1L;

                @Override
                public void message(String text) {
                    progress.accept(text);
                }

                @Override
                public void bytes(long downloaded, long total) {
                    long megabytes = downloaded / (1024L * 1024L);
                    if (megabytes / 25 != lastMegabyte / 25) {
                        lastMegabyte = megabytes;
                        progress.accept("Downloaded " + megabytes + " MB"
                            + (total > 0 ? " / " + (total / (1024L * 1024L)) + " MB" : ""));
                    }
                }
            }, control::isCancelled);
        }

        progress.accept("Looking the family up in the Pfam library...");
        List<PfamLibraryScanner.FamilyHit> families = PfamLibraryScanner.scan(library, peptides,
            new File(workspace, "scan"), template.getThreads(), progress, null);

        if (families.isEmpty()) {
            progress.accept("No Pfam family matched the seeds; the HMM search is skipped.");
            SeedResolver.Request fallback = buildSeedRequest();
            fallback.setModelChoice(SeedResolver.ModelChoice.NONE);
            fallback.setPfamAccession("");
            return SeedResolver.resolve(species, workspace, fallback, progress);
        }

        PfamLibraryScanner.FamilyHit best = families.get(0);
        discoveredAccession = best.getAccession();
        progress.accept("Using family " + best.getAccession() + " (" + best.getName()
            + ", best E " + best.getEvalueLabel() + ") for the HMM search.");
        SeedResolver.Request withModel = buildSeedRequest();
        withModel.setModelChoice(SeedResolver.ModelChoice.PFAM);
        withModel.setPfamAccession(best.getAccession());
        return SeedResolver.resolve(species, workspace, withModel, progress);
    }

    /**
     * Scans the Pfam library with the current seed sequences to find the family accession.
     *
     * <p>This is the step that is easy to miss: unless the user already knows that their family
     * is PF04755, they have nothing to type into the Pfam field. The seeds are resolved first —
     * exactly the sequences BLASTP will use — and then used to question the whole library.</p>
     */
    private void findPfamFamily() {
        if (running) {
            return;
        }
        SeedResolver.Request request = buildSeedRequest();
        // Only the sequence side matters here; a typed accession must not be required.
        request.setModelChoice(SeedResolver.ModelChoice.NONE);
        request.setPfamAccession("");
        if (request.getSequenceChoice() == SeedResolver.SequenceChoice.NONE) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.noSeedSequences"),
                I18n.t("dialog.familyIdentify.title.noSeedSequences"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        final SeedResolver.Request seedRequest = request;
        SwingWorker<FamilySeed, String> worker = new SwingWorker<FamilySeed, String>() {
            @Override
            protected FamilySeed doInBackground() throws Exception {
                return SeedResolver.resolve(species, workspaceOf("scan"), seedRequest,
                    this::publish);
            }

            @Override
            protected void process(List<String> chunks) {
                for (String message : chunks) {
                    appendLog(message);
                }
            }

            @Override
            protected void done() {
                try {
                    FamilySeed seed = get();
                    File peptides = seed.getSeedPeptideFile();
                    if (peptides == null || !peptides.isFile()) {
                        JOptionPane.showMessageDialog(IdentifyFamilyMembersDialog.this,
                            I18n.t("dialog.familyIdentify.message.nothingToScan"),
                            I18n.t("dialog.familyIdentify.title.nothingToScan"),
                            JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                    PfamLibraryScanDialog dialog = new PfamLibraryScanDialog(
                        IdentifyFamilyMembersDialog.this, peptides);
                    dialog.setVisible(true);
                    String accession = dialog.getSelectedAccession();
                    if (accession != null && !accession.trim().isEmpty()) {
                        pfamAccessionField.setText(accession.trim());
                        appendLog("Selected family " + accession.trim() + ".");
                        // Fetching needs this worker to be finished first, so hand it over.
                        final String chosen = accession.trim();
                        SwingUtilities.invokeLater(() -> {
                            appendLog("Fetching the profile of " + chosen + "...");
                            fetchModel();
                        });
                    }
                } catch (Exception ex) {
                    reportFailure(I18n.t("dialog.familyIdentify.error.prepareScan"), ex);
                } finally {
                    setRunning(false);
                }
            }
        };
        activeWorker = worker;
        setRunning(true);
        worker.execute();
    }

    /** Downloads the profile just to check the accession and show what it is. */
    private void fetchModel() {
        if (running) {
            return;
        }
        final String accession = pfamAccessionField.getText().trim();
        if (accession.isEmpty()) {
            return;
        }
        appendLog("Fetching " + accession + " from InterPro...");
        SwingWorker<PfamSeedFetcher.FetchResult, String> worker =
            new SwingWorker<PfamSeedFetcher.FetchResult, String>() {
                @Override
                protected PfamSeedFetcher.FetchResult doInBackground() throws Exception {
                    publish("Fetching " + accession + " (cached once downloaded)...");
                    return PfamSeedFetcher.fetch(accession, false);
                }

                @Override
                protected void process(List<String> chunks) {
                    for (String message : chunks) {
                        appendLog(message);
                    }
                }

                @Override
                protected void done() {
                    try {
                        PfamSeedFetcher.FetchResult result = get();
                        PfamSeedFetcher.PfamFamilyInfo info = result.getInfo();
                        String description = info == null ? accession : info.displayName();
                        if (info != null && !info.cutoffSummary().isEmpty()) {
                            description = description + "  " + info.cutoffSummary();
                        }
                        pfamFetched = true;
                        pfamStatusLabel.setText(
                            I18n.t("dialog.familyIdentify.status.pfamDescription",
                                "description", description));
                        for (String message : result.getMessages()) {
                            appendLog(message);
                        }
                    } catch (Exception ex) {
                        pfamFetched = false;
                        pfamStatusLabel.setText(I18n.t("dialog.familyIdentify.status.fetchFailed"));
                        reportFailure(I18n.t("dialog.familyIdentify.error.fetchModel"), ex);
                    } finally {
                        setRunning(false);
                    }
                }
            };
        activeWorker = worker;
        setRunning(true);
        worker.execute();
    }

    // -------------------------------------------------------------------- run

    private void startRun() {
        if (running) {
            return;
        }
        final String family = deriveRunName();
        final String key = buildSeedKey();
        final IdentificationRequest template = buildIdentificationRequest(family);
        if (template == null) {
            return;
        }

        // The HMM search is opt-in. When it is on but no model was supplied, the family has to be
        // looked up in the Pfam library first — and that library may not be downloaded yet.
        final boolean lookupFamily = needsFamilyLookup();
        boolean skipHmm = false;
        File libraryForLookup = null;
        if (lookupFamily) {
            PfamLibraryManager.Resolution resolution = PfamLibraryManager.resolve();
            if (resolution.exists()) {
                libraryForLookup = resolution.getFile();
            } else {
                int answer = JOptionPane.showConfirmDialog(this,
                    I18n.t("dialog.familyIdentify.message.downloadLibrary",
                        "library", PfamLibraryManager.getDefaultLibraryFile().getAbsolutePath(),
                        "size", PfamLibraryManager.describeDownloadSize()),
                    I18n.t("dialog.familyIdentify.title.downloadLibrary"), JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);
                if (answer == JOptionPane.YES_OPTION) {
                    libraryForLookup = null;   // the worker downloads it
                } else {
                    skipHmm = true;
                    appendLog("HMM search skipped: no Pfam library, and the download was declined.");
                }
            }
        }
        final boolean lookup = lookupFamily && !skipHmm;
        final boolean mustDownload = lookup && libraryForLookup == null;
        final File existingLibrary = libraryForLookup;
        lastResult = null;
        memberTableModel.setCandidates(new ArrayList<>());
        updateMemberSummary();
        control = new FamilyIdentificationService.Control();

        SwingWorker<IdentificationResult, String> worker = new SwingWorker<IdentificationResult, String>() {
            @Override
            protected IdentificationResult doInBackground() throws Exception {
                publish("Preparing the search queries...");
                FamilySeed seed;
                if (lookup) {
                    seed = lookupAndResolve(family, mustDownload, existingLibrary, template,
                        this::publish);
                } else {
                    seed = SeedResolver.resolve(species, workspaceOf(family), buildSeedRequest(),
                        this::publish);
                }
                publish("Checking protein sequences...");
                boolean allTranscripts = template.getProteinQueryFile() != null
                    && template.getProteinQueryFile().getName().contains("all_proteins");
                File proteinFile = SpeciesProteome.resolve(species, allTranscripts, this::publish);
                IdentificationRequest request = new IdentificationRequest(species, seed,
                    template.getFamilyName(), proteinFile);
                copySettings(template, request);
                return FamilyIdentificationService.run(request, workspaceOf(family), control,
                    this::publish);
            }

            @Override
            protected void process(List<String> chunks) {
                for (String message : chunks) {
                    appendLog(message);
                }
            }

            @Override
            protected void done() {
                try {
                    IdentificationResult result = get();
                    lastResult = result;
                    memberTableModel.setCandidates(new ArrayList<>(result.getCandidates()));
                    updateMemberSummary();
                    for (String warning : result.getWarnings()) {
                        appendLog("Note: " + warning);
                    }
                    statusLabel.setText(I18n.t("dialog.familyIdentify.status.finished",
                        "seconds", Math.round(result.getElapsedMillis() / 1000.0),
                        "count", result.getSelectedCount()));
                    if (discoveredAccession != null) {
                        pfamAccessionField.setText(discoveredAccession);
                        appendLog("Family looked up from the library: " + discoveredAccession);
                        discoveredAccession = null;
                    }
                    if (geneSetNameField.getText().trim().isEmpty()) {
                        String suggested = deriveRunName();
                        geneSetNameField.setText(suggested);
                        lastAutoGeneSetName = suggested;
                    }
                    updateControlState();
                } catch (java.util.concurrent.CancellationException ex) {
                    statusLabel.setText(I18n.t("dialog.familyIdentify.status.cancelled"));
                    appendLog("Run cancelled.");
                } catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException
                        && ex.getCause() != null ? ex.getCause() : ex;
                    if (cause instanceof FamilyIdentificationService.CancelledException) {
                        statusLabel.setText(I18n.t("dialog.familyIdentify.status.cancelled"));
                        appendLog("Run cancelled.");
                    } else {
                        reportFailure(I18n.t("dialog.familyIdentify.error.identificationFailed"), cause);
                    }
                } finally {
                    setRunning(false);
                }
            }
        };
        activeWorker = worker;
        setRunning(true);
        worker.execute();
    }

    private IdentificationRequest buildIdentificationRequest(String geneSetName) {
        if (species == null) {
            return null;
        }
        if (species.getGenomeAnalysisDir() == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.directoryMissing"),
                I18n.t("dialog.familyIdentify.title.directoryMissing"), JOptionPane.WARNING_MESSAGE);
            return null;
        }
        SpeciesProteome.ProteinSet proteinSet =
            (SpeciesProteome.ProteinSet) proteinSetCombo.getSelectedItem();
        File proteinFile = proteinSet == null ? null : proteinSet.getFile();
        IdentificationRequest request = new IdentificationRequest(species, null, geneSetName,
            proteinFile);
        request.setThreads(((Number) threadSpinner.getValue()).intValue());
        request.setCutoffMode(modelCutoffRadio.isSelected()
            ? IdentificationRequest.CutoffMode.HMM_CUTOFFS
            : IdentificationRequest.CutoffMode.EVALUE);
        request.setHmmEvalue(parseDouble(hmmEvalueField, 1e-5));
        request.setMinDomainCoverage(parseDouble(domainCoverageField, 0.5));
        request.setRequireCompleteDomain(completeDomainCheck.isSelected());
        request.setBlastMinIdentity(parseDouble(blastIdentityField, 30.0));
        request.setBlastMinQueryCoverage(parseDouble(blastCoverageField, 0.0) / 100.0);
        request.setBlastEvalue(parseDouble(blastEvalueField, 1e-5));
        request.setBlastMaxTargets(((Number) blastMaxTargetsSpinner.getValue()).intValue());
        request.setMergeMode(mergeCombo.getSelectedIndex() == 1
            ? IdentificationRequest.MergeMode.INTERSECTION
            : IdentificationRequest.MergeMode.UNION);
        return request;
    }

    private static void copySettings(IdentificationRequest template, IdentificationRequest request) {
        request.setThreads(template.getThreads());
        request.setCutoffMode(template.getCutoffMode());
        request.setHmmEvalue(template.getHmmEvalue());
        request.setMinDomainCoverage(template.getMinDomainCoverage());
        request.setRequireCompleteDomain(template.isRequireCompleteDomain());
        request.setBlastMinIdentity(template.getBlastMinIdentity());
        request.setBlastMinQueryCoverage(template.getBlastMinQueryCoverage());
        request.setBlastEvalue(template.getBlastEvalue());
        request.setBlastMaxTargets(template.getBlastMaxTargets());
        request.setMergeMode(template.getMergeMode());
    }

    /**
     * Temporary workspace for this dialog, created on first use.
     *
     * <p>Results are exploratory: they live in the system temporary directory and are discarded
     * when the dialog closes. Only an explicit "save as gene set" would write into the genome
     * database.</p>
     */
    private synchronized File workspaceOf(String label) {
        if (workspace == null) {
            workspace = GeneFamilyStorage.newWorkspace(label);
            appendLog("Working files: " + workspace.getAbsolutePath());
        }
        return workspace;
    }

    /**
     * Deletes the temporary workspace once the dialog is gone.
     *
     * <p>The deletion runs on a short background thread with a few retries: a search that was
     * cancelled a moment ago may still hold its output files for a fraction of a second.</p>
     */
    private void discardWorkspaceLater() {
        final File toDelete = workspace;
        workspace = null;
        if (toDelete == null) {
            return;
        }
        Thread cleaner = new Thread(() -> {
            for (int attempt = 0; attempt < 5; attempt++) {
                if (!toDelete.exists()) {
                    return;
                }
                if (GeneFamilyStorage.deleteWorkspace(toDelete)) {
                    return;
                }
                try {
                    Thread.sleep(300L);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            logger.log(Level.FINE, "Temporary workspace left behind: " + toDelete);
        }, "genefamily-workspace-cleaner");
        cleaner.setDaemon(true);
        cleaner.start();
    }

    private void cancelRun() {
        if (control != null) {
            control.cancel();
        }
        if (activeWorker != null && !activeWorker.isDone()) {
            activeWorker.cancel(true);
        }
        statusLabel.setText(I18n.t("dialog.familyIdentify.status.cancelling"));
        appendLog("Cancel requested.");
    }

    /**
     * Writes the ticked members into the genome's gene sets.
     *
     * <p>This is the only action of the module that touches the local database; everything else
     * stays in the temporary workspace.</p>
     */
    private void saveAsGeneSet() {
        if (lastResult == null) {
            return;
        }
        if (lastResult.getSelectedCount() == 0) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.emptySelection"),
                I18n.t("dialog.familyIdentify.title.emptySelection"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        String geneSetName = GeneFamilyStorage.sanitizeFamilyName(
            geneSetNameField.getText().trim());
        if (geneSetName.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.nameRequired"),
                I18n.t("dialog.familyIdentify.title.nameRequired"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        File geneSetDir = species.getGeneSetDir();
        if (geneSetDir == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.noGeneSetDir"),
                I18n.t("dialog.familyIdentify.title.cannotSave"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        File target = new File(geneSetDir, geneSetName + GeneSetSupport.GENE_SET_SUFFIX);
        if (target.exists()) {
            int answer = JOptionPane.showConfirmDialog(this,
                I18n.t("dialog.familyIdentify.message.replaceGeneSet", "name", target.getName()),
                I18n.t("dialog.familyIdentify.title.replaceGeneSet"),
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }
        try {
            FamilyIdentificationService.writeMemberOutputs(lastResult,
                memberTableModel.getCandidates());
            File published = FamilyIdentificationService.publishGeneSet(species, geneSetName,
                lastResult);
            if (speciesManager != null) {
                speciesManager.updateSpecies(species);
            }
            statusLabel.setText(
                I18n.t("dialog.familyIdentify.status.geneSetSaved", "file", published.getName()));
            appendLog("Saved " + lastResult.getSelectedCount() + " member(s) to "
                + published.getAbsolutePath());
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.familyIdentify.message.geneSetSaved", "path", published.getAbsolutePath()),
                I18n.t("dialog.familyIdentify.title.geneSetSaved"), JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            reportFailure(I18n.t("dialog.familyIdentify.error.saveGeneSet"), ex);
        }
    }

    // -------------------------------------------------------------- utilities

    /**
     * Applies the shared dialog chrome now so the layout can be measured at its final sizes.
     *
     * <p>The global styling listener only runs on {@code WINDOW_OPENED}; it skips windows whose
     * root pane already carries the marker, so styling here does not happen twice.</p>
     */
    private void applyKnownStyle() {
        getRootPane().putClientProperty("sgh.dialogStyled", Boolean.TRUE);
        SimpleGenomeHubUi.applyWindowStyle(this);
        validate();
        if (inputScroll != null) {
            Component view = inputScroll.getViewport().getView();
            if (view != null) {
                Dimension content = view.getPreferredSize();
                Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getMaximumWindowBounds();
                int cap = Math.max(280, screen.height - 300);
                int columnWidth = Math.max(330, content.width + 4);
                inputScroll.setPreferredSize(new Dimension(columnWidth,
                    Math.min(content.height + 2, cap)));
                if (inputSplit != null) {
                    inputSplit.setDividerLocation(columnWidth);
                }
            }
        }
    }

    /**
     * Re-measures the input column and grows or shrinks the window to fit it, within the screen.
     *
     * <p>Without this, expanding an advanced section would only produce a scrollbar in a window
     * sized for the collapsed state.</p>
     */
    private void fitToInputs() {
        if (inputScroll == null) {
            return;
        }
        Component view = inputScroll.getViewport().getView();
        if (view == null) {
            return;
        }
        Dimension natural = view.getPreferredSize();
        inputScroll.setPreferredSize(new Dimension(Math.max(330, natural.width + 22),
            natural.height + 2));
        revalidate();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment()
            .getMaximumWindowBounds();
        int capWidth = Math.max(760, screen.width - 60);
        int capHeight = Math.max(520, screen.height - 60);
        Dimension wanted = getPreferredSize();
        int width = Math.min(Math.max(1000, wanted.width), capWidth);
        int height = Math.min(Math.max(600, wanted.height), capHeight);
        setSize(width, height);
        validate();
    }

    private void setRunning(boolean value) {
        this.running = value;
        progressBar.setVisible(value);
        progressBar.setIndeterminate(value);
        progressBar.setString(value ? I18n.t("dialog.familyIdentify.progress.working") : "");
        if (value) {
            statusLabel.setText(I18n.t("dialog.familyIdentify.status.running"));
        }
        updateControlState();
        if (!value) {
            activeWorker = null;
        }
    }

    private void appendLog(String message) {
        if (message == null) {
            return;
        }
        String line = message.trim();
        if (line.isEmpty()) {
            return;
        }
        logArea.append(line);
        logArea.append("\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void reportFailure(String title, Throwable error) {
        String message = error == null
            ? I18n.t("dialog.familyIdentify.message.unknownError") : error.getMessage();
        logger.log(Level.SEVERE, title, error);
        appendLog("ERROR: " + message);
        statusLabel.setText(I18n.t("dialog.familyIdentify.status.failed"));
        JOptionPane.showMessageDialog(this,
            I18n.t("dialog.familyIdentify.message.failure", "title", title, "message", message),
            I18n.t("dialog.familyIdentify.title.error"), JOptionPane.ERROR_MESSAGE);
    }

    private static double parseDouble(JTextField field, double fallback) {
        try {
            return Double.parseDouble(field.getText().trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    // --------------------------------------------------------- table model

    /**
     * Paints the first column as one small square button.
     *
     * <p>A plain component rather than a label, so the button is drawn as a perfect square sized
     * from the cell and centred in it, whatever the row height or the column width becomes. The
     * glyph is a crosshair — the same "position indicator" idea the genome browser uses — which
     * reads as "take me to where this sits" without relying on a font that may be missing.</p>
     *
     * <p>Deliberately a renderer and not a cell editor: the column is an action on the row, so
     * the model keeps no value for it and nothing spurious can be exported later. A hit that has
     * neither coordinates nor an identifier the annotation might know is drawn greyed out, which
     * tells the user at a glance which rows cannot be shown before they click them.</p>
     */
    private static final class GenomeActionRenderer extends JComponent
            implements javax.swing.table.TableCellRenderer {

        private static final Color BORDER = new Color(176, 196, 214);
        private static final Color BORDER_DISABLED = new Color(214, 214, 214);
        private static final Color ACTION = new Color(0, 102, 153);
        private static final Color DISABLED = new Color(150, 150, 150);

        private final MemberTableModel model;

        private boolean usable;
        private Color cellBackground = Color.WHITE;
        private Color glyphColor = ACTION;
        private Color borderColor = BORDER;

        GenomeActionRenderer(MemberTableModel model) {
            this.model = model;
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            FamilyCandidate candidate = row >= 0 && row < model.getRowCount()
                ? model.getCandidates().get(row) : null;
            usable = isLocatable(candidate);
            cellBackground = isSelected ? table.getSelectionBackground() : table.getBackground();
            glyphColor = usable ? ACTION : DISABLED;
            borderColor = usable ? BORDER : BORDER_DISABLED;
            setToolTipText(usable
                ? I18n.t("dialog.familyIdentify.tip.openInBrowser")
                : I18n.t("dialog.familyIdentify.tip.notLocatable"));
            return this;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(cellBackground);
                g.fillRect(0, 0, getWidth(), getHeight());

                int size = Math.max(12, Math.min(getWidth(), getHeight()) - 6);
                int x = (getWidth() - size) / 2;
                int y = (getHeight() - size) / 2;

                g.setColor(Color.WHITE);
                g.fillRoundRect(x, y, size, size, 5, 5);
                g.setColor(borderColor);
                g.drawRoundRect(x, y, size - 1, size - 1, 5, 5);

                g.setColor(glyphColor);
                g.setStroke(new BasicStroke(1.2f));
                int cx = x + size / 2;
                int cy = y + size / 2;
                int radius = Math.max(2, Math.round(size * 0.22f));
                int reach = Math.max(radius + 2, Math.round(size * 0.38f));
                g.drawOval(cx - radius, cy - radius, radius * 2, radius * 2);
                g.drawLine(cx, cy - reach, cx, cy - radius - 1);
                g.drawLine(cx, cy + radius + 1, cx, cy + reach);
                g.drawLine(cx - reach, cy, cx - radius - 1, cy);
                g.drawLine(cx + radius + 1, cy, cx + reach, cy);
            } finally {
                g.dispose();
            }
        }
    }

    /** True when the genome browser has something to jump to for this hit. */
    private static boolean isLocatable(FamilyCandidate candidate) {
        if (candidate == null) {
            return false;
        }
        return candidate.hasCoordinate()
            || !candidate.getGeneId().isEmpty()
            || !candidate.getTranscriptId().isEmpty()
            || !candidate.getRawHitId().isEmpty();
    }

    /** Table model over the merged candidates; the "Use" column is toggled by a click. */
    private static final class MemberTableModel extends AbstractTableModel {

        /** Index of the "Show in Genome" action column, which carries no value. */
        static final int COL_SHOW_IN_GENOME = 0;
        /** Index of the tick box column. */
        static final int COL_USE = 1;

        /**
         * Column order.
         *
         * <p>The action button comes first so it sits immediately before the tick box. Its header
         * is deliberately empty: the button explains itself with a tooltip, and a caption would
         * only widen a column that has to stay a square.</p>
         */
        private static final String[] COLUMNS = {
            "", "Use", "#", "Transcript", "Gene", "Location", "Evidence",
            "HMM E", "Dom. cov.", "Domains", "Ident %", "Blast cov.", "Note"
        };

        private final List<FamilyCandidate> candidates = new ArrayList<>();

        void setCandidates(List<FamilyCandidate> values) {
            candidates.clear();
            if (values != null) {
                candidates.addAll(values);
            }
            fireTableDataChanged();
        }

        List<FamilyCandidate> getCandidates() {
            return candidates;
        }

        @Override
        public int getRowCount() {
            return candidates.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == COL_USE ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return false;
        }

        void toggle(int rowIndex) {
            if (rowIndex < 0 || rowIndex >= candidates.size()) {
                return;
            }
            FamilyCandidate candidate = candidates.get(rowIndex);
            candidate.setSelected(!candidate.isSelected());
            fireTableRowsUpdated(rowIndex, rowIndex);
        }

        void setAllSelected(boolean selected) {
            for (FamilyCandidate candidate : candidates) {
                candidate.setSelected(selected);
            }
            fireTableDataChanged();
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            FamilyCandidate candidate = candidates.get(rowIndex);
            switch (columnIndex) {
                case COL_SHOW_IN_GENOME:
                    // Painted by GenomeActionRenderer; the model carries no value for it.
                    return "";
                case COL_USE:
                    return candidate.isSelected();
                case 2:
                    return String.valueOf(rowIndex + 1);
                case 3:
                    return candidate.getTranscriptId();
                case 4:
                    return candidate.getGeneId();
                case 5:
                    return candidate.getLocationLabel();
                case 6:
                    return candidate.getEvidence().getLabel();
                case 7:
                    return candidate.getBestDomain() == null ? ""
                        : format(candidate.getBestDomain().getFullEvalue());
                case 8:
                    return candidate.getBestDomain() == null ? ""
                        : String.format("%.2f", candidate.getDomainCoverage());
                case 9:
                    return candidate.getBestDomain() == null ? ""
                        : String.valueOf(candidate.getDomainCount());
                case 10:
                    return candidate.getBestBlast() == null ? ""
                        : String.format("%.1f", candidate.getIdentityPercent());
                case 11:
                    return candidate.getBestBlast() == null ? ""
                        : String.format("%.0f%%", candidate.getBlastQueryCoverage() * 100.0);
                case 12:
                    return candidate.getNote();
                default:
                    return "";
            }
        }

        private static String format(double value) {
            if (Double.isNaN(value)) {
                return "";
            }
            if (value == 0.0) {
                return "0";
            }
            double abs = Math.abs(value);
            if (abs < 1e-3 || abs >= 1e6) {
                return String.format("%.1e", value);
            }
            return String.format("%.3g", value);
        }
    }
}
