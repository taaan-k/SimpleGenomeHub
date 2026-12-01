/*
 * Post-import workspace launcher
 * Turns a finished import into the next visible step instead of leaving the user
 * in front of the species panel.
 */
package simplegenomehub.gui;

import simplegenomehub.model.GeneAnnotationData.AnnotationType;
import simplegenomehub.model.SpeciesInfo;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.logging.Logger;

/**
 * Opens the workspace that belongs to a dataset right after that dataset was imported.
 * <p>
 * Every import dialog writes its files and closes; without a continuation the user is
 * returned to the species panel and has to find the matching menu entry again. Each helper
 * below opens the management page of the imported data type on the event dispatch thread and
 * preselects the dataset that was just written, so browsing or analysis is one click away.
 * <p>
 * The launchers never throw: a workspace that fails to open must not look like a failed import.
 */
final class ImportWorkspaceLauncher {

    private static final Logger logger = Logger.getLogger(ImportWorkspaceLauncher.class.getName());

    private ImportWorkspaceLauncher() {
    }

    /**
     * Opens the expression data manager and selects the imported experiment.
     *
     * @param experimentId id of the experiment written by the import; may be null
     */
    static void openExpressionWorkspace(Window owner, SpeciesInfo species, String experimentId) {
        runAfterImport("expression", () -> {
            ExpressionDataPanel panel = new ExpressionDataPanel(owner, species);
            panel.selectExperiment(experimentId);
            panel.setVisible(true);
        });
    }

    /**
     * Opens the functional annotation browser filtered to the annotation type just imported.
     *
     * @param type annotation type written by the import; when null the unfiltered view is shown
     */
    static void openAnnotationWorkspace(Window owner, SpeciesInfo species, AnnotationType type) {
        runAfterImport("functional annotation", () -> {
            AnnotationDataPanel panel = new AnnotationDataPanel(owner, species);
            if (type != null) {
                panel.setInitialTypeFilter(type);
            }
            panel.setVisible(true);
        });
    }

    /**
     * Opens the population variation workspace and selects the imported VCF dataset.
     *
     * @param vcfFile file written by the import; may be null
     */
    static void openPopulationWorkspace(Window owner, SpeciesInfo species, File vcfFile) {
        runAfterImport("population VCF", () -> {
            PopulationVariationDialog dialog = new PopulationVariationDialog(owner, species);
            dialog.selectDataset(vcfFile);
            dialog.setVisible(true);
        });
    }

    private static void runAfterImport(String workspaceName, Runnable openAction) {
        // The import dialog may still be finishing its own window-close handling.
        SwingUtilities.invokeLater(() -> {
            try {
                openAction.run();
            } catch (RuntimeException e) {
                logger.warning("Data was imported, but the " + workspaceName
                    + " workspace could not be opened: " + e);
            }
        });
    }
}