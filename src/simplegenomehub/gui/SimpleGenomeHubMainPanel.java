/*
 * SimpleGenomeHub Main GUI Panel
 */
package simplegenomehub.gui;

import simplegenomehub.config.ApplicationLayout;
import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.i18n.I18n;
import simplegenomehub.model.*;
import simplegenomehub.util.RuntimeLogManager;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Main GUI panel for SimpleGenomeHub application
 * Based on TBtools GUI patterns with Swing components
 * 
 * @author SimpleGenomeHub
 */
public class SimpleGenomeHubMainPanel extends JPanel implements SpeciesManager.SpeciesManagerListener {

    private static final AtomicBoolean ERROR_DIALOG_VISIBLE = new AtomicBoolean(false);
    private static volatile JFrame mainFrame;
    
    // Core components
    private SimpleGenomeHubConfig config;
    private SpeciesManager speciesManager;
    
    // GUI components
    private SpeciesTreePanel speciesTreePanel;
    private SpeciesInfoPanel speciesInfoPanel;
    private JLabel statusLabel;
    /** Key and arguments of the last status message, so a language switch can redraw it. */
    private String statusKey = "main.status.ready";
    private Object[] statusArgs = new Object[0];
        
    /**
     * Constructor
     */
    public SimpleGenomeHubMainPanel() {
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        // Don't call refreshData() here since SpeciesManager constructor already loads data
        // refreshData();
        
        // Just update UI components to reflect the loaded data
        SwingUtilities.invokeLater(() -> {
            speciesTreePanel.clearFilter();
            speciesInfoPanel.setSpecies(null);
            setStatus("main.status.loaded", "count", speciesManager.getSpeciesCount());
        });

        // The main window lives across language switches; dialogs are created per use.
        I18n.addLanguageListener(this::applyLanguage);
    }

    /**
     * Initialize core components
     */
    private void initializeComponents() {
        I18n.initialize();
        SimpleGenomeHubFontManager.install();
        SimpleGenomeHubUi.installGlobalMenuStyling();
        SimpleGenomeHubUi.installGlobalDialogStyling();
        config = SimpleGenomeHubConfig.getInstance();
        speciesManager = new SpeciesManager();
        speciesManager.addListener(this);
        
        // Create GUI components
        speciesTreePanel = new SpeciesTreePanel(speciesManager);
        speciesInfoPanel = new SpeciesInfoPanel(speciesManager);
        statusLabel = new JLabel(I18n.t("main.status.ready"));
    }
    
    /**
     * Setup panel layout
     */
    private void setupLayout() {
        setLayout(new BorderLayout());
        setBackground(Color.WHITE);
        
        add(createTitleBannerPanel(), BorderLayout.NORTH);

        JSplitPane mainSplitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        mainSplitPane.setDividerLocation(450);
        mainSplitPane.setResizeWeight(0.33);
        SimpleGenomeHubUi.styleSplitPane(mainSplitPane);
        mainSplitPane.setLeftComponent(speciesTreePanel);
        mainSplitPane.setRightComponent(speciesInfoPanel);

        JPanel contentPanel = new JPanel(new BorderLayout());
        contentPanel.setOpaque(false);
        contentPanel.setBorder(SimpleGenomeHubUi.createInnerPadding(14, 14, 12, 14));
        contentPanel.add(mainSplitPane, BorderLayout.CENTER);

        add(contentPanel, BorderLayout.CENTER);

        JPanel statusPanel = createStatusPanel();
        add(statusPanel, BorderLayout.SOUTH);
    }
    
    /**
     * Create the centered title banner based on the AAAA reference image
     */
    private JPanel createTitleBannerPanel() {
        final Color sideBarColor = new Color(218, 232, 247);

        JLabel titleLabel = new JLabel(I18n.t("main.title"));
        titleLabel.setHorizontalAlignment(SwingConstants.CENTER);
        titleLabel.setForeground(SimpleGenomeHubUi.TITLE_BLUE);
        titleLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_24);

        JPanel titlePanel = new JPanel(new GridBagLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);

                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setPaint(new LinearGradientPaint(
                        0, 0, getWidth(), 0,
                        new float[]{0.0f, 0.16f, 0.5f, 0.84f, 1.0f},
                        new Color[]{
                            new Color(218, 232, 247),
                            new Color(235, 243, 252),
                            new Color(249, 254, 255),
                            new Color(235, 243, 252),
                            new Color(218, 232, 247)
                        }
                    ));
                    g2.fillRect(0, 0, getWidth(), getHeight());

                    Font titleFont = titleLabel.getFont() != null
                        ? titleLabel.getFont()
                        : SimpleGenomeHubStyle.FONT_SANS_BOLD_24;
                    // Read the label text on every paint: the banner survives language switches.
                    String titleText = titleLabel.getText() == null ? "" : titleLabel.getText();
                    FontMetrics fontMetrics = g2.getFontMetrics(titleFont);
                    int titleWidth = fontMetrics.stringWidth(titleText);
                    int titleLeft = (getWidth() - titleWidth) / 2;
                    int titleRight = titleLeft + titleWidth;
                    int sidePadding = 34;
                    int titleGap = 30;
                    int barHeight = 4;
                    int barY = getHeight() / 2 - barHeight / 2 + 3;

