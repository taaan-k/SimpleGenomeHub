package simplegenomehub.population.fst.chart;

import java.util.List;

public final class FSTPositionMapper {
    private FSTPositionMapper() {}

    /**
     * 根据染色体号和位置计算 x 坐标（plot 内偏移）。
     * <p>
     * 按窗口起点做插值；最后一个窗口用它的终点把位置映射到槽的右边界，
     * 这样整条染色体/整个浏览器范围的末端红线才能落在正确位置。
     */
    public static double calculateXFromPosition(
            List<FSTWindow> windows,
            String selectedChromosome,
            List<FSTChromosomeRange.ChromosomeRange> chromosomeRangesCache,
            FSTDisplayCache displayCache,
            int componentWidth,
            int preferredWidth,
            String chromosome,
            int position
    ) {
        if (windows == null || windows.isEmpty() || chromosome == null) return -1;

        // 若选中了染色体，且不匹配，直接不可见
        if (selectedChromosome != null && !chromosome.equals(selectedChromosome)) return -1;

        displayCache.ensure(selectedChromosome);

        int width = Math.max(componentWidth, preferredWidth);
        int plotWidth = width - 2 * FSTChartStyle.PADDING;

        int nDisplay = (selectedChromosome == null) ? windows.size() : displayCache.getDisplayCountUnsafe();
        if (nDisplay <= 0 || plotWidth <= 0) return -1;

        double scalePerIndex = FSTChartStyle.safeScalePerIndex(plotWidth, nDisplay);
        if (scalePerIndex <= 0) return -1;

        if (selectedChromosome != null) {
            int[] displayStartPos = displayCache.getDisplayStartPosUnsafe();
            if (displayStartPos == null || displayStartPos.length == 0) return -1;

            int idx = findFloorByStart(displayStartPos, position);
            if (idx < 0) return -1;

            int lastDisplayIndex = displayStartPos.length - 1;
            if (idx >= lastDisplayIndex) {
                // 最后一个窗口要映射到槽的右边界，而不是停在最后一个点上。
                // 否则整条染色体/整个浏览器范围的右端红线会短一截。
                // 窗口数不少于 10 时，这个槽的右边界就是绘图区右边界。
                int lastOriginalIndex =
                    displayCache.displayIndexToOriginalIndex(selectedChromosome, lastDisplayIndex);
                if (lastOriginalIndex < 0 || lastOriginalIndex >= windows.size()) {
                    return lastDisplayIndex * scalePerIndex;
                }
                FSTWindow lastWindow = windows.get(lastOriginalIndex);
                return lastSlotX(lastDisplayIndex, lastWindow.getStartPos(),
                                 lastWindow.getEndPos(), position, scalePerIndex);
            }

            int s0 = displayStartPos[idx];
            int s1 = displayStartPos[idx + 1];
            int step = s1 - s0;
            if (step <= 0) return idx * scalePerIndex;

            double frac = (double) (position - s0) / (double) step;
            if (frac < 0) frac = 0;
            if (frac > 1) frac = 1;
            return (idx + frac) * scalePerIndex;
        }

        // selectedChromosome == null：用 chromosomeRangesCache 找范围
        FSTChromosomeRange.ChromosomeRange range = null;
        for (FSTChromosomeRange.ChromosomeRange r : chromosomeRangesCache) {
            if (chromosome.equals(r.chrom)) {
                range = r;
                break;
            }
        }
        if (range == null) return -1;

        int lo = range.startIdx;
        int hi = range.endIdx;
        if (lo < 0 || hi < lo) return -1;

        int idx = findFloorByStartInWindows(windows, lo, hi, position);
        if (idx < 0) return -1;

        if (idx >= hi) {
            // 同上：最后一个窗口的末端要落在槽的右边界。
            FSTWindow lastWindow = windows.get(hi);
            return lastSlotX(hi, lastWindow.getStartPos(), lastWindow.getEndPos(),
                             position, scalePerIndex);
        }

        int s0 = windows.get(idx).getStartPos();
        int s1 = windows.get(idx + 1).getStartPos();
        int step = s1 - s0;
        if (step <= 0) return idx * scalePerIndex;

        double frac = (double) (position - s0) / (double) step;
        if (frac < 0) frac = 0;
        if (frac > 1) frac = 1;

        return (idx + frac) * scalePerIndex;
    }

    /** 最后一个窗口槽内的位置映射：从窗口起点到终点对应槽的左边界到右边界。 */
    private static double lastSlotX(int index, int start, int end, int position, double scale) {
        if (position <= start) {
            return index * scale;
        }
        if (end <= start) {
            return (index + 1) * scale;
        }
        double fraction = (double) (position - start) / (double) (end - start);
        if (fraction < 0) fraction = 0;
        if (fraction > 1) fraction = 1;
        return (index + fraction) * scale;
    }

    /** 返回 start[i] <= pos 的最大 i；若 pos 小于最小 start，则返回 0 */
    private static int findFloorByStart(int[] starts, int pos) {
        int n = starts.length;
        if (n == 0) return -1;
        if (pos <= starts[0]) return 0;
        if (pos >= starts[n - 1]) return n - 1;

        int l = 0, r = n - 1;
        while (l <= r) {
            int m = (l + r) >>> 1;
            int v = starts[m];
            if (v == pos) return m;
            if (v < pos) l = m + 1;
            else r = m - 1;
        }
        return r;
    }

    /** 在 windows[lo..hi]（同染色体、startPos递增）里返回 startPos <= pos 的最大 index；若 pos 小于 lo 的 startPos 则返回 lo */
    private static int findFloorByStartInWindows(List<FSTWindow> windows, int lo, int hi, int pos) {
        int sLo = windows.get(lo).getStartPos();
        if (pos <= sLo) return lo;
        int sHi = windows.get(hi).getStartPos();
        if (pos >= sHi) return hi;

        int l = lo, r = hi;
        while (l <= r) {
            int m = (l + r) >>> 1;
            int v = windows.get(m).getStartPos();
            if (v == pos) return m;
            if (v < pos) l = m + 1;
            else r = m - 1;
        }
        return r;
    }
}
