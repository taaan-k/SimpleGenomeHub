package simplegenomehub.population.fst;

import java.io.File;

/**
 * Notified when an FST run has written its result files.
 * <p>
 * The calculation dialog only knows the result folder. In the {@link PopulationFstRunner}
 * flow the result chart window is opened before this callback runs, so implementations are
 * limited to additional host-side updates (for example refreshing the data tree). Code that
 * creates {@link FST1JieMian1} directly is responsible for opening the result window itself.
 */
public interface FstResultHandler {

    /**
     * Called on the Swing event thread after a run has written its results.
     *
     * @param parameterDirectory the {@code w<window>_s<step>} folder holding the result files
     */
    void onResultsReady(File parameterDirectory);
}
