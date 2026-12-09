/*
 * Species Data Management
 */
package simplegenomehub.model;

import simplegenomehub.i18n.I18n;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.util.PopulationImportGuard;
import simplegenomehub.util.fileio.SpeciesDataVersionManager;
import simplegenomehub.util.performance.LazySpeciesLoader;
import simplegenomehub.util.performance.PerformanceMonitor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JOptionPane;

/**
 * Central manager for species data in SimpleGenomeHub
 * Handles loading, saving, and managing species collections
 * 
 * @author SimpleGenomeHub
 */
public class SpeciesManager {
    
    private static final Logger logger = Logger.getLogger(SpeciesManager.class.getName());

    /** How often a directory deletion is retried while Windows still holds a file open. */
    private static final int DELETION_ATTEMPTS = 4;

    private SimpleGenomeHubConfig config;
    private Map<String, SpeciesInfo> speciesMap;
    private List<SpeciesManagerListener> listeners;
    
    /**
     * Interface for species manager event listeners
     */
    public interface SpeciesManagerListener {
        void onSpeciesAdded(SpeciesInfo species);
        void onSpeciesRemoved(SpeciesInfo species);
        void onSpeciesUpdated(SpeciesInfo species);
        void onDataDirectoryChanged(File newDir);
    }
    
    /**
     * Constructor
     */
    public SpeciesManager() {
        this.config = SimpleGenomeHubConfig.getInstance();
        this.speciesMap = new HashMap<>();
        this.listeners = new ArrayList<>();
        
        loadSpeciesData();
    }
    
    /**
     * Add listener for species manager events
     */
    public void addListener(SpeciesManagerListener listener) {
        listeners.add(listener);
    }
    
    /**
     * Remove listener
     */
    public void removeListener(SpeciesManagerListener listener) {
        listeners.remove(listener);
    }
    
    /**
     * Load species data from configured data directory with performance optimization
     */
    public void loadSpeciesData() {
        PerformanceMonitor.startOperation("loadSpeciesData");
        speciesMap.clear();
        
        File dataDir = config.getDataRootDir();
        if (dataDir == null || !dataDir.exists()) {
            logger.info("No data directory configured or directory not found");
            PerformanceMonitor.endOperation("loadSpeciesData");
            return;
        }

        SpeciesDataVersionManager.migrateLegacyDataIfNeeded(dataDir);
        
        File[] speciesDirs = dataDir.listFiles(File::isDirectory);
        if (speciesDirs == null) {
            logger.warning("Cannot read data directory: " + dataDir.getAbsolutePath());
            PerformanceMonitor.endOperation("loadSpeciesData");
            return;
        }
        
        logger.info("Loading " + speciesDirs.length + " species directories...");
        int loadedCount = 0;
        
        // Use parallel stream for faster loading with many directories
        if (speciesDirs.length > 10) {
            Arrays.stream(speciesDirs)
                .parallel()
                .forEach(speciesDir -> {
                    SpeciesInfo species = LazySpeciesLoader.loadSpeciesLazy(speciesDir);
                    if (species != null) {
                        String key = getSpeciesKey(species.getSpeciesName(), species.getVersion());
                        synchronized(speciesMap) {
                            speciesMap.put(key, species);
                        }
                    }
                });
            loadedCount = speciesMap.size();
        } else {
            // Sequential loading for smaller datasets
            for (File speciesDir : speciesDirs) {
                SpeciesInfo species = LazySpeciesLoader.loadSpeciesLazy(speciesDir);
                if (species != null) {
                    String key = getSpeciesKey(species.getSpeciesName(), species.getVersion());
                    speciesMap.put(key, species);
                    loadedCount++;
                }
            }
        }
        
        // Start background preloading of genome data
        if (loadedCount > 0) {
            List<SpeciesInfo> allSpecies = new ArrayList<>(speciesMap.values());
            LazySpeciesLoader.preloadGenomeData(allSpecies);
        }
        
        long loadTime = PerformanceMonitor.endOperation("loadSpeciesData");
        logger.info(String.format("Loaded %d species in %d ms (%s)", 
            loadedCount, loadTime, LazySpeciesLoader.getCacheStats()));
        
        config.setIntProperty(SimpleGenomeHubConfig.LAST_SPECIES_COUNT, loadedCount);
        PerformanceMonitor.logStatus();
    }
    
