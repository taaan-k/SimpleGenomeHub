/*
 * Species Tree Panel
 */
package simplegenomehub.gui;

import simplegenomehub.blast.BlastConfig;
import simplegenomehub.genomebrowser.GenomeBrowserFrame;
import simplegenomehub.i18n.I18n;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.model.SpeciesManager;
import simplegenomehub.population.fst.FST1JieMian1;
import simplegenomehub.population.fst.FSTRunInfo;
import simplegenomehub.population.fst.PopulationFstViewer;
import simplegenomehub.population.fst.ResultDirectoryScanner;
import simplegenomehub.util.fileio.DemoGeneSetGenerator;
import simplegenomehub.util.fileio.DualSyntenyPlotLauncher;
import simplegenomehub.util.NewResultTracker;
import simplegenomehub.util.SpeciesDataEvents;
import simplegenomehub.util.fileio.SetNoteSupport;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.text.SimpleDateFormat;

/**
 * Tree view panel for displaying species in hierarchical format
 * Supports selection, context menu, and drag-drop operations
 * 
 * @author SimpleGenomeHub
 */
public class SpeciesTreePanel extends JPanel {

    private static final SimpleDateFormat NODE_TIME_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm");
    
    private SpeciesManager speciesManager;
    private JTree speciesTree;
    private DefaultTreeModel treeModel;
    private DefaultMutableTreeNode rootNode;
    private List<SelectionListener> selectionListeners;
    private List<SpeciesInfo> filteredSpecies; // For search results
    private JTextField genomeSearchField;
    private JPopupMenu genomeSearchPopup;
    private JList<SpeciesInfo> genomeSearchList;
    private JScrollPane genomeSearchScroll;
    private DefaultListModel<SpeciesInfo> genomeSearchModel;
    private boolean updatingGenomeSearch;
    private Runnable refreshAction;
    private Runnable configurationAction;
    private Runnable importGenomeAction;
    private final NewResultTracker newResultTracker;
    private final Set<DefaultMutableTreeNode> newResultAncestors = new HashSet<>();
    private final SpeciesDataEvents.Listener dataChangeListener;
    private final AtomicBoolean refreshScheduled = new AtomicBoolean();

    // Widgets whose text is rebuilt when the language changes.
    private JLabel titleLabel;
    private JLabel searchLabel;
    private JButton configButton;
    private JButton importGenomeButton;
    private JButton refreshButton;
    private JButton editButton;
    private JButton deleteButton;
    private JButton exportButton;
    
    /**
     * Selection listener interface
     */
    public interface SelectionListener {
        void onSpeciesSelected(SpeciesInfo species);
    }

    public enum SelectionKind {
        NONE,
        FUNCTIONAL_ANNOTATION,
        EXPRESSION_FILE,
        POPULATION_VCF_FILE,
        POPULATION_FST_RESULT,
        ADVANCE_CIRCOS_RESULT,
        GENOME_COMPARE_RESULT,
        MULTIPLE_SYNTENY_RESULT,
        GENE_SET_FILE
    }

    public static final class SelectionContext {
        private final SpeciesInfo species;
        private final File selectedFile;
        private final SelectionKind selectionKind;

        /** Built by the tree for the selected node; package visible so the panels/tests can pass one on. */
        SelectionContext(SpeciesInfo species, File selectedFile, SelectionKind selectionKind) {
            this.species = species;
            this.selectedFile = selectedFile;
            this.selectionKind = selectionKind == null ? SelectionKind.NONE : selectionKind;
        }

        public SpeciesInfo getSpecies() {
            return species;
        }

        public File getSelectedFile() {
            return selectedFile;
        }

        public SelectionKind getSelectionKind() {
            return selectionKind;
        }
    }
    
    /**
     * Constructor
     */
    public SpeciesTreePanel(SpeciesManager speciesManager) {
        this.speciesManager = speciesManager;
        this.selectionListeners = new ArrayList<>();
        this.newResultTracker = NewResultTracker.forCurrentUser();
        
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        buildTree();
        refreshGenomeSearchOptions();

        dataChangeListener = this::scheduleDataRefresh;
        SpeciesDataEvents.addListener(dataChangeListener);
    }

