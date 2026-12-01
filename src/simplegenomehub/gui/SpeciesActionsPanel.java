package simplegenomehub.gui;

import simplegenomehub.i18n.I18n;

import javax.swing.*;
import java.awt.*;

final class SpeciesActionsPanel extends JPanel {

    private static final String MENU_SUFFIX = " \u25BE";

    private final JButton fileOperationsButton;
    private final JButton sequenceLookupButton;
    private final JButton expressionDataButton;
    private final JButton functionAnnotationButton;
    private final JButton geneSetButton;
    private final JButton geneViewerButton;
    private final JButton genomeAnalysisButton;
    private final JButton blastAnalysisButton;
    private final JButton populationAnalysisButton;

    SpeciesActionsPanel() {
        Dimension buttonSize = new Dimension(162, 30);
        fileOperationsButton = createMenuButton(I18n.t("speciesInfo.actions.fileOperations"), buttonSize);
        sequenceLookupButton = createMenuButton(I18n.t("speciesInfo.actions.sequenceTools"), buttonSize);
        expressionDataButton = createMenuButton(I18n.t("speciesInfo.actions.geneExpression"), buttonSize);
        functionAnnotationButton = createMenuButton(I18n.t("speciesInfo.actions.functionAnnotation"), buttonSize);
        geneSetButton = createMenuButton(I18n.t("speciesInfo.actions.geneSet"), buttonSize);
        geneViewerButton = createMenuButton(I18n.t("speciesInfo.actions.geneInfo"), buttonSize);
        genomeAnalysisButton = createMenuButton(I18n.t("speciesInfo.actions.genomeAnalysis"), buttonSize);
        blastAnalysisButton = SimpleGenomeHubUi.createSoftButton(I18n.t("speciesInfo.actions.blastAnalysis"), buttonSize);
        populationAnalysisButton = createMenuButton(I18n.t("speciesInfo.actions.populationAnalysis"), buttonSize);

        setupLayout();
    }

    private JButton createMenuButton(String label, Dimension buttonSize) {
        return SimpleGenomeHubUi.createSoftButton(label + MENU_SUFFIX, buttonSize);
    }

    private void setupLayout() {
        setOpaque(false);
        setLayout(new BorderLayout(0, 10));

        Color titleColor = new Color(79, 122, 68);
        JLabel titleLabel = new JLabel(I18n.t("speciesInfo.actions.title"));
        titleLabel.setForeground(titleColor);
        titleLabel.setFont(SimpleGenomeHubStyle.FONT_SANS_BOLD_18);

        JPanel headerPanel = new JPanel(new BorderLayout(14, 0));
        headerPanel.setOpaque(false);
        headerPanel.add(titleLabel, BorderLayout.WEST);
        headerPanel.add(SpeciesInfoUiSupport.createSolidAccentBar(titleColor), BorderLayout.CENTER);
        add(headerPanel, BorderLayout.NORTH);

        JPanel buttonsPanel = new JPanel(new GridLayout(3, 3, 12, 12));
        buttonsPanel.setOpaque(false);
        buttonsPanel.add(fileOperationsButton);
        buttonsPanel.add(sequenceLookupButton);
        buttonsPanel.add(geneViewerButton);
        buttonsPanel.add(expressionDataButton);
        buttonsPanel.add(functionAnnotationButton);
        buttonsPanel.add(genomeAnalysisButton);
        buttonsPanel.add(populationAnalysisButton);
        buttonsPanel.add(blastAnalysisButton);
        buttonsPanel.add(geneSetButton);

        add(buttonsPanel, BorderLayout.CENTER);
    }

    JButton getFileOperationsButton() {
        return fileOperationsButton;
    }

    JButton getSequenceLookupButton() {
        return sequenceLookupButton;
    }

    JButton getExpressionDataButton() {
        return expressionDataButton;
    }

    JButton getFunctionAnnotationButton() {
        return functionAnnotationButton;
    }

    JButton getGeneSetButton() {
        return geneSetButton;
    }

    JButton getGeneViewerButton() {
        return geneViewerButton;
    }

    JButton getGenomeAnalysisButton() {
        return genomeAnalysisButton;
    }

    JButton getBlastAnalysisButton() {
        return blastAnalysisButton;
    }

    JButton getPopulationAnalysisButton() {
        return populationAnalysisButton;
    }

    void setAllEnabled(boolean enabled) {
        fileOperationsButton.setEnabled(enabled);
        sequenceLookupButton.setEnabled(enabled);
        expressionDataButton.setEnabled(enabled);
        functionAnnotationButton.setEnabled(enabled);
        geneSetButton.setEnabled(enabled);
        geneViewerButton.setEnabled(enabled);
        genomeAnalysisButton.setEnabled(enabled);
        blastAnalysisButton.setEnabled(enabled);
        populationAnalysisButton.setEnabled(enabled);
    }

    void updateButtonStates(boolean fileOperationsEnabled,
                            boolean sequenceLookupEnabled,
                            boolean expressionDataEnabled,
                            boolean functionAnnotationEnabled,
                            boolean geneSetEnabled,
                            boolean geneViewerEnabled,
                            boolean genomeAnalysisEnabled,
                            boolean blastAnalysisEnabled,
                            boolean populationAnalysisEnabled) {
        fileOperationsButton.setEnabled(fileOperationsEnabled);
        sequenceLookupButton.setEnabled(sequenceLookupEnabled);
        expressionDataButton.setEnabled(expressionDataEnabled);
        functionAnnotationButton.setEnabled(functionAnnotationEnabled);
        geneSetButton.setEnabled(geneSetEnabled);
        geneViewerButton.setEnabled(geneViewerEnabled);
        genomeAnalysisButton.setEnabled(genomeAnalysisEnabled);
        blastAnalysisButton.setEnabled(blastAnalysisEnabled);
        populationAnalysisButton.setEnabled(populationAnalysisEnabled);
    }
}