    /**
     * Load species information from directory
     */
    private SpeciesInfo loadSpeciesFromDirectory(File speciesDir) {
        String dirName = speciesDir.getName();
        
        // Parse directory name (Species.version format)
        String[] parts = dirName.split("\\.", 2);
        if (parts.length != 2) {
            logger.warning("Invalid species directory name format: " + dirName);
            return null;
        }
        
        String speciesName = parts[0];
        String version = parts[1];
        
        // Create species info
        SpeciesInfo species = new SpeciesInfo(speciesName, version);
        species.initializeFileStructure(speciesDir.getParentFile());
        
        // Load genome data if stats file exists
        if (species.getStatsFile().exists()) {
            GenomeData genomeData = GenomeData.loadFromFile(species.getStatsFile());
            species.setGenomeData(genomeData);
        }
        
        // Set import time from directory creation time (approximation)
        try {
            long lastModified = speciesDir.lastModified();
            species.setImportTime(LocalDateTime.ofEpochSecond(
                lastModified / 1000, 0, java.time.ZoneOffset.systemDefault().getRules()
                .getOffset(java.time.Instant.ofEpochMilli(lastModified))));
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to determine import time for: " + dirName, e);
        }
        
        return species;
    }
    
    /**
     * Add new species to the system
     */
    public boolean addSpecies(SpeciesInfo species) {
        String error = addSpeciesSilently(species);
        if (error == null) {
            return true;
        }
        JOptionPane.showMessageDialog(null,
            error,
            I18n.t("common.error"), JOptionPane.ERROR_MESSAGE);
        return false;
    }

    /**
     * Registers a species without any user interaction.
     *
     * <p>Callers that run off the EDT — the import worker in particular — need a way to
     * learn why a species could not be created instead of having a modal dialog appear
     * from a background thread. The returned message is already localised; {@code null}
     * means the species was created.</p>
     */
    public String addSpeciesSilently(SpeciesInfo species) {
        if (species == null) {
            return I18n.t("model.species.message.nullSpecies");
        }

        String key = getSpeciesKey(species.getSpeciesName(), species.getVersion());

        if (speciesMap.containsKey(key)) {
            return I18n.t("model.species.message.exists", "name", species.getSpeciesDirectoryName());
        }

        if (!config.isDataRootConfigured()) {
            return I18n.t("model.species.message.configurationRequired");
        }

        species.initializeFileStructure(config.getDataRootDir());

        if (!species.createDirectoryStructure()) {
            return I18n.t("model.species.message.directoryCreateFailed",
                "name", species.getSpeciesDirectoryName());
        }

        speciesMap.put(key, species);

        for (SpeciesManagerListener listener : listeners) {
            listener.onSpeciesAdded(species);
        }

        logger.info("Added species: " + species.getSpeciesDirectoryName());
        config.setIntProperty(SimpleGenomeHubConfig.LAST_SPECIES_COUNT, speciesMap.size());

        return null;
    }

    /**
     * Removes a species and its files without confirmation or dialogs.
     *
     * <p>Used to roll back an import that failed half way: the caller needs the entry and
     * its directory gone, and must not be blocked by a confirmation prompt (the failure
     * itself is already being reported to the user).</p>
     *
     * @return true when a registered species was removed
     */
    public boolean discardSpecies(String speciesName, String version) {
        String key = getSpeciesKey(speciesName, version);
        SpeciesInfo species = speciesMap.remove(key);
        if (species == null) {
            return false;
        }

        boolean deleted = deleteDirectory(species.getSpeciesDir());
        if (!deleted) {
            logger.warning("Rolled back species but could not delete every file: "
                + species.getSpeciesDir());
        }

        for (SpeciesManagerListener listener : listeners) {
            listener.onSpeciesRemoved(species);
        }

        config.setIntProperty(SimpleGenomeHubConfig.LAST_SPECIES_COUNT, speciesMap.size());
        logger.info("Discarded species after a failed import: " + species.getSpeciesDirectoryName());
        return true;
    }
    