                    g2.setColor(sideBarColor);
                    int leftBarWidth = titleLeft - titleGap - sidePadding;
                    if (leftBarWidth > 24) {
                        g2.fillRect(sidePadding, barY, leftBarWidth, barHeight);
                    }

                    int rightBarX = titleRight + titleGap;
                    int rightBarWidth = getWidth() - sidePadding - rightBarX;
                    if (rightBarWidth > 24) {
                        g2.fillRect(rightBarX, barY, rightBarWidth, barHeight);
                    }

                    g2.setColor(new Color(156, 179, 204));
                    g2.drawLine(0, 0, getWidth(), 0);
                    g2.setColor(new Color(124, 151, 180));
                    g2.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
                } finally {
                    g2.dispose();
                }
            }
        };
        titlePanel.setOpaque(false);
        titlePanel.setPreferredSize(new Dimension(10, 84));
        titlePanel.add(titleLabel);

        return titlePanel;
    }
    
    /**
     * Create status panel
     */
    private JPanel createStatusPanel() {
        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.setBorder(BorderFactory.createEtchedBorder());
        statusPanel.setBackground(new Color(236, 243, 252));
        statusPanel.add(statusLabel, BorderLayout.WEST);

        String dataDir = config.isDataRootConfigured()
            ? config.getDataRootDir().getAbsolutePath()
            : I18n.t("common.notConfigured");
        JLabel dataDirLabel = new JLabel(I18n.t("main.statusBar.dataDirectory", "path", dataDir));
        dataDirLabel.setFont(SimpleGenomeHubStyle.plain(dataDirLabel.getFont(), 11f));

        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightPanel.setOpaque(false);
        JButton logButton = new JButton(I18n.t("main.statusBar.runtimeLog"));
        logButton.setToolTipText(I18n.t("main.statusBar.runtimeLogTip"));
        logButton.addActionListener(event -> new RuntimeLogDialog(
            SwingUtilities.getWindowAncestor(this)).setVisible(true));
        rightPanel.add(logButton);
        rightPanel.add(dataDirLabel);
        rightPanel.add(SimpleGenomeHubFontManager.createScaleControl());
        // Bottom-right corner: the language toggle is the last control.
        rightPanel.add(createLanguageButton());
        statusPanel.add(rightPanel, BorderLayout.EAST);
        
        return statusPanel;
    }

    /** Button that switches to the other supported language (the label names it). */
    private JButton createLanguageButton() {
        JButton languageButton = SimpleGenomeHubUi.createSoftButton(
            I18n.t("main.statusBar.language"), new Dimension(92, 28));
        languageButton.setToolTipText(I18n.t("main.statusBar.languageTip"));
        languageButton.addActionListener(event -> I18n.setLanguage(I18n.otherLanguage()));
        return languageButton;
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        speciesTreePanel.setRefreshAction(this::refreshData);
        speciesTreePanel.setConfigurationAction(this::showConfigurationDialog);
        speciesTreePanel.setImportGenomeAction(this::showImportDialog);

        // Listen to species tree selection
        speciesTreePanel.addSelectionListener(new SpeciesTreePanel.SelectionListener() {
            @Override
            public void onSpeciesSelected(SpeciesInfo species) {
                speciesInfoPanel.applyTreeSelection(speciesTreePanel.getCurrentSelectionContext());
            }
        });
    }
    
    /**
     * Show configuration dialog
     */
    private void showConfigurationDialog() {
        ConfigurationDialog dialog = new ConfigurationDialog(
            SwingUtilities.getWindowAncestor(this), config, speciesManager);
        dialog.setVisible(true);
    }
    
    /**
     * Show import dialog
     */
    private void showImportDialog() {
        if (!config.isDataRootConfigured()) {
            JOptionPane.showMessageDialog(this, 
                I18n.t("main.message.configurationRequired"),
                I18n.t("main.dialogTitle.configurationRequired"), JOptionPane.WARNING_MESSAGE);
            showConfigurationDialog();
            return;
        }
        
        SpeciesImportDialog dialog = new SpeciesImportDialog(
            SwingUtilities.getWindowAncestor(this), speciesManager);
        dialog.setVisible(true);
    }

    /**
     * Removed methods: showSearchDialog, showValidationDialog, showPerformanceDialog, showHelpDialog
     * These features were deemed unnecessary for the current application scope
     */
    
    /**
     * Refresh all data
     */
    private void refreshData() {
        SwingUtilities.invokeLater(() -> {
            setStatus("main.status.refreshing");
            
            // Refresh species manager
            speciesManager.loadSpeciesData();
            
            // Clear any search filters and update tree
            speciesTreePanel.clearFilter();
            
            // Clear info panel
            speciesInfoPanel.setSpecies(null);
            
            int count = speciesManager.getSpeciesCount();
            setStatus("main.status.loaded", "count", count);
        });
    }
    
    /**
     * Set the status message by translation key. The key and its arguments are
     * kept so the message can be redrawn after a language switch.
     */
    private void setStatus(String key, Object... args) {
        statusKey = key;
        statusArgs = args == null ? new Object[0] : args;
        statusLabel.setText(I18n.t(statusKey, statusArgs));
    }

    /**
     * Rebuilds the text of the always-open main window after a language switch.
     * Dialogs are created per use, so they pick the new language automatically.
     */
    private void applyLanguage() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::applyLanguage);
            return;
        }
        speciesTreePanel.applyLanguage();
        // The overview shows generated text and many static labels; recreating the
        // panel is cheaper and safer than writing a setter for every label.
        speciesInfoPanel = new SpeciesInfoPanel(speciesManager);
        removeAll();
        setupLayout();
        SpeciesTreePanel.SelectionContext context = speciesTreePanel.getCurrentSelectionContext();
        if (context != null) {
            speciesInfoPanel.applyTreeSelection(context);
        }
        statusLabel.setText(I18n.t(statusKey, statusArgs));
        revalidate();
        repaint();
    }
    
    // SpeciesManagerListener implementation
    
    @Override
    public void onSpeciesAdded(SpeciesInfo species) {
        SwingUtilities.invokeLater(() -> {
            speciesTreePanel.refreshTree();
            setStatus("main.status.speciesAdded", "name", species.getSpeciesDirectoryName());
        });
    }
    
    @Override
    public void onSpeciesRemoved(SpeciesInfo species) {
        SwingUtilities.invokeLater(() -> {
            speciesTreePanel.refreshTree();
            speciesInfoPanel.setSpecies(null);
            setStatus("main.status.speciesRemoved", "name", species.getSpeciesDirectoryName());
        });
    }
    
    @Override
    public void onSpeciesUpdated(SpeciesInfo species) {
        SwingUtilities.invokeLater(() -> {
            speciesTreePanel.refreshTree();
            if (speciesInfoPanel.getCurrentSpecies() == species) {
                speciesInfoPanel.setSpecies(species);
            }
            setStatus("main.status.speciesUpdated", "name", species.getSpeciesDirectoryName());
        });
    }
    
    @Override
    public void onDataDirectoryChanged(File newDir) {
        SwingUtilities.invokeLater(() -> {
            refreshData();
            setStatus("main.status.dataDirectoryChanged", "path", newDir.getAbsolutePath());
            
            // Update status panel
            removeAll();
            setupLayout();
            revalidate();
            repaint();
        });
    }
    
    
    /**
     * Main method for running as standalone application
     */
    /**
     * Get the species manager for external access (e.g., from Gene Viewer)
     */
    public SpeciesManager getSpeciesManager() {
        return speciesManager;
    }
    
    public static void main(String[] args) {
        RuntimeLogManager.initialize();
        // Resolve the interface language before any window is constructed.
        I18n.initialize();
        Thread.setDefaultUncaughtExceptionHandler(SimpleGenomeHubMainPanel::handleUnexpectedError);

        SwingUtilities.invokeLater(() -> {
            try {
                SimpleGenomeHubFontManager.install();

                JFrame frame = new JFrame("SimpleGenomeHub");
                mainFrame = frame;
                frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                frame.setSize(1510, 860);
                frame.setLocationRelativeTo(null);

                SimpleGenomeHubMainPanel mainPanel = new SimpleGenomeHubMainPanel();
                frame.add(mainPanel);

                try {
                    File iconFile = ApplicationLayout.findFirstExistingAppFile(
                        "assets" + File.separator + "icons" + File.separator + "app.png",
                        "assets" + File.separator + "icons" + File.separator + "windows" + File.separator + "SimpleGenomeHub.ico"
                    );
                    if (iconFile != null) {
                        frame.setIconImage(new ImageIcon(iconFile.getAbsolutePath()).getImage());
                    }
                } catch (Exception ignored) {
                    // An icon failure must not prevent the application from starting.
                }

                frame.setVisible(true);
            } catch (Throwable error) {
                handleUnexpectedError(Thread.currentThread(), error);
            }
        });
    }

    private static void handleUnexpectedError(Thread thread, Throwable error) {
        RuntimeLogManager.logUncaughtException(thread, error);
        SwingUtilities.invokeLater(() -> {
            if (!ERROR_DIALOG_VISIBLE.compareAndSet(false, true)) {
                return;
            }
            try {
                RuntimeLogDialog.showUnexpectedError(mainFrame, error);
            } finally {
                ERROR_DIALOG_VISIBLE.set(false);
            }
        });
    }
}
