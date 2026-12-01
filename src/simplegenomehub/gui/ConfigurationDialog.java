/*
 * Configuration Dialog
 */
package simplegenomehub.gui;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.i18n.I18n;
import simplegenomehub.model.SpeciesManager;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;

/**
 * Configuration dialog for SimpleGenomeHub settings
 * Allows users to configure data directory and other settings
 * 
 * @author SimpleGenomeHub
 */
public class ConfigurationDialog extends JDialog {
    
    private SimpleGenomeHubConfig config;
    private SpeciesManager speciesManager;
    
    // Components
    private JTextField dataDirectoryField;
    private JButton browseButton;
    private JButton testButton;
    private JLabel statusLabel;
    private JButton okButton;
    private JButton cancelButton;
    private JButton applyButton;
    
    // Original values for cancel functionality
    private File originalDataDir;
    
    /**
     * Constructor
     */
    public ConfigurationDialog(Window parent, SimpleGenomeHubConfig config, SpeciesManager speciesManager) {
        super(parent, I18n.t("dialog.configuration.title"), ModalityType.APPLICATION_MODAL);
        
        this.config = config;
        this.speciesManager = speciesManager;
        this.originalDataDir = config.getDataRootDir();
        
        initializeComponents();
        setupLayout();
        setupEventHandlers();
        loadCurrentSettings();
        
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(600, 400);
        setLocationRelativeTo(parent);
    }
    
    /**
     * Initialize components
     */
    private void initializeComponents() {
        dataDirectoryField = new JTextField(40);
        browseButton = new JButton(I18n.t("common.browse"));
        testButton = new JButton(I18n.t("dialog.configuration.button.testDirectory"));
        statusLabel = new JLabel(I18n.t("common.ready"));
        
        okButton = new JButton(I18n.t("common.ok"));
        cancelButton = new JButton(I18n.t("common.cancel"));
        applyButton = new JButton(I18n.t("common.apply"));
        
        // Set preferred sizes
        browseButton.setPreferredSize(new Dimension(100, 25));
        testButton.setPreferredSize(new Dimension(120, 25));
        okButton.setPreferredSize(new Dimension(80, 25));
        cancelButton.setPreferredSize(new Dimension(80, 25));
        applyButton.setPreferredSize(new Dimension(80, 25));
    }
    
    /**
     * Setup layout
     */
    private void setupLayout() {
        setLayout(new BorderLayout());
        
        // Main content panel
        JPanel mainPanel = new JPanel(new BorderLayout());
        mainPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        // Data directory configuration panel
        JPanel dataDirPanel = createDataDirectoryPanel();
        mainPanel.add(dataDirPanel, BorderLayout.NORTH);
        
        // Information panel
        JPanel infoPanel = createInformationPanel();
        mainPanel.add(infoPanel, BorderLayout.CENTER);
        
        add(mainPanel, BorderLayout.CENTER);
        
        // Button panel
        JPanel buttonPanel = createButtonPanel();
        add(buttonPanel, BorderLayout.SOUTH);
        
        // Status panel
        JPanel statusPanel = createStatusPanel();
        add(statusPanel, BorderLayout.NORTH);
    }
    
    /**
     * Create data directory configuration panel
     */
    private JPanel createDataDirectoryPanel() {
        JPanel panel = new JPanel();
        panel.setBorder(new TitledBorder(I18n.t("dialog.configuration.section.dataDirectory")));
        panel.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        
        // Description
        JTextArea descArea = new JTextArea(I18n.t("dialog.configuration.description"));
        descArea.setEditable(false);
        descArea.setOpaque(false);
        descArea.setFont(SimpleGenomeHubStyle.plain(descArea.getFont(), 11f));
        descArea.setBorder(BorderFactory.createEmptyBorder(5, 5, 10, 5));
        
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        panel.add(descArea, gbc);
        
        // Data directory label and field
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.WEST;
        panel.add(new JLabel(I18n.t("dialog.configuration.label.dataDirectory")), gbc);
        
        gbc.gridx = 1; gbc.gridy = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        gbc.insets = new Insets(5, 10, 5, 5);
        panel.add(dataDirectoryField, gbc);
        
        gbc.gridx = 2; gbc.gridy = 1;
        gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        gbc.insets = new Insets(5, 0, 5, 0);
        panel.add(browseButton, gbc);
        
        // Test button
        gbc.gridx = 1; gbc.gridy = 2;
        gbc.fill = GridBagConstraints.NONE; gbc.weightx = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(5, 10, 10, 5);
        panel.add(testButton, gbc);
        
        return panel;
    }
    
