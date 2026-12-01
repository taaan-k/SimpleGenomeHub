package simplegenomehub.population.fst.chart.model;

import simplegenomehub.population.fst.chart.FSTChromosomeRange;
import simplegenomehub.population.fst.chart.FSTWindow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * 基因组上下文：管理全局坐标系、染色体信息、选择状态等。
 * <p>
 * 这里的“参考窗口”是本次显示的统一窗口网格。染色体尺子、坐标轴分隔线、位置红线以及
 * 所有卡片的显示序号都以它为准，因此重排染色体时必须同时重排这份列表和每个卡片的数据。
 */
public class GenomeContext {
    private final List<FSTWindow> referenceWindows; // 参考窗口列表（用于X映射）
    private List<FSTChromosomeRange.ChromosomeRange> chromRanges;
    private String selectedChromosome;
    private PositionLine positionLine;
    private List<String> chromosomeOrder; // 染色体显示顺序

    public GenomeContext(List<FSTWindow> referenceWindows) {
        // 复制一份，保证尺子拖拽重排时可以安全地就地调整顺序。
        this.referenceWindows = referenceWindows == null
            ? new ArrayList<>() : new ArrayList<>(referenceWindows);
        this.chromRanges = FSTChromosomeRange.buildChromosomeRangesOnce(this.referenceWindows);
        this.selectedChromosome = null;
        this.positionLine = null;
        // 初始化染色体顺序
        this.chromosomeOrder = new ArrayList<>();
        for (FSTChromosomeRange.ChromosomeRange range : chromRanges) {
            if (!chromosomeOrder.contains(range.chrom)) {
                chromosomeOrder.add(range.chrom);
            }
        }
    }

    public List<FSTChromosomeRange.ChromosomeRange> getChromRanges() {
        return chromRanges;
    }

    public List<FSTWindow> getReferenceWindows() {
        return referenceWindows;
    }

    public String getSelectedChromosome() {
        return selectedChromosome;
    }

    public void setSelectedChromosome(String chromosome) {
        this.selectedChromosome = chromosome;
    }

    public PositionLine getPositionLine() {
        return positionLine;
    }

    public void setPositionLine(PositionLine positionLine) {
        this.positionLine = positionLine;
    }

    public List<String> getChromosomeOrder() {
        return new ArrayList<>(chromosomeOrder);
    }

    /**
     * 按新的染色体顺序重排参考窗口，并重建染色体范围。
     * <p>
     * 返回的置换数组表示“新列表第 i 位来自旧列表第 permutation[i] 位”。调用方必须用
     * 同一个置换重排所有卡片的数据，否则尺子、坐标轴和点位会再次错开。
     *
     * @param newOrder 新的染色体顺序；必须与当前染色体集合完全一致
     * @return 置换数组；参数不合法时返回 {@code null}，此时不会做任何修改
     */
    public int[] reorderChromosomes(List<String> newOrder) {
        if (newOrder == null) {
            return null;
        }

        int windowCount = referenceWindows.size();
        if (windowCount == 0) {
            if (!newOrder.isEmpty()) {
                return null;
            }
            chromosomeOrder = new ArrayList<>();
            chromRanges = FSTChromosomeRange.buildChromosomeRangesOnce(referenceWindows);
            return new int[0];
        }

        LinkedHashMap<String, List<Integer>> indexesByChromosome = new LinkedHashMap<>();
        for (int i = 0; i < windowCount; i++) {
            FSTWindow window = referenceWindows.get(i);
            if (window == null) {
                return null;
            }
            indexesByChromosome.computeIfAbsent(window.getChrom(), key -> new ArrayList<>()).add(i);
        }

        if (newOrder.size() != indexesByChromosome.size()) {
            return null;
        }
        Set<String> requested = new HashSet<>(newOrder);
        if (requested.size() != newOrder.size() || !requested.equals(indexesByChromosome.keySet())) {
            return null;
        }

        int[] permutation = new int[windowCount];
        int next = 0;
        for (String chromosome : newOrder) {
            for (int index : indexesByChromosome.get(chromosome)) {
                permutation[next++] = index;
            }
        }

        FSTWindow[] original = referenceWindows.toArray(new FSTWindow[0]);
        for (int i = 0; i < windowCount; i++) {
            referenceWindows.set(i, original[permutation[i]]);
        }
        chromRanges = FSTChromosomeRange.buildChromosomeRangesOnce(referenceWindows);
        chromosomeOrder = new ArrayList<>(newOrder);
        return permutation;
    }

    /**
     * 位置线信息
     */
    public static class PositionLine {
        public final String chromosome;
        public final int position1;
        public final int position2;

        public PositionLine(String chromosome, int position1) {
            this(chromosome, position1, -1);
        }

        public PositionLine(String chromosome, int position1, int position2) {
            this.chromosome = chromosome;
            this.position1 = position1;
            this.position2 = position2;
        }
    }
}