    private void scheduleDataRefresh() {
        if (refreshScheduled.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                refreshScheduled.set(false);
                refreshTree();
            });
        }
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        rootNode = new DefaultMutableTreeNode(I18n.t("speciesTree.root"));
        treeModel = new DefaultTreeModel(rootNode);
        speciesTree = new JTree(treeModel);
        
        // Configure tree appearance
        speciesTree.setRootVisible(true);
        speciesTree.setShowsRootHandles(true);
        speciesTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        speciesTree.setRowHeight(24);
        speciesTree.setBackground(Color.WHITE);
        speciesTree.setBorder(SimpleGenomeHubUi.createInnerPadding(6, 6, 6, 6));
        
        // Set custom cell renderer
        speciesTree.setCellRenderer(new SpeciesTreeCellRenderer());
        
        // Expand root by default
        speciesTree.expandRow(0);
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setOpaque(false);
        setLayout(new BorderLayout());

        SimpleGenomeHubUi.RoundedPanel cardPanel = new SimpleGenomeHubUi.RoundedPanel(
            new BorderLayout(0, 0),
            new Color(233, 242, 252),
            new Color(202, 218, 236),
            28
        );
        cardPanel.setBorder(SimpleGenomeHubUi.createInnerPadding(14, 14, 14, 14));

        JPanel headerPanel = new JPanel(new BorderLayout(0, 10));
        headerPanel.setOpaque(false);
        headerPanel.setBorder(SimpleGenomeHubUi.createInnerPadding(2, 4, 12, 4));

        titleLabel = new JLabel(I18n.t("speciesTree.title"));
        titleLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_18);
        titleLabel.setForeground(SimpleGenomeHubUi.TITLE_BLUE);
        headerPanel.add(titleLabel, BorderLayout.WEST);

        configButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesTree.button.config"), new Dimension(96, 34));
        configButton.addActionListener(e -> triggerConfiguration());

        importGenomeButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesTree.button.importGenome"), new Dimension(172, 34));
        importGenomeButton.addActionListener(e -> triggerImportGenome());

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actionPanel.setOpaque(false);
        actionPanel.add(configButton);
        actionPanel.add(importGenomeButton);
        headerPanel.add(actionPanel, BorderLayout.SOUTH);

        cardPanel.add(headerPanel, BorderLayout.NORTH);

        JScrollPane scrollPane = new JScrollPane(speciesTree);
        scrollPane.setPreferredSize(new Dimension(280, 400));
        scrollPane.setBorder(BorderFactory.createLineBorder(new Color(224, 233, 244)));
        scrollPane.getViewport().setBackground(Color.WHITE);
        scrollPane.setOpaque(false);
        ModernScrollBarStyle.applyTo(scrollPane);

        JPanel contentPanel = new JPanel(new BorderLayout());
        contentPanel.setOpaque(true);
        contentPanel.setBackground(Color.WHITE);
        contentPanel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(220, 230, 242)),
            SimpleGenomeHubUi.createInnerPadding(12, 12, 12, 12)
        ));
        contentPanel.add(scrollPane, BorderLayout.CENTER);

        cardPanel.add(contentPanel, BorderLayout.CENTER);

        JPanel toolPanel = createToolPanel();
        toolPanel.setBorder(SimpleGenomeHubUi.createInnerPadding(12, 0, 0, 0));
        cardPanel.add(toolPanel, BorderLayout.SOUTH);

        setLayout(new BorderLayout(0, 8));
        add(createGenomeSearchPanel(), BorderLayout.NORTH);
        add(cardPanel, BorderLayout.CENTER);
    }
    
    /**
     * Create tool panel with action buttons
     */
    private JPanel createToolPanel() {
        JPanel panel = new JPanel(new GridLayout(1, 4, 8, 0));
        panel.setOpaque(false);

        Dimension buttonSize = new Dimension(72, 34);
        refreshButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesTree.button.refresh"), buttonSize);
        editButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesTree.button.edit"), buttonSize);
        deleteButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesTree.button.delete"), buttonSize);
        exportButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesTree.button.export"), buttonSize);

        refreshButton.addActionListener(e -> triggerRefresh());
        editButton.addActionListener(e -> editSelectedSpecies());
        deleteButton.addActionListener(e -> deleteSelectedSpecies());
        exportButton.addActionListener(e -> openExportDialog());

        panel.add(refreshButton);
        panel.add(editButton);
        panel.add(deleteButton);
        panel.add(exportButton);

        return panel;
    }

    public void setRefreshAction(Runnable refreshAction) {
        this.refreshAction = refreshAction;
    }

    public void setConfigurationAction(Runnable configurationAction) {
        this.configurationAction = configurationAction;
    }

    public void setImportGenomeAction(Runnable importGenomeAction) {
        this.importGenomeAction = importGenomeAction;
    }

    private void triggerRefresh() {
        if (refreshAction != null) {
            refreshAction.run();
            return;
        }
        refreshTree();
    }

    private void triggerConfiguration() {
        if (configurationAction != null) {
            configurationAction.run();
        }
    }

    private void triggerImportGenome() {
        if (importGenomeAction != null) {
            importGenomeAction.run();
        }
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        // Tree selection listener
        speciesTree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) speciesTree.getLastSelectedPathComponent();
            SpeciesInfo species = getSpeciesFromNode(node);
            if (species != null) {
                notifySelectionListeners(species);
            } else {
                notifySelectionListeners(null);
            }
        });
        
        // Double-click listener
        speciesTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    markResultNodeSeen(e);
                } else if (SwingUtilities.isRightMouseButton(e)) {
                    showContextMenu(e);
                }
            }
        });
    }
    
    /**
     * Build the species tree
     */
    private void buildTree() {
        TreeViewState viewState = captureTreeViewState();
        rootNode.removeAllChildren();
        
        // Use filtered species if available, otherwise use all species
        List<SpeciesInfo> allSpecies = filteredSpecies != null ? filteredSpecies : speciesManager.getAllSpecies();
        
        // Group species by name for better organization
        java.util.Map<String, java.util.List<SpeciesInfo>> speciesGroups = new java.util.HashMap<>();
        
        for (SpeciesInfo species : allSpecies) {
            speciesGroups.computeIfAbsent(species.getSpeciesName(), k -> new ArrayList<>()).add(species);
        }
        
        // Add grouped species to tree
        for (java.util.Map.Entry<String, java.util.List<SpeciesInfo>> entry : speciesGroups.entrySet()) {
            String speciesName = entry.getKey();
            java.util.List<SpeciesInfo> versions = entry.getValue();
            
            if (versions.size() == 1) {
                // Single version - add directly
                SpeciesTreeNode speciesNode = new SpeciesTreeNode(versions.get(0));
                addSpeciesChildren(speciesNode, versions.get(0));
                rootNode.add(speciesNode);
            } else {
                // Multiple versions - create group node
                DefaultMutableTreeNode groupNode = new DefaultMutableTreeNode(
                    I18n.t("speciesTree.versionGroup", "name", speciesName, "count", versions.size()));
                
                // Sort versions
                versions.sort((s1, s2) -> s1.getVersion().compareToIgnoreCase(s2.getVersion()));
                
                for (SpeciesInfo species : versions) {
                    SpeciesTreeNode versionNode = new SpeciesTreeNode(species);
                    addSpeciesChildren(versionNode, species);
                    groupNode.add(versionNode);
                }
                
                rootNode.add(groupNode);
            }
        }
        
        treeModel.reload();

        // Update root node display
        String rootTitle = filteredSpecies != null
            ? I18n.t("speciesTree.searchResults", "count", allSpecies.size())
            : I18n.t("speciesTree.rootWithCount", "count", allSpecies.size());
        rootNode.setUserObject(rootTitle);
        treeModel.nodeChanged(rootNode);

        speciesTree.expandRow(0);
        if (filteredSpecies == null) {
            refreshNewResults();
        } else {
            // A search filter temporarily hides some species; pruning the tracker now would
            // make their results look new again when the filter is cleared.
            rebuildNewResultAncestors();
        }

        restoreTreeViewState(viewState);
    }
    
    /**
     * Refresh the tree
     */
    public void refreshTree() {
        refreshGenomeSearchOptions();
        buildTree();
    }

    /** Recomputes which result leaves are new and which parents must show the red dot. */
    private void refreshNewResults() {
        List<File> resultPaths = new ArrayList<>();
        collectTrackedResultFiles(rootNode, resultPaths);
        newResultTracker.refresh(resultPaths);
        rebuildNewResultAncestors();
        speciesTree.repaint();
    }

    private void collectTrackedResultFiles(DefaultMutableTreeNode node, List<File> resultPaths) {
        if (node == null) {
            return;
        }
        Object userObject = node.getUserObject();
        if (userObject instanceof TreeFileNodeData) {
            TreeFileNodeData data = (TreeFileNodeData) userObject;
            if (data.isTrackedResult() && data.getFile() != null) {
                resultPaths.add(data.getFile());
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectTrackedResultFiles((DefaultMutableTreeNode) node.getChildAt(i), resultPaths);
        }
    }

    private void rebuildNewResultAncestors() {
        newResultAncestors.clear();
        collectNewResultAncestors(rootNode);
    }

    private void collectNewResultAncestors(DefaultMutableTreeNode node) {
        if (node == null) {
            return;
        }
        if (isNewTrackedResult(node)) {
            Object[] path = node.getPath();
            for (int i = 0; i < path.length - 1; i++) {
                DefaultMutableTreeNode ancestor = (DefaultMutableTreeNode) path[i];
                if (ancestor != rootNode) {
                    newResultAncestors.add(ancestor);
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectNewResultAncestors((DefaultMutableTreeNode) node.getChildAt(i));
        }
    }

    private boolean isNewTrackedResult(DefaultMutableTreeNode node) {
        if (node == null || !(node.getUserObject() instanceof TreeFileNodeData)) {
            return false;
        }
        TreeFileNodeData data = (TreeFileNodeData) node.getUserObject();
        return data.isTrackedResult()
            && data.getFile() != null
            && newResultTracker.isNew(data.getFile());
    }

    /** A left click on a result leaf acknowledges it; clicking a parent does not clear children. */
    private void markResultNodeSeen(MouseEvent event) {
        TreePath path = speciesTree.getPathForLocation(event.getX(), event.getY());
        if (path == null) {
            return;
        }
        Object last = path.getLastPathComponent();
        if (!(last instanceof DefaultMutableTreeNode)) {
            return;
        }
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) last;
        if (!isNewTrackedResult(node)) {
            return;
        }
        TreeFileNodeData data = (TreeFileNodeData) node.getUserObject();
        newResultTracker.markSeen(data.getFile());
        rebuildNewResultAncestors();
        treeModel.nodeChanged(node);
        speciesTree.repaint();
    }

    private TreeViewState captureTreeViewState() {
        TreeViewState state = new TreeViewState();
        int rows = speciesTree.getRowCount();
        for (int row = 0; row < rows; row++) {
            TreePath path = speciesTree.getPathForRow(row);
            if (path == null) {
                continue;
            }
            if (speciesTree.isExpanded(path)) {
                state.expanded.add(pathSignatures(path));
            }
            if (speciesTree.isPathSelected(path)) {
                state.selected = pathSignatures(path);
            }
        }
        return state;
    }

    private List<String> pathSignatures(TreePath path) {
        List<String> signatures = new ArrayList<>();
        for (Object component : path.getPath()) {
            signatures.add(nodeSignature((DefaultMutableTreeNode) component));
        }
        return signatures;
    }

    private static String nodeSignature(DefaultMutableTreeNode node) {
        if (node == null || node.getParent() == null) {
            return "root";
        }
        Object userObject = node.getUserObject();
        if (userObject instanceof SpeciesInfo) {
            return "species:" + ((SpeciesInfo) userObject).getSpeciesDirectoryName();
        }
        if (userObject instanceof TreeSectionNodeData) {
            TreeSectionNodeData data = (TreeSectionNodeData) userObject;
            File directory = data.getDirectory();
            return "section:" + (directory != null ? directory.getAbsolutePath() : data.toString());
        }
        if (userObject instanceof TreeFileNodeData) {
            TreeFileNodeData data = (TreeFileNodeData) userObject;
            File file = data.getFile();
            return "file:" + (file != null ? file.getAbsolutePath() : data.getDisplayText());
        }
        return "text:" + String.valueOf(userObject);
    }

    private void restoreTreeViewState(TreeViewState state) {
        if (state == null) {
            return;
        }
        for (List<String> signatures : state.expanded) {
            TreePath path = findPathBySignatures(signatures);
            if (path != null) {
                speciesTree.expandPath(path);
            }
        }
        if (state.selected != null) {
            TreePath path = findPathBySignatures(state.selected);
            if (path != null) {
                speciesTree.setSelectionPath(path);
            }
        }
    }

    private TreePath findPathBySignatures(List<String> signatures) {
        if (signatures == null || signatures.isEmpty() || !"root".equals(signatures.get(0))) {
            return null;
        }
        TreePath path = new TreePath(rootNode);
        for (int i = 1; i < signatures.size(); i++) {
            DefaultMutableTreeNode current = (DefaultMutableTreeNode) path.getLastPathComponent();
            DefaultMutableTreeNode match = null;
            for (int childIndex = 0; childIndex < current.getChildCount(); childIndex++) {
                DefaultMutableTreeNode child = (DefaultMutableTreeNode) current.getChildAt(childIndex);
                if (signatures.get(i).equals(nodeSignature(child))) {
                    match = child;
                    break;
                }
            }
            if (match == null) {
                return null;
            }
            path = path.pathByAddingChild(match);
        }
        return path;
    }

    private static final class TreeViewState {
        private final List<List<String>> expanded = new ArrayList<>();
        private List<String> selected;
    }

    /** Redraws the text of this long-lived panel after a language switch. */
    public void applyLanguage() {
        if (titleLabel != null) {
            titleLabel.setText(I18n.t("speciesTree.title"));
        }
        if (searchLabel != null) {
            searchLabel.setText(I18n.t("speciesTree.search"));
        }
        if (genomeSearchField != null) {
            genomeSearchField.setToolTipText(I18n.t("speciesTree.searchTip"));
        }
        if (configButton != null) {
            configButton.setText(I18n.t("speciesTree.button.config"));
        }
        if (importGenomeButton != null) {
            importGenomeButton.setText(I18n.t("speciesTree.button.importGenome"));
        }
        if (refreshButton != null) {
            refreshButton.setText(I18n.t("speciesTree.button.refresh"));
        }
        if (editButton != null) {
            editButton.setText(I18n.t("speciesTree.button.edit"));
        }
        if (deleteButton != null) {
            deleteButton.setText(I18n.t("speciesTree.button.delete"));
        }
        if (exportButton != null) {
            exportButton.setText(I18n.t("speciesTree.button.export"));
        }
        buildTree();
        revalidate();
        repaint();
    }
    
    /**
     * Set filtered species for search results
     */
    public void setFilteredSpecies(List<SpeciesInfo> filteredSpecies) {
        this.filteredSpecies = filteredSpecies;
        buildTree();
    }
    
    /**
     * Clear search filter and show all species
     */
    public void clearFilter() {
        this.filteredSpecies = null;
        buildTree();
    }

    private JPanel createGenomeSearchPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 0));
        panel.setOpaque(false);
        panel.setBorder(SimpleGenomeHubUi.createInnerPadding(0, 4, 8, 4));

        searchLabel = new JLabel(I18n.t("speciesTree.search"));
        searchLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_PLAIN_12);
        searchLabel.setForeground(new Color(70, 90, 115));

        genomeSearchField = new JTextField();
        genomeSearchField.setToolTipText(I18n.t("speciesTree.searchTip"));
        genomeSearchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                scheduleGenomeSearchUpdate();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                scheduleGenomeSearchUpdate();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                scheduleGenomeSearchUpdate();
            }
        });
        genomeSearchField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_DOWN:
                        moveGenomeSearchSelection(1);
                        e.consume();
                        break;
                    case KeyEvent.VK_UP:
                        moveGenomeSearchSelection(-1);
                        e.consume();
                        break;
                    case KeyEvent.VK_ENTER:
                        acceptGenomeSearchSelection();
                        e.consume();
                        break;
                    case KeyEvent.VK_ESCAPE:
                        hideGenomeSearchPopup();
                        e.consume();
                        break;
                    default:
                        break;
                }
            }
        });

        genomeSearchModel = new DefaultListModel<>();
        genomeSearchList = new JList<>(genomeSearchModel);
        genomeSearchList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        genomeSearchList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof SpeciesInfo) {
                    setText(((SpeciesInfo) value).getDisplayName());
                }
                return this;
            }
        });
        genomeSearchList.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.getClickCount() == 1) {
                    acceptGenomeSearchSelection();
                }
            }
        });

        genomeSearchList.setFixedCellHeight(22);
        genomeSearchScroll = new JScrollPane(genomeSearchList);
        genomeSearchScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        genomeSearchScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        genomeSearchScroll.setBorder(BorderFactory.createLineBorder(new Color(202, 218, 236)));

        genomeSearchPopup = new JPopupMenu();
        genomeSearchPopup.setFocusable(false);
        genomeSearchPopup.setLayout(new BorderLayout());
        genomeSearchPopup.add(genomeSearchScroll, BorderLayout.CENTER);

        panel.add(searchLabel, BorderLayout.WEST);
        panel.add(genomeSearchField, BorderLayout.CENTER);
        return panel;
    }

    private void scheduleGenomeSearchUpdate() {
        if (updatingGenomeSearch) {
            return;
        }
        SwingUtilities.invokeLater(this::updateGenomeSearchSuggestions);
    }

    private void updateGenomeSearchSuggestions() {
        if (genomeSearchField == null || genomeSearchModel == null) {
            return;
        }
        if (!genomeSearchField.isShowing() || !genomeSearchField.hasFocus()) {
            hideGenomeSearchPopup();
            return;
        }

        String typed = genomeSearchField.getText();
        String normalized = typed == null ? "" : typed.trim().toLowerCase(Locale.ROOT);
        List<SpeciesInfo> matches = new ArrayList<>();
        for (SpeciesInfo species : speciesManager.getAllSpecies()) {
            String label = species.getDisplayName();
            if (normalized.isEmpty()
                    || (label != null && label.toLowerCase(Locale.ROOT).contains(normalized))) {
                matches.add(species);
            }
        }
        matches.sort(Comparator.comparing(
            (SpeciesInfo species) -> species.getDisplayName() == null ? "" : species.getDisplayName(),
            String.CASE_INSENSITIVE_ORDER));

        updatingGenomeSearch = true;
        try {
            genomeSearchModel.clear();
            for (SpeciesInfo species : matches) {
                genomeSearchModel.addElement(species);
            }
        } finally {
            updatingGenomeSearch = false;
        }

        if (genomeSearchModel.isEmpty()) {
            hideGenomeSearchPopup();
            return;
        }
        showGenomeSearchPopup();
    }

    private void showGenomeSearchPopup() {
        if (genomeSearchPopup == null || genomeSearchField == null || genomeSearchModel == null) {
            return;
        }
        int rowHeight = 22;
        int maxVisibleRows = 4;
        int maxPopupWidth = 640;
        int total = genomeSearchModel.getSize();
        int rows = Math.max(1, Math.min(total, maxVisibleRows));
        genomeSearchList.setFixedCellHeight(rowHeight);
        genomeSearchList.setVisibleRowCount(rows);

        int contentWidth = measureGenomeListContentWidth();
        int width = Math.max(Math.max(genomeSearchField.getWidth(), 280), Math.min(contentWidth + 28, maxPopupWidth));

        int height = rows * rowHeight + 8;
        if (contentWidth + 28 > maxPopupWidth) {
            height += 18;
        }

        genomeSearchPopup.setPopupSize(width, height);
        genomeSearchPopup.setPreferredSize(new Dimension(width, height));
        if (genomeSearchPopup.isVisible()) {
            genomeSearchPopup.setSize(width, height);
            genomeSearchPopup.validate();
            genomeSearchPopup.repaint();
        } else {
            genomeSearchPopup.show(genomeSearchField, 0, genomeSearchField.getHeight());
        }
        if (genomeSearchList.getSelectedIndex() < 0 && total > 0) {
            genomeSearchList.setSelectedIndex(0);
        }
    }

    private int measureGenomeListContentWidth() {
        if (genomeSearchList == null || genomeSearchModel == null) {
            return 0;
        }
        int width = 0;
        ListCellRenderer<? super SpeciesInfo> renderer = genomeSearchList.getCellRenderer();
        for (int i = 0; i < genomeSearchModel.getSize(); i++) {
            Component cell = renderer.getListCellRendererComponent(
                genomeSearchList, genomeSearchModel.get(i), i, false, false);
            width = Math.max(width, cell.getPreferredSize().width);
        }
        return width;
    }

    private void hideGenomeSearchPopup() {
        if (genomeSearchPopup != null && genomeSearchPopup.isVisible()) {
            genomeSearchPopup.setVisible(false);
        }
    }

    private void moveGenomeSearchSelection(int delta) {
        if (genomeSearchModel == null || genomeSearchModel.isEmpty()) {
            return;
        }
        int index = genomeSearchList.getSelectedIndex() + delta;
        index = Math.max(0, Math.min(genomeSearchModel.getSize() - 1, index));
        genomeSearchList.setSelectedIndex(index);
        genomeSearchList.ensureIndexIsVisible(index);
    }

    private void acceptGenomeSearchSelection() {
        SpeciesInfo selected = genomeSearchList == null ? null : genomeSearchList.getSelectedValue();
        if (selected == null && genomeSearchModel != null && !genomeSearchModel.isEmpty()) {
            selected = genomeSearchModel.getElementAt(0);
        }
        if (selected == null) {
            return;
        }
        hideGenomeSearchPopup();
        updatingGenomeSearch = true;
        try {
            genomeSearchField.setText(selected.getDisplayName());
        } finally {
            updatingGenomeSearch = false;
        }
        selectSpecies(selected);
        genomeSearchField.transferFocus();
    }

    private void refreshGenomeSearchOptions() {
        hideGenomeSearchPopup();
    }

    /**
     * Add selection listener
     */
    public void addSelectionListener(SelectionListener listener) {
        selectionListeners.add(listener);
    }
    
    /**
     * Remove selection listener
     */
    public void removeSelectionListener(SelectionListener listener) {
        selectionListeners.remove(listener);
    }
    
    /**
     * Notify selection listeners
     */
    private void notifySelectionListeners(SpeciesInfo species) {
        for (SelectionListener listener : selectionListeners) {
            listener.onSpeciesSelected(species);
        }
    }
    
    /**
     * Get currently selected species
     */
    public SpeciesInfo getSelectedSpecies() {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) speciesTree.getLastSelectedPathComponent();
        return getSpeciesFromNode(node);
    }

    public SelectionContext getCurrentSelectionContext() {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) speciesTree.getLastSelectedPathComponent();
        return buildSelectionContext(node);
    }
    
    /**
     * Edit selected species
     */
    private void editSelectedSpecies() {
        SpeciesInfo selected = getSelectedSpecies();
        if (selected != null) {
            SpeciesEditDialog dialog = new SpeciesEditDialog(
                SwingUtilities.getWindowAncestor(this), selected, speciesManager);
            dialog.setVisible(true);
        }
    }
    
    /**
     * Delete selected species
     */
    private void deleteSelectedSpecies() {
        DefaultMutableTreeNode selectedNode = (DefaultMutableTreeNode) speciesTree.getLastSelectedPathComponent();
        if (selectedNode == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.nothingSelected"),
                I18n.t("speciesTree.dialogTitle.nothingSelected"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        Object userObject = selectedNode.getUserObject();
        if (userObject instanceof TreeFileNodeData) {
            deleteSelectedFileNode((TreeFileNodeData) userObject);
            return;
        }
        if (userObject instanceof TreeSectionNodeData) {
            deleteSelectedSectionNode((TreeSectionNodeData) userObject);
            return;
        }

        SpeciesInfo selected = getSpeciesFromNode(selectedNode);
        if (selected != null) {
            int result = JOptionPane.showConfirmDialog(this,
                I18n.t("speciesTree.message.confirmDeleteSpecies",
                    "name", selected.getSpeciesDirectoryName()),
                I18n.t("speciesTree.dialogTitle.confirmDeletion"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
                
            if (result == JOptionPane.YES_OPTION) {
                boolean success = speciesManager.removeSpeciesWithoutConfirmation(
                    selected.getSpeciesName(), selected.getVersion());
                if (!success) {
                    JOptionPane.showMessageDialog(this,
                        I18n.t("speciesTree.message.deleteFailed"),
                        I18n.t("speciesTree.dialogTitle.deletionFailed"),
                        JOptionPane.ERROR_MESSAGE);
                }
            }
            return;
        }

        JOptionPane.showMessageDialog(this,
            I18n.t("speciesTree.message.notDeletable"),
            I18n.t("speciesTree.dialogTitle.deleteNotAvailable"),
            JOptionPane.INFORMATION_MESSAGE);
    }
    
    /**
     * Open the export dialog for all available species.
     * The species currently selected in the tree is used only as the
     * dialog's initial selection.
     */
    private void openExportDialog() {
        List<SpeciesInfo> availableSpecies = speciesManager.getAllSpecies();
        if (availableSpecies.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.noSpeciesToExport"),
                I18n.t("speciesTree.dialogTitle.noSpeciesAvailable"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        SpeciesInfo selected = getSelectedSpecies();
        ExportDialog dialog = new ExportDialog(
            SwingUtilities.getWindowAncestor(this),
            availableSpecies,
            selected
        );
        dialog.setVisible(true);
    }

    private void openGenomeBrowser(DefaultMutableTreeNode node) {
        SpeciesInfo species = getSpeciesFromNode(node);
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.genomeUnitMissing"),
                I18n.t("speciesTree.dialogTitle.genomeBrowser"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        File genome = species.getGenomeFile();
        if (genome == null || !genome.isFile()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.genomeFileMissing"),
                I18n.t("speciesTree.dialogTitle.genomeBrowser"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        File annotation = species.getAnnotationFile();
        if (annotation != null && !annotation.isFile()) {
            annotation = null;
        }
        String title = I18n.t("speciesTree.browserTitle",
            "name", species.getSpeciesName(), "version", species.getVersion());
        GenomeBrowserFrame.open(SwingUtilities.getWindowAncestor(this), genome, annotation, title,
            species, speciesManager);
    }

    private void openSelectedSpeciesDirectory() {
        SpeciesInfo selected = getSelectedSpecies();
        if (selected != null && selected.getSpeciesDir() != null) {
            try {
                Desktop.getDesktop().open(selected.getSpeciesDir());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this,
                    I18n.t("speciesTree.message.openDirectoryFailed", "error", ex.getMessage()),
                    I18n.t("speciesTree.dialogTitle.openDirectoryFailed"),
                    JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    /**
     * Show context menu
     */
    private void showContextMenu(MouseEvent e) {
        TreePath path = speciesTree.getPathForLocation(e.getX(), e.getY());
        if (path != null) {
            speciesTree.setSelectionPath(path);
            
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
            Object userObject = node.getUserObject();
            if (userObject instanceof TreeFileNodeData) {
                TreeFileNodeData data = (TreeFileNodeData) userObject;

                JPopupMenu contextMenu = new JPopupMenu();
                if (data.isGeneSetFile()) {
                    boolean isRegionSet =
                        GeneSetFileSupport.detectSetKind(data.getFile()) == GeneSetFileSupport.SetKind.REGION;
                    JMenuItem openFilePathItem = new JMenuItem(I18n.t("speciesTree.menu.openFilePath"));
                    JMenuItem editItem = new JMenuItem(I18n.t("speciesTree.menu.edit"));
                    JMenuItem runRegionSequenceBlastItem = new JMenuItem(I18n.t("speciesTree.menu.runRegionSequenceBlast"));
                    JMenuItem runTranscriptBlastItem = new JMenuItem(I18n.t("speciesTree.menu.runTranscriptBlast"));
                    JMenuItem runCdsBlastItem = new JMenuItem(I18n.t("speciesTree.menu.runCdsBlast"));
                    JMenuItem runProteinBlastItem = new JMenuItem(I18n.t("speciesTree.menu.runProteinBlast"));
                    JMenuItem deleteItem = new JMenuItem(I18n.t("speciesTree.menu.delete"));

                    openFilePathItem.addActionListener(ev -> openTreeNodeDirectory(data));
                    editItem.addActionListener(ev -> editGeneSetFile(node, data));
                    runRegionSequenceBlastItem.addActionListener(ev -> runRegionSequenceBlast(node, data));
                    runTranscriptBlastItem.addActionListener(ev ->
                        runSetBlast(node, data, BlastConfig.SequenceType.TRANSCRIPT));
                    runCdsBlastItem.addActionListener(ev ->
                        runSetBlast(node, data, BlastConfig.SequenceType.CDS));
                    runProteinBlastItem.addActionListener(ev ->
                        runSetBlast(node, data, BlastConfig.SequenceType.PROTEIN));
                    deleteItem.addActionListener(ev -> deleteSelectedSpecies());

                    contextMenu.add(openFilePathItem);
                    contextMenu.add(editItem);
                    if (isRegionSet) {
                        contextMenu.add(runRegionSequenceBlastItem);
                    }
                    contextMenu.add(runTranscriptBlastItem);
                    contextMenu.add(runCdsBlastItem);
                    contextMenu.add(runProteinBlastItem);
                    contextMenu.addSeparator();
                    contextMenu.add(deleteItem);
                    SimpleGenomeHubUi.stylePopupMenu(contextMenu);
                    contextMenu.show(speciesTree, e.getX(), e.getY());
                    return;
                }

                JMenuItem openDirectoryItem = new JMenuItem(I18n.t("speciesTree.menu.openDirectory"));
                if (data.isAdvanceCircosProject()) {
                    JMenuItem openWithAdvanceCircosItem = new JMenuItem(I18n.t("speciesTree.menu.openWithAdvanceCircos"));
                    openWithAdvanceCircosItem.addActionListener(ev -> openWithAdvanceCircos(data));
                    contextMenu.add(openWithAdvanceCircosItem);
                }
                if (data.isMultipleSyntenyProject()) {
                    JMenuItem openWithMultipleSyntenyItem = new JMenuItem(I18n.t("speciesTree.menu.openWithMultipleSynteny"));
                    openWithMultipleSyntenyItem.addActionListener(ev -> openWithMultipleSyntenyViewer(data));
                    contextMenu.add(openWithMultipleSyntenyItem);
                }
                if (data.isGenomeCompareProject()) {
                    JMenuItem openWithDualSyntenyPlotItem = new JMenuItem(I18n.t("speciesTree.menu.openWithDualSyntenyPlot"));
                    openWithDualSyntenyPlotItem.addActionListener(ev -> openWithDualSyntenyPlot(data));
                    contextMenu.add(openWithDualSyntenyPlotItem);
                }
                if (data.isFstResultFolder()) {
                    JMenuItem openFstResultsItem = new JMenuItem(I18n.t("speciesTree.menu.openFstResults"));
                    openFstResultsItem.addActionListener(ev -> openFstResults(data));
                    contextMenu.add(openFstResultsItem);
                }
                if (isFstRunNode(node, data, getSpeciesFromNode(node))) {
                    JMenuItem openStrategyItem = new JMenuItem(I18n.t("speciesTree.menu.openComparisonStrategy"));
                    openStrategyItem.setToolTipText(I18n.t("speciesTree.menu.openComparisonStrategyTip"));
                    openStrategyItem.addActionListener(ev -> openFstComparisonStrategy(node, data));
                    contextMenu.add(openStrategyItem);
                }
                JMenuItem deleteItem = new JMenuItem(I18n.t(data.isDirectory()
                    ? "speciesTree.menu.deleteFolder" : "speciesTree.menu.deleteFile"));
                openDirectoryItem.addActionListener(ev -> openTreeNodeDirectory(data));
                if (contextMenu.getComponentCount() > 0) {
                    contextMenu.addSeparator();
                }
                contextMenu.add(openDirectoryItem);
                contextMenu.addSeparator();
                deleteItem.addActionListener(ev -> deleteSelectedSpecies());
                contextMenu.add(deleteItem);
                SimpleGenomeHubUi.stylePopupMenu(contextMenu);
                contextMenu.show(speciesTree, e.getX(), e.getY());
            } else if (userObject instanceof TreeSectionNodeData) {
                TreeSectionNodeData data = (TreeSectionNodeData) userObject;

                JPopupMenu contextMenu = new JPopupMenu();
                JMenuItem openDirectoryItem = new JMenuItem(I18n.t("speciesTree.menu.openDirectory"));
                JMenuItem deleteItem = new JMenuItem(I18n.t("speciesTree.menu.deleteFolder"));
                openDirectoryItem.addActionListener(ev -> openTreeSectionDirectory(data));
                deleteItem.addActionListener(ev -> deleteSelectedSpecies());
                contextMenu.add(openDirectoryItem);
                contextMenu.addSeparator();
                contextMenu.add(deleteItem);
                openDirectoryItem.setEnabled(data.getDirectory() != null && data.getDirectory().exists());
                if (data.getDirectory() == null) {
                    deleteItem.setEnabled(false);
                }
                SimpleGenomeHubUi.stylePopupMenu(contextMenu);
                contextMenu.show(speciesTree, e.getX(), e.getY());
            } else if (getSpeciesFromNode(node) != null) {
                
                JPopupMenu contextMenu = new JPopupMenu();
                
                JMenuItem editItem = new JMenuItem(I18n.t("speciesTree.menu.editSpecies"));
                JMenuItem deleteItem = new JMenuItem(I18n.t("speciesTree.menu.deleteSpecies"));
                JMenuItem exportItem = new JMenuItem(I18n.t("speciesTree.menu.exportData"));
                JMenuItem openDirectoryItem = new JMenuItem(I18n.t("speciesTree.menu.openDirectory"));
                JMenuItem viewStatsItem = new JMenuItem(I18n.t("speciesTree.menu.viewStatistics"));
                JMenuItem demoGeneSetItem = new JMenuItem(I18n.t("speciesTree.menu.randomGeneSet"));
                JMenuItem genomeBrowserItem = new JMenuItem(I18n.t("speciesTree.menu.browseGenome"));
                
                editItem.addActionListener(ev -> editSelectedSpecies());
                deleteItem.addActionListener(ev -> deleteSelectedSpecies());
                exportItem.addActionListener(ev -> openExportDialog());
                openDirectoryItem.addActionListener(ev -> openSelectedSpeciesDirectory());
                viewStatsItem.addActionListener(ev -> viewSpeciesStatistics());
                demoGeneSetItem.addActionListener(ev -> generateRandomGeneSetForNode(node));
                genomeBrowserItem.addActionListener(ev -> openGenomeBrowser(node));
                SpeciesInfo browserSpecies = getSpeciesFromNode(node);
                File browserGenomeFile = browserSpecies == null ? null : browserSpecies.getGenomeFile();
                genomeBrowserItem.setEnabled(browserGenomeFile != null && browserGenomeFile.isFile());
                genomeBrowserItem.setToolTipText(I18n.t("speciesTree.menu.browseGenomeTip"));
                
                contextMenu.add(editItem);
                contextMenu.add(deleteItem);
                contextMenu.addSeparator();
                contextMenu.add(genomeBrowserItem);
                contextMenu.add(demoGeneSetItem);
                contextMenu.add(exportItem);
                contextMenu.add(openDirectoryItem);
                contextMenu.add(viewStatsItem);

                SimpleGenomeHubUi.stylePopupMenu(contextMenu);
                
                contextMenu.show(speciesTree, e.getX(), e.getY());
            }
        }
    }

    private void generateRandomGeneSetForNode(DefaultMutableTreeNode node) {
        SpeciesInfo species = getSpeciesFromNode(node);
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.randomGeneSetResolveFailed"),
                I18n.t("speciesTree.dialogTitle.randomGeneSetFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        try {
            DemoGeneSetGenerator.Result result = DemoGeneSetGenerator.generateDemoGeneSet(species);
            speciesManager.updateSpecies(species);
            refreshTree();
            selectSpecies(species);
            notifySelectionListeners(species);
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.randomGeneSetCreated",
                    "file", result.getOutputFile().getName(),
                    "count", result.getSelectedTranscriptCount()),
                I18n.t("speciesTree.dialogTitle.randomGeneSetCreated"),
                JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.randomGeneSetCreateFailed", "error", ex.getMessage()),
                I18n.t("speciesTree.dialogTitle.randomGeneSetFailed"),
                JOptionPane.ERROR_MESSAGE);
        }
    }

    private void editGeneSetFile(DefaultMutableTreeNode node, TreeFileNodeData data) {
        if (data == null || data.getFile() == null || !data.getFile().exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.editFileMissing"),
                I18n.t("speciesTree.dialogTitle.editFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        SpeciesInfo species = getSpeciesFromNode(node);
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.editResolveFailed"),
                I18n.t("speciesTree.dialogTitle.editFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        Window owner = SwingUtilities.getWindowAncestor(this);
        if (GeneSetFileSupport.detectSetKind(data.getFile()) == GeneSetFileSupport.SetKind.REGION) {
            EditRegionSetDialog dialog = new EditRegionSetDialog(
                owner,
                species,
                data.getFile(),
                () -> speciesManager.updateSpecies(species));
            dialog.setVisible(true);
        } else {
            EditGeneSetDialog dialog = new EditGeneSetDialog(
                owner,
                species,
                data.getFile(),
                () -> speciesManager.updateSpecies(species));
            dialog.setVisible(true);
        }
    }

    private void runSetBlast(DefaultMutableTreeNode node, TreeFileNodeData data,
                             BlastConfig.SequenceType sequenceType) {
        if (data == null || data.getFile() == null || !data.getFile().exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.blastFileMissing"),
                I18n.t("speciesTree.dialogTitle.runBlastFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        SpeciesInfo species = getSpeciesFromNode(node);
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.blastSetResolveFailed"),
                I18n.t("speciesTree.dialogTitle.runBlastFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (GeneSetFileSupport.detectSetKind(data.getFile()) == GeneSetFileSupport.SetKind.REGION) {
            RegionSetBlastLauncher.launchGeneOverlapBlast(this, speciesManager, species, data.getFile(), sequenceType);
        } else {
            GeneSetBlastLauncher.launch(this, speciesManager, species, data.getFile(), sequenceType);
        }
    }

    private void runRegionSequenceBlast(DefaultMutableTreeNode node, TreeFileNodeData data) {
        if (data == null || data.getFile() == null || !data.getFile().exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.regionFileMissing"),
                I18n.t("speciesTree.dialogTitle.runBlastFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        SpeciesInfo species = getSpeciesFromNode(node);
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.regionResolveFailed"),
                I18n.t("speciesTree.dialogTitle.runBlastFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        RegionSetBlastLauncher.launchRegionSequenceBlast(this, speciesManager, species, data.getFile());
    }

    private void openTreeNodeDirectory(TreeFileNodeData data) {
        if (data == null || data.getFile() == null) {
            return;
        }

        File target = data.isDirectory() ? data.getFile() : data.getFile().getParentFile();
        openDirectory(target);
    }

    private void openTreeSectionDirectory(TreeSectionNodeData data) {
        if (data == null) {
            return;
        }
        openDirectory(data.getDirectory());
    }

    private void openDirectory(File directory) {
        if (directory == null || !directory.exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.directoryNotFound"),
                I18n.t("speciesTree.dialogTitle.openDirectoryFailed"),
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        try {
            Desktop.getDesktop().open(directory);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.openDirectoryFailed", "error", ex.getMessage()),
                I18n.t("speciesTree.dialogTitle.openDirectoryFailed"),
                JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openWithAdvanceCircos(TreeFileNodeData data) {
        if (data == null || data.getFile() == null) {
            return;
        }

        try {
            AdvancedCircosLaunchDialog.openProjectDirectly(data.getFile());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.advancedCircosFailed", "error", ex.getMessage()),
                I18n.t("speciesTree.dialogTitle.advancedCircosError"),
                JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openWithDualSyntenyPlot(TreeFileNodeData data) {
        if (data == null || data.getFile() == null) {
            return;
        }

        int reorderChoice = JOptionPane.showConfirmDialog(this,
            I18n.t("speciesTree.message.dualSyntenyConfirm"),
            I18n.t("speciesTree.dialogTitle.dualSyntenyPlot"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE);
        if (reorderChoice == JOptionPane.CLOSED_OPTION) {
            return;
        }
        boolean reorderChromosomes = reorderChoice == JOptionPane.YES_OPTION;

        try {
            DualSyntenyPlotLauncher.launchFromOutputDirectory(data.getFile(), reorderChromosomes);
        } catch (Exception ex) {
            showDetailedErrorDialog(
                I18n.t("speciesTree.dialogTitle.dualSyntenyError"),
                I18n.t("speciesTree.message.dualSyntenyFailed"),
                ex
            );
        }
    }

    /** Opens the ported FST chart window for an existing run folder. */
    private void openFstResults(TreeFileNodeData data) {
        if (data == null || data.getFile() == null) {
            return;
        }
        SpeciesInfo species = getSelectedSpecies();
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.fstGenomeMissing"),
                I18n.t("speciesTree.dialogTitle.genomeNotFound"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            PopulationFstViewer.openResultWindow(this, species, data.getFile(), false);
        } catch (Exception ex) {
            showDetailedErrorDialog(
                I18n.t("speciesTree.dialogTitle.fstResultsError"),
                I18n.t("speciesTree.message.fstResultsFailed"),
                ex
            );
        }
    }

    /**
     * True for a run folder ({@code <timestamp>}) under Population/FST, or one of its
     * {@code w<window>_s<step>} result folders: the nodes that carry a comparison strategy.
     */
    private boolean isFstRunNode(DefaultMutableTreeNode node, TreeFileNodeData data, SpeciesInfo species) {
        if (data == null || species == null || !data.isDirectory() || data.getFile() == null) {
            return false;
        }
        if (data.isFstResultFolder()) {
            return true;
        }
        File fstRoot = species.getPopulationFstDir();
        File parent = data.getFile().getParentFile();
        return fstRoot != null && parent != null && parent.equals(fstRoot);
    }

    /**
     * The result folders of the selected run that hold a {@code run.info.txt}. A
     * {@code w<window>_s<step>} node resolves to itself; a {@code <timestamp>} run folder
     * resolves to those of its sub-folders that carry the file.
     */
    private List<File> resolveFstStrategyFolders(TreeFileNodeData data) {
        List<File> folders = new ArrayList<>();
        if (data == null || data.getFile() == null) {
            return folders;
        }

        File selected = data.getFile();
        if (FSTRunInfo.exists(selected)) {
            folders.add(selected);
            return folders;
        }

        if (selected.isDirectory()) {
            File[] children = selected.listFiles(File::isDirectory);
            if (children != null) {
                Arrays.sort(children, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                for (File child : children) {
                    if (FSTRunInfo.exists(child)) {
                        folders.add(child);
                    }
                }
            }
        }
        return folders;
    }

    /** Re-opens the comparison strategy of an existing FST run (load mode of {@link FST1JieMian1}). */
    private void openFstComparisonStrategy(DefaultMutableTreeNode node, TreeFileNodeData data) {
        SpeciesInfo species = getSpeciesFromNode(node);
        if (species == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.strategyGenomeMissing"),
                I18n.t("speciesTree.dialogTitle.openComparisonStrategy"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        List<File> folders = resolveFstStrategyFolders(data);
        if (folders.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.strategyMissing"),
                I18n.t("speciesTree.dialogTitle.openComparisonStrategy"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        File target = folders.size() == 1 ? folders.get(0) : chooseFstStrategyFolder(folders);
        if (target == null) {
            return;
        }

        FSTRunInfo.Info runInfo = FSTRunInfo.read(target);
        if (runInfo == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.strategyReadFailed", "path", target.getAbsolutePath()),
                I18n.t("speciesTree.dialogTitle.openComparisonStrategy"), JOptionPane.ERROR_MESSAGE);
            return;
        }

        Window owner = SwingUtilities.getWindowAncestor(this);
        FST1JieMian1 dialog = new FST1JieMian1(owner, runInfo, target);
        dialog.setRunSpeciesIdentity(species.getSpeciesName(), species.getVersion());
        dialog.setResultHandler(resultDirectory -> {
            refreshTree();
            PopulationFstViewer.openResultWindow(this, species, resultDirectory,
                dialog.isSortChromosomesByNumber());
        });
        dialog.setVisible(true);
    }

    private File chooseFstStrategyFolder(List<File> folders) {
        Object[] options = new Object[folders.size()];
        for (int i = 0; i < folders.size(); i++) {
            options[i] = folders.get(i).getName();
        }
        Object choice = JOptionPane.showInputDialog(this,
            I18n.t("speciesTree.message.selectResultFolder"),
            I18n.t("speciesTree.dialogTitle.openComparisonStrategy"),
            JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (choice == null) {
            return null;
        }
        for (File folder : folders) {
            if (folder.getName().equals(choice)) {
                return folder;
            }
        }
        return null;
    }

    private void openWithMultipleSyntenyViewer(TreeFileNodeData data) {        if (data == null || data.getFile() == null) {
            return;
        }

        try {
            MultipleSyntenyResultViewerDialog dialog = new MultipleSyntenyResultViewerDialog(
                SwingUtilities.getWindowAncestor(this),
                data.getFile()
            );
            dialog.setVisible(true);
        } catch (Exception ex) {
            showDetailedErrorDialog(
                I18n.t("speciesTree.dialogTitle.multipleSyntenyError"),
                I18n.t("speciesTree.message.multipleSyntenyFailed"),
                ex
            );
        }
    }

    private void showDetailedErrorDialog(String title, String summary, Throwable throwable) {
        JTextArea detailsArea = new JTextArea(22, 88);
        detailsArea.setEditable(false);
        detailsArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        detailsArea.setText(buildThrowableDetails(summary, throwable));
        detailsArea.setCaretPosition(0);

        JScrollPane scrollPane = new JScrollPane(detailsArea);
        scrollPane.setPreferredSize(new Dimension(980, 520));

        JOptionPane.showMessageDialog(
            this,
            scrollPane,
            title,
            JOptionPane.ERROR_MESSAGE
        );
    }

    private String buildThrowableDetails(String summary, Throwable throwable) {
        StringBuilder details = new StringBuilder();
        if (summary != null && !summary.trim().isEmpty()) {
            details.append(summary.trim()).append("\n\n");
        }

        if (throwable == null) {
            details.append(I18n.t("speciesTree.message.noExceptionDetails"));
            return details.toString();
        }

        String message = throwable.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = I18n.t("speciesTree.message.noDetailMessage");
        }

        details.append(I18n.t("speciesTree.message.exceptionPrefix"))
            .append(throwable.getClass().getName())
            .append("\n").append(I18n.t("speciesTree.message.messagePrefix"))
            .append(message)
            .append("\n\n").append(I18n.t("speciesTree.message.stackTracePrefix"));

        StringWriter stringWriter = new StringWriter();
        PrintWriter printWriter = new PrintWriter(stringWriter);
        throwable.printStackTrace(printWriter);
        printWriter.flush();
        details.append(stringWriter);

        return details.toString();
    }

    /**
     * View species statistics
     */
    private void viewSpeciesStatistics() {
        SpeciesInfo selected = getSelectedSpecies();
        if (selected != null && selected.getGenomeData() != null) {
            String stats = selected.getGenomeData().getSummaryStats();
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.statisticsFor",
                    "name", selected.getSpeciesDirectoryName(), "report", stats),
                I18n.t("speciesTree.dialogTitle.speciesStatistics"),
                JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private SpeciesInfo getSpeciesFromNode(DefaultMutableTreeNode node) {
        if (node == null) {
            return null;
        }

        if (node.getUserObject() instanceof SpeciesInfo) {
            return (SpeciesInfo) node.getUserObject();
        }

        TreeNode[] pathNodes = node.getPath();
        for (int i = pathNodes.length - 1; i >= 0; i--) {
            Object pathObject = ((DefaultMutableTreeNode) pathNodes[i]).getUserObject();
            if (pathObject instanceof SpeciesInfo) {
                return (SpeciesInfo) pathObject;
            }
        }
        return null;
    }

    private SelectionContext buildSelectionContext(DefaultMutableTreeNode node) {
        SpeciesInfo species = getSpeciesFromNode(node);
        if (node == null) {
            return new SelectionContext(species, null, SelectionKind.NONE);
        }

        Object userObject = node.getUserObject();
        if (userObject instanceof TreeSectionNodeData) {
            TreeSectionNodeData data = (TreeSectionNodeData) userObject;
            if (isUnderFunctionalAnnotationRoot(species, data.getDirectory())) {
                return new SelectionContext(species, data.getDirectory(), SelectionKind.FUNCTIONAL_ANNOTATION);
            }
        }

        if (userObject instanceof TreeFileNodeData) {
            TreeFileNodeData data = (TreeFileNodeData) userObject;
            if (data.isGeneSetFile()) {
                return new SelectionContext(species, data.getFile(), SelectionKind.GENE_SET_FILE);
            }
            if (data.isExpressionFile()) {
                return new SelectionContext(species, data.getFile(), SelectionKind.EXPRESSION_FILE);
            }
            if (data.isPopulationVcfFile()) {
                return new SelectionContext(species, data.getFile(), SelectionKind.POPULATION_VCF_FILE);
            }
            // Population/FST/<run>/w<window>_s<step>/ and the folders above it: the Other Data card
            // then lists the populations (with all members) and the comparison strategy.
            if (data.isDirectory()
                    && (data.isFstResultFolder() || isFstResultSelection(data.getFile()))) {
                return new SelectionContext(species, data.getFile(), SelectionKind.POPULATION_FST_RESULT);
            }
            if (data.isDirectory() && data.isAdvanceCircosProject()) {
                return new SelectionContext(species, data.getFile(), SelectionKind.ADVANCE_CIRCOS_RESULT);
            }
            if (data.isDirectory() && data.isGenomeCompareProject()) {
                return new SelectionContext(species, data.getFile(), SelectionKind.GENOME_COMPARE_RESULT);
            }
            if (data.isDirectory() && data.isMultipleSyntenyProject()) {
                return new SelectionContext(species, data.getFile(), SelectionKind.MULTIPLE_SYNTENY_RESULT);
            }
            if (isUnderFunctionalAnnotationRoot(species, data.getFile())) {
                return new SelectionContext(species, data.getFile(), SelectionKind.FUNCTIONAL_ANNOTATION);
            }
        }

        return new SelectionContext(species, null, SelectionKind.NONE);
    }

    /**
     * True when the selected folder should open the FST result card in Other Data: a
     * {@code w<window>_s<step>} result folder, or a run / section folder holding result folders.
     */
    static boolean isFstResultSelection(File directory) {
        return directory != null && directory.isDirectory()
            && PopulationFstSummarySupport.isFstResultTree(directory);
    }

    private boolean isUnderFunctionalAnnotationRoot(SpeciesInfo species, File path) {
        if (species == null || path == null) {
            return false;
        }

        File functionalRoot = species.getFunctionalAnnotationDir();
        if (functionalRoot == null) {
            return false;
        }

        try {
            String rootPath = functionalRoot.getCanonicalPath();
            String selectedPath = path.getCanonicalPath();
            return selectedPath.equals(rootPath)
                || selectedPath.startsWith(rootPath + File.separator);
        } catch (IOException ex) {
            String rootPath = functionalRoot.getAbsolutePath();
            String selectedPath = path.getAbsolutePath();
            return selectedPath.equals(rootPath)
                || selectedPath.startsWith(rootPath + File.separator);
        }
    }

    private void addSpeciesChildren(DefaultMutableTreeNode speciesNode, SpeciesInfo species) {
        addFunctionalAnnotationNodes(speciesNode, species);
        addGeneSetNodes(speciesNode, species);
        addExpressionNodes(speciesNode, species);
        addPopulationNodes(speciesNode, species);
        addGenomeAnalysisNodes(speciesNode, species);
    }

    /**
     * Shows the Population section: imported VCF datasets and, once present, FST results.
     */
    private void addPopulationNodes(DefaultMutableTreeNode speciesNode, SpeciesInfo species) {
        File vcfDirectory = species != null ? species.getPopulationVcfDir() : null;
        File fstDirectory = species != null ? species.getPopulationFstDir() : null;
        File[] vcfFiles = species != null ? species.listPopulationVcfFiles() : new File[0];
        boolean hasFstFiles = fstDirectory != null && fstDirectory.isDirectory() && containsAnyFile(fstDirectory);
        if ((vcfFiles.length == 0 && !hasFstFiles) || vcfDirectory == null) {
            return;
        }

        DefaultMutableTreeNode populationNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(I18n.t("speciesTree.section.population"), species.getPopulationDir()));

        DefaultMutableTreeNode vcfNode = new DefaultMutableTreeNode(TreeFileNodeData.forPlainFolder(vcfDirectory));
        for (File vcfFile : vcfFiles) {
            vcfNode.add(new DefaultMutableTreeNode(TreeFileNodeData.forPopulationVcfFile(vcfFile)));
        }
        populationNode.add(vcfNode);

        if (hasFstFiles) {
            // Population/FST/<run time>/w<window>_s<step>/ so earlier runs can be reopened.
            DefaultMutableTreeNode fstNode = new DefaultMutableTreeNode(TreeFileNodeData.forPlainFolder(fstDirectory));
            for (File runDirectory : listSubDirectories(fstDirectory)) {
                DefaultMutableTreeNode runNode =
                    new DefaultMutableTreeNode(TreeFileNodeData.forPlainFolder(runDirectory));
                for (File parameterDirectory : listSubDirectories(runDirectory)) {
                    if (ResultDirectoryScanner.scanDirectory(parameterDirectory.getAbsolutePath()).isEmpty()) {
                        continue;
                    }
                    runNode.add(new DefaultMutableTreeNode(
                        TreeFileNodeData.forFstResultFolder(parameterDirectory)));
                }
                if (runNode.getChildCount() > 0) {
                    fstNode.add(runNode);
                }
            }
            if (fstNode.getChildCount() > 0) {
                populationNode.add(fstNode);
            }
        }

        speciesNode.add(populationNode);
    }

    /** Sorted sub-directories of a folder; empty when it is missing or has none. */
    private static File[] listSubDirectories(File directory) {
        if (directory == null || !directory.isDirectory()) {
            return new File[0];
        }
        File[] children = directory.listFiles(File::isDirectory);
        if (children == null || children.length == 0) {
            return new File[0];
        }
        Arrays.sort(children, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return children;
    }

    private void addExpressionNodes(DefaultMutableTreeNode speciesNode, SpeciesInfo species) {
        File expressionDir = species != null ? species.getExpressionDir() : null;
        if (expressionDir == null || !expressionDir.isDirectory()) {
            return;
        }

        File[] tsvFiles = expressionDir.listFiles((dir, name) ->
            name.toLowerCase(Locale.ROOT).endsWith(".tsv"));
        if (tsvFiles == null || tsvFiles.length == 0) {
            return;
        }

        Arrays.sort(tsvFiles, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        DefaultMutableTreeNode expressionNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(I18n.t("speciesTree.section.expression"), expressionDir));
        for (File tsvFile : tsvFiles) {
            expressionNode.add(new DefaultMutableTreeNode(TreeFileNodeData.forExpressionFile(tsvFile)));
        }
        speciesNode.add(expressionNode);
    }

    private void addGeneSetNodes(DefaultMutableTreeNode speciesNode, SpeciesInfo species) {
        File geneSetDir = species != null ? species.getGeneSetDir() : null;
        if (geneSetDir == null || !geneSetDir.isDirectory()) {
            return;
        }

        File[] geneSetFiles = geneSetDir.listFiles((dir, name) ->
            GeneSetFileSupport.isStandardSetFileName(name));
        if (geneSetFiles == null || geneSetFiles.length == 0) {
            return;
        }

        Arrays.sort(geneSetFiles, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        DefaultMutableTreeNode geneSetNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(I18n.t("speciesTree.section.geneSet"), geneSetDir));
        for (File geneSetFile : geneSetFiles) {
            geneSetNode.add(new DefaultMutableTreeNode(TreeFileNodeData.forGeneSetFile(geneSetFile)));
        }
        speciesNode.add(geneSetNode);
    }

    private void addFunctionalAnnotationNodes(DefaultMutableTreeNode speciesNode, SpeciesInfo species) {
        File functionalDir = species != null ? species.getFunctionalAnnotationDir() : null;
        if (functionalDir == null || !functionalDir.isDirectory()) {
            return;
        }

        File[] subDirs = functionalDir.listFiles(File::isDirectory);
        if (subDirs == null || subDirs.length == 0) {
            return;
        }

        Arrays.sort(subDirs, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));

        DefaultMutableTreeNode functionalNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(I18n.t("speciesTree.section.functionalAnnotation"), functionalDir));
        for (File subDir : subDirs) {
            if (!containsAnyFile(subDir)) {
                continue;
            }

            DefaultMutableTreeNode subDirNode = createFunctionalSubtree(subDir);
            if (subDirNode != null) {
                functionalNode.add(subDirNode);
            }
        }
        if (functionalNode.getChildCount() > 0) {
            speciesNode.add(functionalNode);
        }
    }

    private DefaultMutableTreeNode createFunctionalSubtree(File subDir) {
        if (subDir == null || !subDir.isDirectory()) {
            return null;
        }

        String lowerName = subDir.getName().toLowerCase(Locale.ROOT);
        if ("go".equals(lowerName)) {
            return createFilteredFileCollectionNode(subDir, ".obo");
        }
        if ("kegg".equals(lowerName)) {
            return createFilteredFileCollectionNode(subDir, ".tbtoolskeggbackend");
        }

        return new DefaultMutableTreeNode(TreeFileNodeData.forFunctionalFolder(subDir));
    }

    private void addGenomeAnalysisNodes(DefaultMutableTreeNode speciesNode, SpeciesInfo species) {
        File genomeAnalysisDir = species != null ? species.getGenomeAnalysisDir() : null;
        if (genomeAnalysisDir == null || !genomeAnalysisDir.isDirectory()) {
            return;
        }

        File[] subDirs = genomeAnalysisDir.listFiles(File::isDirectory);
        if (subDirs == null || subDirs.length == 0) {
            return;
        }

        Arrays.sort(subDirs, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        DefaultMutableTreeNode genomeAnalysisNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(I18n.t("speciesTree.section.genomeAnalysis"), genomeAnalysisDir));

        for (File subDir : subDirs) {
            if (!containsAnyFile(subDir)) {
                continue;
            }

            DefaultMutableTreeNode subDirNode = createGenomeAnalysisSubtree(subDir);
            if (subDirNode != null) {
                genomeAnalysisNode.add(subDirNode);
            }
        }

        if (genomeAnalysisNode.getChildCount() > 0) {
            speciesNode.add(genomeAnalysisNode);
        }
    }

    private DefaultMutableTreeNode createGenomeAnalysisSubtree(File subDir) {
        if (subDir == null || !subDir.isDirectory()) {
            return null;
        }

        String lowerName = subDir.getName().toLowerCase(Locale.ROOT);
        if ("advancecircos".equals(lowerName)
            || "genomecompare".equals(lowerName)
            || "multiplecompare".equals(lowerName)) {
            return createDateFolderCollectionNode(subDir);
        }

        return new DefaultMutableTreeNode(TreeFileNodeData.forFunctionalFolder(subDir));
    }

    private DefaultMutableTreeNode createDateFolderCollectionNode(File directory) {
        File[] childDirs = directory.listFiles(File::isDirectory);
        if (childDirs == null || childDirs.length == 0) {
            return null;
        }

        Arrays.sort(childDirs, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        DefaultMutableTreeNode parentNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(directory.getName(), directory));
        boolean hasChildren = false;

        for (File childDir : childDirs) {
            if (!containsAnyFile(childDir)) {
                continue;
            }
            String directoryName = directory.getName().toLowerCase(Locale.ROOT);
            boolean isAdvanceCircos = "advancecircos".equals(directoryName);
            boolean isGenomeCompare = "genomecompare".equals(directoryName);
            boolean isMultipleSynteny = "multiplecompare".equals(directoryName);
            parentNode.add(new DefaultMutableTreeNode(
                TreeFileNodeData.forDatedFolder(childDir, isAdvanceCircos, isGenomeCompare, isMultipleSynteny)));
            hasChildren = true;
        }

        return hasChildren ? parentNode : null;
    }

    private DefaultMutableTreeNode createFilteredFileCollectionNode(File directory, String suffixLowerCase) {
        File[] files = directory.listFiles((dir, name) ->
            name.toLowerCase(Locale.ROOT).endsWith(suffixLowerCase));
        if (files == null || files.length == 0) {
            return null;
        }

        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        DefaultMutableTreeNode parentNode = new DefaultMutableTreeNode(
            new TreeSectionNodeData(directory.getName(), directory));
        for (File file : files) {
            parentNode.add(new DefaultMutableTreeNode(TreeFileNodeData.forTimestampedFile(file)));
        }
        return parentNode;
    }

    private boolean containsAnyFile(File directory) {
        if (directory == null || !directory.isDirectory()) {
            return false;
        }

        File[] children = directory.listFiles();
        if (children == null || children.length == 0) {
            return false;
        }

        for (File child : children) {
            if (child.isFile()) {
                return true;
            }
            if (child.isDirectory() && containsAnyFile(child)) {
                return true;
            }
        }
        return false;
    }

    private void deleteSelectedFileNode(TreeFileNodeData data) {
        if (data == null || data.getFile() == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.invalidPath"),
                I18n.t("speciesTree.dialogTitle.deleteError"),
                JOptionPane.ERROR_MESSAGE);
            return;
        }

        SpeciesInfo ownerSpecies = getSelectedSpecies();
        File file = data.getFile();
        if (!file.exists()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.pathNotFound", "path", file.getAbsolutePath()),
                I18n.t("speciesTree.dialogTitle.pathNotFound"),
                JOptionPane.WARNING_MESSAGE);
            refreshTree();
            return;
        }

        String itemType = I18n.t(data.isDirectory()
            ? "common.itemType.folder" : "common.itemType.file");
        String message = I18n.t("speciesTree.message.confirmDeleteItem",
            "type", itemType, "path", file.getAbsolutePath());

        int result = JOptionPane.showConfirmDialog(this,
            message,
            I18n.t("speciesTree.dialogTitle.confirmDelete", "type", capitalize(itemType)),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE);

        if (result != JOptionPane.YES_OPTION) {
            return;
        }

        boolean success = deleteFileSystemPath(file);
        if (success && GeneSetFileSupport.isStandardSetFileName(file.getName())) {
            // The set file owns its notes sidecar, which would otherwise be left behind.
            SetNoteSupport.delete(file);
        }
        if (!success) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.deleteItemFailed", "type", itemType),
                I18n.t("speciesTree.dialogTitle.deleteFailed"),
                JOptionPane.ERROR_MESSAGE);
            return;
        }

        refreshTree();
        if (ownerSpecies != null) {
            selectSpecies(ownerSpecies);
            notifySelectionListeners(ownerSpecies);
        } else {
            notifySelectionListeners(null);
        }
    }

    private void deleteSelectedSectionNode(TreeSectionNodeData data) {
        if (data == null || data.getDirectory() == null) {
            JOptionPane.showMessageDialog(this,
                I18n.t("speciesTree.message.folderInvalid"),
                I18n.t("speciesTree.dialogTitle.deleteError"),
                JOptionPane.ERROR_MESSAGE);
            return;
        }

        deleteSelectedFileNode(TreeFileNodeData.forFunctionalFolder(data.getDirectory()));
    }

    private boolean deleteFileSystemPath(File target) {
        if (target == null || !target.exists()) {
            return true;
        }

        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteFileSystemPath(child)) {
                        return false;
                    }
                }
            }
        }

        try {
            return Files.deleteIfExists(target.toPath());
        } catch (IOException ex) {
            return false;
        }
    }

    private String capitalize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private void selectSpecies(SpeciesInfo species) {
        if (species == null) {
            return;
        }

        DefaultMutableTreeNode foundNode = findSpeciesNode(rootNode, species);
        if (foundNode == null) {
            return;
        }

        TreePath path = new TreePath(foundNode.getPath());
        speciesTree.makeVisible(path);
        speciesTree.setSelectionPath(path);
        speciesTree.scrollPathToVisible(path);
    }

    private DefaultMutableTreeNode findSpeciesNode(DefaultMutableTreeNode currentNode, SpeciesInfo species) {
        if (currentNode == null || species == null) {
            return null;
        }

        Object userObject = currentNode.getUserObject();
        if (userObject instanceof SpeciesInfo && species.equals(userObject)) {
            return currentNode;
        }

        for (int i = 0; i < currentNode.getChildCount(); i++) {
            DefaultMutableTreeNode child = (DefaultMutableTreeNode) currentNode.getChildAt(i);
            DefaultMutableTreeNode match = findSpeciesNode(child, species);
            if (match != null) {
                return match;
            }
        }
        return null;
    }
    
    /**
     * Custom tree node for species
     */
    private static class SpeciesTreeNode extends DefaultMutableTreeNode {
        public SpeciesTreeNode(SpeciesInfo species) {
            super(species);
        }
        
        @Override
        public String toString() {
            SpeciesInfo species = (SpeciesInfo) getUserObject();
            return species.getDisplayName();
        }
    }
    
    /**
     * Custom cell renderer for species tree. It is an inner class because the new-result
     * marker depends on the tracker owned by the panel.
     */
    private class SpeciesTreeCellRenderer extends DefaultTreeCellRenderer {
        
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value,
                boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
            
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            
            if (value instanceof DefaultMutableTreeNode) {
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) value;
                
                if (node.getUserObject() instanceof SpeciesInfo) {
                    SpeciesInfo species = (SpeciesInfo) node.getUserObject();
                    setText(newResultAncestors.contains(node)
                        ? withNewDot(species.getDisplayName())
                        : species.getDisplayName());
                    
                    // Set icon based on completeness
                    if (species.isComplete()) {
                        setIcon(UIManager.getIcon("FileView.fileIcon"));
                    } else {
                        setIcon(UIManager.getIcon("OptionPane.warningIcon"));
                    }
                    
                    // Set tooltip
                    if (species.getGenomeData() != null) {
                        setToolTipText("<html>" + species.getGenomeData().getSummaryStats().replace(" | ", "<br>") + "</html>");
                    } else {
                        setToolTipText(I18n.t("speciesTree.tip.dataIncomplete"));
                    }
                } else if (node.getUserObject() instanceof TreeFileNodeData) {
                    TreeFileNodeData data = (TreeFileNodeData) node.getUserObject();
                    if (isNewTrackedResult(node)) {
                        setText(newResultHtml(data));
                        String path = data.getFile() != null ? data.getFile().getAbsolutePath() : "";
                        setToolTipText(path + "\n" + I18n.t("speciesTree.newResultTip"));
                    } else if (newResultAncestors.contains(node)) {
                        setText(withNewDot(data.getDisplayText()));
                        setToolTipText(data.getFile() != null ? data.getFile().getAbsolutePath() : null);
                    } else {
                        setText(data.getDisplayText());
                        setToolTipText(data.getFile() != null ? data.getFile().getAbsolutePath() : null);
                    }
                    if (data.isDirectory()) {
                        setIcon(UIManager.getIcon("FileView.directoryIcon"));
                    } else {
                        setIcon(UIManager.getIcon("FileView.fileIcon"));
                    }
                } else if (node.getUserObject() instanceof TreeSectionNodeData) {
                    TreeSectionNodeData data = (TreeSectionNodeData) node.getUserObject();
                    setText(newResultAncestors.contains(node)
                        ? withNewDot(data.toString())
                        : data.toString());
                    setToolTipText(data.getDirectory() != null ? data.getDirectory().getAbsolutePath() : null);
                    setIcon(UIManager.getIcon("FileView.directoryIcon"));
                } else {
                    // Group node or root
                    String text = String.valueOf(node.getUserObject());
                    setText(node != rootNode && newResultAncestors.contains(node)
                        ? withNewDot(text)
                        : text);
                    setIcon(UIManager.getIcon("FileView.directoryIcon"));
                    setToolTipText(null);
                }
            }
            
            return this;
        }

        private String newResultHtml(TreeFileNodeData data) {
            String marker = I18n.t("speciesTree.newResult");
            String separator = marker.startsWith("-") ? "" : " ";
            String time = data.getTimestampText();
            return "<html>" + escapeHtml(data.getDisplayName())
                + "<font size='-2' color='#D32F2F'><i>" + escapeHtml(separator + marker) + "</i></font>"
                + (time.isEmpty() ? "" : "    " + escapeHtml(time))
                + "</html>";
        }

        private String withNewDot(String text) {
            return "<html>" + escapeHtml(text)
                + " <font size='-1' color='#D32F2F'>\u25CF</font></html>";
        }

        private String escapeHtml(String text) {
            if (text == null) {
                return "";
            }
            return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
        }
    }

    private static final class TreeSectionNodeData {
        private final String label;
        private final File directory;

        private TreeSectionNodeData(String label, File directory) {
            this.label = label;
            this.directory = directory;
        }

        public File getDirectory() {
            return directory;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final class TreeFileNodeData {
        private final File file;
        private final boolean directory;
        private final String displayName;
        private final String timestampText;
        private final boolean trackedResult;
        private final boolean advanceCircosProject;
        private final boolean genomeCompareProject;
        private final boolean multipleSyntenyProject;
        private final boolean expressionFile;
        private final boolean geneSetFile;
        private final boolean populationVcfFile;
        private final boolean fstResultFolder;

        private TreeFileNodeData(File file, boolean directory, String displayName, String timestampText,
                                 boolean trackedResult, boolean advanceCircosProject,
                                 boolean genomeCompareProject, boolean multipleSyntenyProject,
                                 boolean expressionFile, boolean geneSetFile, boolean populationVcfFile,
                                 boolean fstResultFolder) {
            this.file = file;
            this.directory = directory;
            this.displayName = displayName;
            this.timestampText = timestampText;
            this.trackedResult = trackedResult;
            this.advanceCircosProject = advanceCircosProject;
            this.genomeCompareProject = genomeCompareProject;
            this.multipleSyntenyProject = multipleSyntenyProject;
            this.expressionFile = expressionFile;
            this.geneSetFile = geneSetFile;
            this.populationVcfFile = populationVcfFile;
            this.fstResultFolder = fstResultFolder;
        }

        public static TreeFileNodeData forExpressionFile(File file) {
            return new TreeFileNodeData(file, false, file.getName(), timestamp(file), true,
                false, false, false, true, false, false, false);
        }

        public static TreeFileNodeData forPopulationVcfFile(File file) {
            return new TreeFileNodeData(file, false, file.getName(), timestamp(file), true,
                false, false, false, false, false, true, false);
        }

        public static TreeFileNodeData forGeneSetFile(File file) {
            return new TreeFileNodeData(file, false, GeneSetFileSupport.extractDisplayName(file),
                timestamp(file), true, false, false, false, false, true, false, false);
        }

        public static TreeFileNodeData forFunctionalFolder(File directory) {
            return new TreeFileNodeData(directory, true, directory.getName(), "", true,
                false, false, false, false, false, false, false);
        }

        public static TreeFileNodeData forDatedFolder(File directory, boolean advanceCircosProject,
                                                       boolean genomeCompareProject,
                                                       boolean multipleSyntenyProject) {
            return new TreeFileNodeData(directory, true, directory.getName(), "", true,
                advanceCircosProject, genomeCompareProject, multipleSyntenyProject,
                false, false, false, false);
        }

        public static TreeFileNodeData forTimestampedFile(File file) {
            return new TreeFileNodeData(file, false, file.getName(), timestamp(file), true,
                false, false, false, false, false, false, false);
        }

        /** Plain folder node used for the Population/VCF and Population/FST sections. */
        public static TreeFileNodeData forPlainFolder(File directory) {
            return new TreeFileNodeData(directory, true, directory.getName(), "", false,
                false, false, false, false, false, false, false);
        }

        /** One {@code w<window>_s<step>} folder holding a finished FST run's result files. */
        public static TreeFileNodeData forFstResultFolder(File directory) {
            return new TreeFileNodeData(directory, true, directory.getName(), "", true,
                false, false, false, false, false, false, true);
        }

        private static String timestamp(File file) {
            return NODE_TIME_FORMAT.format(new Date(file.lastModified()));
        }

        public File getFile() {
            return file;
        }

        public boolean isDirectory() {
            return directory;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getTimestampText() {
            return timestampText;
        }

        public boolean isTrackedResult() {
            return trackedResult;
        }

        public String getDisplayText() {
            return displayName + (timestampText.isEmpty() ? "" : "    " + timestampText);
        }

        public boolean isAdvanceCircosProject() {
            return advanceCircosProject;
        }

        public boolean isGenomeCompareProject() {
            return genomeCompareProject;
        }

        public boolean isMultipleSyntenyProject() {
            return multipleSyntenyProject;
        }

        public boolean isExpressionFile() {
            return expressionFile;
        }

        public boolean isGeneSetFile() {
            return geneSetFile;
        }

        public boolean isPopulationVcfFile() {
            return populationVcfFile;
        }

        public boolean isFstResultFolder() {
            return fstResultFolder;
        }

        @Override
        public String toString() {
            return getDisplayText();
        }
    }
}