    /**
     * Create information panel
     */
    private JPanel createInformationPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new TitledBorder(I18n.t("dialog.configuration.section.current")));
        
        JTextArea infoArea = new JTextArea();
        infoArea.setEditable(false);
        infoArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        infoArea.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        updateInfoArea(infoArea);
        
        JScrollPane scrollPane = new JScrollPane(infoArea);
        scrollPane.setPreferredSize(new Dimension(550, 150));
        panel.add(scrollPane, BorderLayout.CENTER);
        
        return panel;
    }
    
    /**
     * Create status panel
     */
    private JPanel createStatusPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        panel.setBorder(BorderFactory.createEtchedBorder());
        panel.add(new JLabel(I18n.t("dialog.configuration.label.status")));
        panel.add(statusLabel);
        return panel;
    }
    
    /**
     * Create button panel
     */
    private JPanel createButtonPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        panel.setBorder(BorderFactory.createEtchedBorder());
        
        panel.add(applyButton);
        panel.add(Box.createHorizontalStrut(10));
        panel.add(okButton);
        panel.add(cancelButton);
        
        return panel;
    }
    
    /**
     * Setup event handlers
     */
    private void setupEventHandlers() {
        browseButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                browseForDirectory();
            }
        });
        
        testButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                testDirectory();
            }
        });
        
        okButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (applySettings()) {
                    dispose();
                }
            }
        });
        
        cancelButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                cancelChanges();
            }
        });
        
        applyButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                applySettings();
            }
        });
    }
    
    /**
     * Load current settings into the dialog
     */
    private void loadCurrentSettings() {
        File currentDataDir = config.getDataRootDir();
        if (currentDataDir != null) {
            dataDirectoryField.setText(currentDataDir.getAbsolutePath());
        } else {
            dataDirectoryField.setText("");
        }
        
        updateStatus(I18n.t("dialog.configuration.status.loaded"));
    }
    
    /**
     * Browse for data directory
     */
    private void browseForDirectory() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setDialogTitle(I18n.t("dialog.configuration.dialogTitle.selectDataDirectory"));
        
        // Set initial directory
        String currentPath = dataDirectoryField.getText();
        if (!currentPath.isEmpty()) {
            File currentDir = new File(currentPath);
            if (currentDir.exists()) {
                fileChooser.setCurrentDirectory(currentDir);
            }
        }
        
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedDir = fileChooser.getSelectedFile();
            dataDirectoryField.setText(selectedDir.getAbsolutePath());
            updateStatus(I18n.t("dialog.configuration.status.directorySelected", "name", selectedDir.getName()));
        }
    }
    
    /**
     * Test the selected directory
     */
    private void testDirectory() {
        String dirPath = dataDirectoryField.getText().trim();
        if (dirPath.isEmpty()) {
            updateStatus(I18n.t("dialog.configuration.status.noDirectory"));
            return;
        }
        
        File dir = new File(dirPath);
        
        // Test directory requirements
        StringBuilder results = new StringBuilder(I18n.t("dialog.configuration.test.header"));
        boolean allTestsPassed = true;
        
        // Test 1: Directory exists or can be created
        if (dir.exists()) {
            if (dir.isDirectory()) {
                results.append(I18n.t("dialog.configuration.test.exists"));
            } else {
                results.append(I18n.t("dialog.configuration.test.notDirectory"));
                allTestsPassed = false;
            }
        } else {
            try {
                if (dir.mkdirs()) {
                    results.append(I18n.t("dialog.configuration.test.created"));
                } else {
                    results.append(I18n.t("dialog.configuration.test.cannotCreate"));
                    allTestsPassed = false;
                }
            } catch (SecurityException e) {
                results.append(I18n.t("dialog.configuration.test.permissionDenied"));
                allTestsPassed = false;
            }
        }
        
        // Test 2: No spaces in path
        if (dirPath.contains(" ")) {
            results.append(I18n.t("dialog.configuration.test.containsSpaces"));
            allTestsPassed = false;
        } else {
            results.append(I18n.t("dialog.configuration.test.noSpaces"));
        }
        
        // Test 3: English characters only
        if (dirPath.matches("^[\\x00-\\x7F]*$")) {
            results.append(I18n.t("dialog.configuration.test.englishOnly"));
        } else {
            results.append(I18n.t("dialog.configuration.test.nonEnglish"));
            allTestsPassed = false;
        }
        
        // Test 4: Directory is writable
        if (dir.exists() && dir.canWrite()) {
            results.append(I18n.t("dialog.configuration.test.writable"));
        } else {
            results.append(I18n.t("dialog.configuration.test.notWritable"));
            allTestsPassed = false;
        }
        
        // Test 5: Try creating a test file
        try {
            File testFile = new File(dir, "test_write_permissions.tmp");
            if (testFile.createNewFile()) {
                testFile.delete();
                results.append(I18n.t("dialog.configuration.test.writeConfirmed"));
            } else {
                results.append(I18n.t("dialog.configuration.test.cannotCreateTestFile"));
                allTestsPassed = false;
            }
        } catch (Exception e) {
            results.append(I18n.t("dialog.configuration.test.writeFailed", "error", e.getMessage()));
            allTestsPassed = false;
        }
        
        results.append("\n");
        if (allTestsPassed) {
            results.append(I18n.t("dialog.configuration.test.passed"));
            updateStatus(I18n.t("dialog.configuration.status.testPassed"));
        } else {
            results.append(I18n.t("dialog.configuration.test.failed"));
            updateStatus(I18n.t("dialog.configuration.status.testFailed"));
        }
        
        // Show results
        JTextArea resultArea = new JTextArea(results.toString());
        resultArea.setEditable(false);
        resultArea.setFont(SimpleGenomeHubStyle.FONT_MONOSPACED_PLAIN_12);
        
        JScrollPane scrollPane = new JScrollPane(resultArea);
        scrollPane.setPreferredSize(new Dimension(400, 250));
        
        JOptionPane.showMessageDialog(this, scrollPane, I18n.t("dialog.configuration.dialogTitle.testResults"),
            allTestsPassed ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }
    
    /**
     * Apply settings
     */
    private boolean applySettings() {
        String dirPath = dataDirectoryField.getText().trim();
        
        if (dirPath.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                I18n.t("dialog.configuration.message.noDirectory"),
                I18n.t("dialog.configuration.dialogTitle.configurationError"), JOptionPane.ERROR_MESSAGE);
            return false;
        }
        
        File newDataDir = new File(dirPath);
        
        // Validate and set new directory
        if (speciesManager.setDataRootDirectory(newDataDir)) {
            updateStatus(I18n.t("dialog.configuration.status.applied"));
            
            // Update info area
            Component[] components = getContentPane().getComponents();
            for (Component comp : components) {
                if (comp instanceof JPanel) {
                    updateInfoPanels((Container) comp);
                }
            }
            
            return true;
        } else {
            updateStatus(I18n.t("dialog.configuration.status.applyFailed"));
            return false;
        }
    }
    
    /**
     * Cancel changes and revert to original settings
     */
    private void cancelChanges() {
        if (originalDataDir != null) {
            dataDirectoryField.setText(originalDataDir.getAbsolutePath());
        } else {
            dataDirectoryField.setText("");
        }
        
        updateStatus(I18n.t("dialog.configuration.status.cancelled"));
        dispose();
    }
    
    /**
     * Update status label
     */
    private void updateStatus(String message) {
        statusLabel.setText(message);
    }
    
    /**
     * Update information area with current configuration
     */
    private void updateInfoArea(JTextArea infoArea) {
        StringBuilder info = new StringBuilder();
        
        info.append(I18n.t("dialog.configuration.info.header"));
        info.append("========================\n\n");
        
        // Data directory info
        File dataDir = config.getDataRootDir();
        if (dataDir != null) {
            info.append(I18n.t("dialog.configuration.info.dataDirectory", "path", dataDir.getAbsolutePath())).append("\n");
            info.append(I18n.t("dialog.configuration.info.directoryExists",
                "value", dataDir.exists() ? I18n.t("common.yes") : I18n.t("common.no"))).append("\n");
            info.append(I18n.t("dialog.configuration.info.directoryWritable",
                "value", dataDir.canWrite() ? I18n.t("common.yes") : I18n.t("common.no"))).append("\n");
        } else {
            info.append(I18n.t("dialog.configuration.info.dataDirectory", "path", I18n.t("common.notConfigured")));
        }
        
        info.append("\n");
        
        // Species count
        int speciesCount = speciesManager.getSpeciesCount();
        info.append(I18n.t("dialog.configuration.info.speciesCount", "count", speciesCount)).append("\n");
        
        // Configuration file info
        File configFile = config.getConfigFile();
        info.append(I18n.t("dialog.configuration.info.configurationFile", "path", configFile.getAbsolutePath())).append("\n");
        info.append(I18n.t("dialog.configuration.info.configFileExists",
                "value", configFile.exists() ? I18n.t("common.yes") : I18n.t("common.no"))).append("\n");
        
        infoArea.setText(info.toString());
    }
    
    /**
     * Recursively update info panels
     */
    private void updateInfoPanels(Container container) {
        for (Component comp : container.getComponents()) {
            if (comp instanceof JTextArea && 
                comp.getParent().getParent() instanceof JScrollPane) {
                updateInfoArea((JTextArea) comp);
            } else if (comp instanceof Container) {
                updateInfoPanels((Container) comp);
            }
        }
    }
}