    /**
     * Remove species from the system
     */
    public boolean removeSpecies(String speciesName, String version) {
        String key = getSpeciesKey(speciesName, version);
        SpeciesInfo species = speciesMap.get(key);
        
        if (species == null) {
            return false;
        }
        
        // Confirm deletion
        int result = JOptionPane.showConfirmDialog(null, 
            I18n.t("model.species.message.confirmDelete", "name", species.getSpeciesDirectoryName()),
            I18n.t("model.species.dialogTitle.confirmDeletion"), 
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        
        if (result != JOptionPane.YES_OPTION) {
            return false;
        }

        return removeSpeciesWithoutConfirmation(speciesName, version);
    }

    /**
     * Remove species from the system without showing a confirmation dialog.
     * Caller is responsible for any UI confirmation.
     */
    public boolean removeSpeciesWithoutConfirmation(String speciesName, String version) {
        String key = getSpeciesKey(speciesName, version);
        SpeciesInfo species = speciesMap.get(key);

        if (species == null) {
            return false;
        }

        // A running population-data import stages a large file inside this directory.
        if (PopulationImportGuard.isBusy(species.getSpeciesDir())) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.busyDelete",
                    "reason", PopulationImportGuard.describeBusyFor(species.getSpeciesDir())),
                I18n.t("model.species.dialogTitle.importInProgress"), JOptionPane.WARNING_MESSAGE);
            return false;
        }

        // Delete directory structure
        boolean deleted = deleteDirectory(species.getSpeciesDir());
        if (!deleted) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.deletePartial", "name", species.getSpeciesDirectoryName()),
                I18n.t("model.species.dialogTitle.deletionWarning"), JOptionPane.WARNING_MESSAGE);
        }

        // Remove from collection
        speciesMap.remove(key);

        // Notify listeners
        for (SpeciesManagerListener listener : listeners) {
            listener.onSpeciesRemoved(species);
        }

        logger.info("Removed species: " + species.getSpeciesDirectoryName());
        config.setIntProperty(SimpleGenomeHubConfig.LAST_SPECIES_COUNT, speciesMap.size());

        return true;
    }
    
    /**
     * Update species information
     */
    public boolean updateSpecies(SpeciesInfo species) {
        if (species == null) {
            return false;
        }
        
        String key = getSpeciesKey(species.getSpeciesName(), species.getVersion());
        if (!speciesMap.containsKey(key)) {
            logger.warning("Cannot update unknown species: " + species.getSpeciesDirectoryName());
            return false;
        }
        
        if (!persistSpeciesArtifacts(species)) {
            return false;
        }
        
        // Update in collection
        speciesMap.put(key, species);
        
        // Notify listeners
        for (SpeciesManagerListener listener : listeners) {
            listener.onSpeciesUpdated(species);
        }
        
        logger.info("Updated species: " + species.getSpeciesDirectoryName());
        return true;
    }

    /**
     * Apply edited species information, including directory renaming when the
     * species name or version changes.
     */
    public boolean applySpeciesEdits(SpeciesInfo species, String newName, String newVersion, String newNotes) {
        if (species == null) {
            return false;
        }

        String normalizedNotes = (newNotes == null || newNotes.trim().isEmpty()) ? null : newNotes.trim();
        String oldName = species.getSpeciesName();
        String oldVersion = species.getVersion();
        String oldNotes = species.getNotes();

        boolean identityChanged = !oldName.equals(newName) || !oldVersion.equals(newVersion);
        if (!identityChanged) {
            species.setNotes(normalizedNotes);
            return updateSpecies(species);
        }

        // Renaming moves the genome directory, which would strand a running import's staged file.
        if (PopulationImportGuard.isBusy(species.getSpeciesDir())) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.busyRename",
                    "reason", PopulationImportGuard.describeBusyFor(species.getSpeciesDir())),
                I18n.t("model.species.dialogTitle.importInProgress"), JOptionPane.WARNING_MESSAGE);
            return false;
        }

        if (!config.isDataRootConfigured()) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.configurationRequired"),
                I18n.t("model.species.dialogTitle.configurationRequired"), JOptionPane.ERROR_MESSAGE);
            return false;
        }

        String oldKey = getSpeciesKey(oldName, oldVersion);
        if (!speciesMap.containsKey(oldKey)) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.notFound", "name", oldName + "." + oldVersion),
                I18n.t("model.species.dialogTitle.notFound"), JOptionPane.ERROR_MESSAGE);
            return false;
        }

        String newKey = getSpeciesKey(newName, newVersion);
        if (!oldKey.equals(newKey) && speciesMap.containsKey(newKey)) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.exists", "name", newName + "." + newVersion),
                I18n.t("model.species.dialogTitle.exists"), JOptionPane.WARNING_MESSAGE);
            return false;
        }

        File dataRoot = config.getDataRootDir();
        if (dataRoot == null || !dataRoot.exists()) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.dataRootUnavailable"),
                I18n.t("model.species.dialogTitle.directoryNotAvailable"), JOptionPane.ERROR_MESSAGE);
            return false;
        }

        File sourceDir = species.getSpeciesDir() != null
            ? species.getSpeciesDir()
            : new File(dataRoot, oldName + "." + oldVersion);
        File targetDir = new File(dataRoot, newName + "." + newVersion);
        boolean sameDirectoryTarget = sourceDir.getAbsolutePath().equalsIgnoreCase(targetDir.getAbsolutePath());

        if (!sourceDir.exists()) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.directoryNotFound", "path", sourceDir.getAbsolutePath()),
                I18n.t("model.species.dialogTitle.directoryNotFound"), JOptionPane.ERROR_MESSAGE);
            return false;
        }

        if (!sameDirectoryTarget && targetDir.exists()) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.targetExists", "path", targetDir.getAbsolutePath()),
                I18n.t("model.species.dialogTitle.directoryExists"), JOptionPane.WARNING_MESSAGE);
            return false;
        }

        List<MoveOperation> moveOperations = new ArrayList<>();
        String oldPrefix = oldName + "." + oldVersion;
        String newPrefix = newName + "." + newVersion;

        try {
            renamePrefixedEntries(new File(sourceDir, "Sequence"), oldPrefix, newPrefix, moveOperations);
            renamePrefixedEntries(new File(sourceDir, "Annotation"), oldPrefix, newPrefix, moveOperations);
            moveWithRecord(sourceDir.toPath(), targetDir.toPath(), moveOperations);

            species.setSpeciesName(newName);
            species.setVersion(newVersion);
            species.setNotes(normalizedNotes);
            species.initializeFileStructure(dataRoot);

            if (!persistSpeciesArtifacts(species)) {
                throw new IOException("Failed to save species metadata after renaming.");
            }

            speciesMap.remove(oldKey);
            speciesMap.put(newKey, species);
            LazySpeciesLoader.clearCache();

            for (SpeciesManagerListener listener : listeners) {
                listener.onSpeciesUpdated(species);
            }

            logger.info("Renamed species: " + oldPrefix + " -> " + species.getSpeciesDirectoryName());
            return true;

        } catch (IOException e) {
            rollbackMoves(moveOperations);
            species.setSpeciesName(oldName);
            species.setVersion(oldVersion);
            species.setNotes(oldNotes);
            species.initializeFileStructure(dataRoot);

            logger.log(Level.WARNING, "Failed to rename species from " + oldName + "." + oldVersion
                + " to " + newName + "." + newVersion, e);
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.saveFailed", "error", e.getMessage()),
                I18n.t("model.species.dialogTitle.saveFailed"), JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }
    
    /**
     * Get species by name and version
     */
    public SpeciesInfo getSpecies(String speciesName, String version) {
        String key = getSpeciesKey(speciesName, version);
        return speciesMap.get(key);
    }
    
    /**
     * Get all species as sorted list
     */
    public List<SpeciesInfo> getAllSpecies() {
        List<SpeciesInfo> species = new ArrayList<>(speciesMap.values());
        species.sort((s1, s2) -> {
            int nameComparison = s1.getSpeciesName().compareToIgnoreCase(s2.getSpeciesName());
            if (nameComparison != 0) {
                return nameComparison;
            }
            return s1.getVersion().compareToIgnoreCase(s2.getVersion());
        });
        return species;
    }
    
    /**
     * Check if species exists
     */
    public boolean hasSpecies(String speciesName, String version) {
        String key = getSpeciesKey(speciesName, version);
        return speciesMap.containsKey(key);
    }
    
    /**
     * Get species count
     */
    public int getSpeciesCount() {
        return speciesMap.size();
    }
    
    /**
     * Set data root directory and reload species
     */
    public boolean setDataRootDirectory(File newDir) {
        // Switching the root reloads every data unit while an import may still be publishing.
        if (PopulationImportGuard.isAnyBusy()) {
            JOptionPane.showMessageDialog(null,
                I18n.t("model.species.message.busyDataDirectory",
                    "reason", PopulationImportGuard.describeAnyBusy()),
                I18n.t("model.species.dialogTitle.importInProgress"), JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (config.setDataRootDir(newDir)) {
            loadSpeciesData();
            
            // Notify listeners
            for (SpeciesManagerListener listener : listeners) {
                listener.onDataDirectoryChanged(newDir);
            }
            
            return true;
        }
        return false;
    }
    
    /**
     * Get current data root directory
     */
    public File getDataRootDirectory() {
        return config.getDataRootDir();
    }
    
    /**
     * Generate unique species key
     */
    private String getSpeciesKey(String speciesName, String version) {
        return speciesName.toLowerCase() + "." + version.toLowerCase();
    }

    private boolean persistSpeciesArtifacts(SpeciesInfo species) {
        if (species.getSpeciesDir() == null) {
            logger.warning("Cannot persist species without an initialized directory");
            return false;
        }

        if (!species.createDirectoryStructure()) {
            logger.warning("Failed to ensure directory structure for: " + species.getSpeciesDirectoryName());
            return false;
        }

        if (species.getGenomeData() != null && species.getStatsFile() != null) {
            species.getGenomeData().saveToFile(species.getStatsFile());
        }

        SpeciesMetadata metadata = SpeciesMetadata.fromSpeciesInfo(species);
        if (!metadata.saveToFile(species.getSpeciesDir())) {
            logger.warning("Failed to save metadata for: " + species.getSpeciesDirectoryName());
            return false;
        }

        return true;
    }

    private void renamePrefixedEntries(File dir, String oldPrefix, String newPrefix,
                                       List<MoveOperation> moveOperations) throws IOException {
        if (dir == null || !dir.isDirectory() || oldPrefix.equals(newPrefix)) {
            return;
        }

        File[] entries = dir.listFiles(file -> file.getName().startsWith(oldPrefix + "."));
        if (entries == null || entries.length == 0) {
            return;
        }

        Arrays.sort(entries, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File entry : entries) {
            String oldName = entry.getName();
            String newName = newPrefix + oldName.substring(oldPrefix.length());
            moveWithRecord(entry.toPath(), new File(dir, newName).toPath(), moveOperations);
        }
    }

    private void moveWithRecord(Path source, Path target, List<MoveOperation> moveOperations) throws IOException {
        movePath(source, target);
        moveOperations.add(new MoveOperation(source, target));
    }

    private void rollbackMoves(List<MoveOperation> moveOperations) {
        ListIterator<MoveOperation> iterator = moveOperations.listIterator(moveOperations.size());
        while (iterator.hasPrevious()) {
            MoveOperation operation = iterator.previous();
            try {
                if (Files.exists(operation.target)) {
                    movePath(operation.target, operation.source);
                }
            } catch (IOException rollbackError) {
                logger.log(Level.WARNING, "Failed to rollback move: " + operation.target + " -> "
                    + operation.source, rollbackError);
            }
        }
    }

    private void movePath(Path source, Path target) throws IOException {
        if (source.equals(target)) {
            return;
        }

        Path sourceAbsolute = source.toAbsolutePath();
        Path targetAbsolute = target.toAbsolutePath();

        if (sourceAbsolute.toString().equalsIgnoreCase(targetAbsolute.toString())) {
            Path tempTarget = targetAbsolute.resolveSibling(targetAbsolute.getFileName() + ".rename_tmp");
            int suffix = 0;
            while (Files.exists(tempTarget)) {
                suffix++;
                tempTarget = targetAbsolute.resolveSibling(targetAbsolute.getFileName() + ".rename_tmp_" + suffix);
            }

            Files.move(sourceAbsolute, tempTarget);
            try {
                Files.move(tempTarget, targetAbsolute);
            } catch (IOException e) {
                try {
                    Files.move(tempTarget, sourceAbsolute);
                } catch (IOException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
            return;
        }

        Files.move(sourceAbsolute, targetAbsolute);
    }
    
    /**
     * Get performance report
     */
    public String getPerformanceReport() {
        return PerformanceMonitor.getPerformanceReport();
    }
    
    /**
     * Clear performance caches to free memory
     */
    public void clearPerformanceCache() {
        LazySpeciesLoader.clearCache();
        PerformanceMonitor.clear();
        
        // Force garbage collection
        long freedMemory = PerformanceMonitor.forceGarbageCollection();
        logger.info("Performance cache cleared, freed " + (freedMemory / 1024 / 1024) + "MB");
    }
    
    /**
     * Get memory and cache statistics
     */
    public String getCacheStats() {
        StringBuilder stats = new StringBuilder();
        stats.append(PerformanceMonitor.getMemoryStats()).append("\n");
        stats.append(LazySpeciesLoader.getCacheStats());
        return stats.toString();
    }
    
    /**
     * Shutdown performance utilities
     */
    public void shutdown() {
        LazySpeciesLoader.shutdown();
        logger.info("Species manager shutdown complete");
    }
    
    /**
     * Recursively delete directory
     */
    /**
     * Deletes a directory tree, retrying the files Windows still holds open.
     *
     * <p>TBtools keeps its FASTA index ({@code *.TBtools.fa.fai}) behind a finalizer, so
     * deleting a species right after an extraction fails with "file in use" until that
     * object is collected. A rollback that leaves the directory half deleted is worse than
     * a short pause, so the deletion asks the GC for help and retries a few times.</p>
     */
    private boolean deleteDirectory(File dir) {
        if (dir == null || !dir.exists()) {
            return true;
        }

        for (int attempt = 0; attempt < DELETION_ATTEMPTS; attempt++) {
            if (deleteDirectoryOnce(dir)) {
                return true;
            }
            // Give finalizers a chance to release index files before retrying.
            System.gc();
            try {
                Thread.sleep(120L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return !dir.exists();
            }
        }
        return !dir.exists();
    }

    /** One deletion pass; returns true when nothing of the tree is left. */
    private boolean deleteDirectoryOnce(File dir) {
        boolean success = true;
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (!file.exists()) {
                        continue;
                    }
                    if (file.isDirectory()) {
                        success &= deleteDirectoryOnce(file);
                    } else {
                        success &= file.delete() || !file.exists();
                    }
                }
            }
        }
        success &= dir.delete() || !dir.exists();
        return success;
    }

    private static final class MoveOperation {
        private final Path source;
        private final Path target;

        private MoveOperation(Path source, Path target) {
            this.source = source;
            this.target = target;
        }
    }
}
