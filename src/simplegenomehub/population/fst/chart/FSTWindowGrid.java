package simplegenomehub.population.fst.chart;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 所有结果卡片共用的窗口网格。
 * <p>
 * 各结果文件只包含“有数据”的窗口，因此 FST、PI、TajimaD、Logistic 的有效窗口集合可能不同。
 * 如果每张卡片都按自己的窗口数把数据铺满绘图宽度，染色体分隔线、尺子和位置红线就会与
 * 卡片自己的点位错开。这里把参与显示的所有窗口取并集，生成一套规范窗口；每张卡片再按
 * 规范窗口展开，缺失位置用值为 {@code NaN} 的占位窗口补齐。这样所有卡片的“显示序号”
 * 与同一套染色体边界完全一致。
 * <p>
 * 占位窗口是共享的不可变对象，只用于占位；渲染、命中测试、阈值和坐标轴最大值都会跳过
 * 非有限值。
 */
public final class FSTWindowGrid {

    private FSTWindowGrid() {
    }

    /**
     * 生成规范窗口列表。
     *
     * @param reference      参考窗口（通常是第一张 FST 卡片），决定染色体首次出现的顺序
     * @param fstGroups      FST 卡片组
     * @param piGroups       PI 卡片组
     * @param tajimaDGroups  TajimaD 卡片组
     * @param logisticGroups Logistic 卡片组
     * @return 按染色体首次出现顺序、同染色体内按起点升序排列的规范窗口
     */
    public static List<FSTWindow> build(List<FSTWindow> reference,
                                        List<List<FSTWindow>> fstGroups,
                                        List<List<FSTWindow>> piGroups,
                                        List<List<FSTWindow>> tajimaDGroups,
                                        List<List<FSTWindow>> logisticGroups) {
        LinkedHashMap<String, TreeMap<Integer, Integer>> windowsByChromosome = new LinkedHashMap<>();
        collectWindows(reference, windowsByChromosome);
        collectGroups(fstGroups, windowsByChromosome);
        collectGroups(piGroups, windowsByChromosome);
        collectGroups(tajimaDGroups, windowsByChromosome);
        collectGroups(logisticGroups, windowsByChromosome);

        List<FSTWindow> canonical = new ArrayList<>();
        for (Map.Entry<String, TreeMap<Integer, Integer>> chromosome : windowsByChromosome.entrySet()) {
            String chrom = chromosome.getKey();
            for (Map.Entry<Integer, Integer> window : chromosome.getValue().entrySet()) {
                canonical.add(new FSTWindow(chrom, window.getKey(), window.getValue(), Double.NaN));
            }
        }
        return canonical;
    }

    /**
     * 把一组卡片对齐到规范窗口。
     *
     * @return 与规范窗口等长的新列表组；{@code null} 输入返回 {@code null}
     */
    public static List<List<FSTWindow>> alignGroup(List<FSTWindow> canonical,
                                                   List<List<FSTWindow>> group) {
        if (group == null) {
            return null;
        }
        List<FSTWindow> target = canonical == null ? new ArrayList<>() : canonical;
        Map<String, Map<Integer, Integer>> index = indexByChromosomeAndStart(target);
        List<List<FSTWindow>> aligned = new ArrayList<>(group.size());
        for (List<FSTWindow> windows : group) {
            aligned.add(alignOne(target, index, windows));
        }
        return aligned;
    }

    private static List<FSTWindow> alignOne(List<FSTWindow> canonical,
                                            Map<String, Map<Integer, Integer>> index,
                                            List<FSTWindow> windows) {
        FSTWindow[] aligned = new FSTWindow[canonical.size()];
        if (windows != null) {
            for (FSTWindow window : windows) {
                if (window == null) {
                    continue;
                }
                Map<Integer, Integer> starts = index.get(window.getChrom());
                if (starts == null) {
                    continue;
                }
                Integer target = starts.get(window.getStartPos());
                if (target != null && target >= 0 && target < aligned.length) {
                    aligned[target] = window;
                }
            }
        }
        for (int i = 0; i < aligned.length; i++) {
            if (aligned[i] == null) {
                aligned[i] = canonical.get(i);
            }
        }
        return new ArrayList<>(Arrays.asList(aligned));
    }

    private static Map<String, Map<Integer, Integer>> indexByChromosomeAndStart(
            List<FSTWindow> canonical) {
        Map<String, Map<Integer, Integer>> index = new HashMap<>();
        if (canonical != null) {
            for (int i = 0; i < canonical.size(); i++) {
                FSTWindow window = canonical.get(i);
                if (window == null) {
                    continue;
                }
                index.computeIfAbsent(window.getChrom(), key -> new HashMap<>())
                    .put(window.getStartPos(), i);
            }
        }
        return index;
    }

    private static void collectGroups(List<List<FSTWindow>> groups,
                                      LinkedHashMap<String, TreeMap<Integer, Integer>> target) {
        if (groups == null) {
            return;
        }
        for (List<FSTWindow> windows : groups) {
            collectWindows(windows, target);
        }
    }

    private static void collectWindows(List<FSTWindow> windows,
                                       LinkedHashMap<String, TreeMap<Integer, Integer>> target) {
        if (windows == null) {
            return;
        }
        for (FSTWindow window : windows) {
            if (window == null) {
                continue;
            }
            TreeMap<Integer, Integer> starts =
                target.computeIfAbsent(window.getChrom(), key -> new TreeMap<>());
            Integer previousEnd = starts.get(window.getStartPos());
            if (previousEnd == null || window.getEndPos() > previousEnd) {
                starts.put(window.getStartPos(), window.getEndPos());
            }
        }
    }
}
