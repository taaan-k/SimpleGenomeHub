package simplegenomehub.population.fst.chart.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 轨道模型：表示一个标签纸轨道
 */
public class TrackModel {
    /** 轨道（大卡牌）默认高度 */
    public static final int DEFAULT_HEIGHT = 250;
    public static final int MIN_HEIGHT = 90;
    public static final int MAX_HEIGHT = 800;

    private final String id;
    private String title;
    private final List<PlotItem> items;
    private TrackModelListener listener;
    private int height = DEFAULT_HEIGHT;   // 当前显示高度（像素）
    private int baseHeight = DEFAULT_HEIGHT; // 未缩放的基准高度
    private boolean collapsed = false;     // 折叠：Y轴按数据最大值收紧
    
    public interface TrackModelListener {
        void onItemsChanged();
    }
    
    public TrackModel(String id) {
        this(id, DEFAULT_HEIGHT);
    }

    /**
     * @param baseHeight 未缩放的基准高度；显示高度由 {@link #applyZoom(double)} 计算
     */
    public TrackModel(String id, int baseHeight) {
        this.id = id;
        this.items = new ArrayList<>();
        this.baseHeight = Math.max(1, baseHeight);
        this.height = clampHeight(this.baseHeight);
    }
    
    public String getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    /** 当前显示高度（像素，可拖拽上下边界调整） */
    public int getHeight() { return height; }

    /** 显示高度的底层设置入口：只改变当前像素高度，不改变未缩放基准高度。 */
    public void setHeight(int height) {
        int h = clampHeight(height);
        if (h != this.height) {
            this.height = h;
            notifyListener();
        }
    }

    /** 未缩放的基准高度。滚轮缩放始终基于它计算，避免反复缩放后高度漂移。 */
    public int getBaseHeight() { return baseHeight; }

    /** 设置未缩放的基准高度；显示高度需再调用 {@link #applyZoom(double)}。 */
    public void setBaseHeight(int baseHeight) {
        this.baseHeight = Math.max(1, baseHeight);
    }

    /**
     * 按统一缩放倍数计算显示高度。
     * 始终从 {@link #getBaseHeight()} 重新计算，因此放大到边界再缩回来不会丢失原始高度。
     */
    public void applyZoom(double zoom) {
        if (!Double.isFinite(zoom) || zoom <= 0) {
            return;
        }
        setHeight((int) Math.round(baseHeight * zoom));
    }

    private static int clampHeight(int height) {
        return Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, height));
    }

    /** 是否折叠（Y轴只画到比数据最大值大的刻度） */
    public boolean isCollapsed() { return collapsed; }
    public void setCollapsed(boolean collapsed) {
        if (this.collapsed != collapsed) {
            this.collapsed = collapsed;
            notifyListener();
        }
    }
    
    public void setListener(TrackModelListener listener) {
        this.listener = listener;
    }
    
    public List<PlotItem> getItems() {
        return new ArrayList<>(items);
    }
    
    public void addItem(PlotItem item) {
        if (item != null && !items.contains(item)) {
            items.add(item);
            notifyListener();
        }
    }
    
    public void removeItem(PlotItem item) {
        if (items.remove(item)) {
            notifyListener();
        }
    }
    
    public void removeItem(String dataSetId) {
        if (items.removeIf(item -> item.getDataSetId().equals(dataSetId))) {
            notifyListener();
        }
    }
    
    public void moveItem(int fromIndex, int toIndex) {
        if (fromIndex < 0 || fromIndex >= items.size() ||
            toIndex < 0 || toIndex >= items.size() ||
            fromIndex == toIndex) {
            return;
        }
        PlotItem item = items.remove(fromIndex);
        items.add(toIndex, item);
        notifyListener();
    }
    
    public void moveItemToPosition(PlotItem item, int targetIndex) {
        int currentIndex = items.indexOf(item);
        if (currentIndex < 0) return;
        moveItem(currentIndex, targetIndex);
    }
    
    public boolean isEmpty() {
        return items.isEmpty();
    }
    
    private void notifyListener() {
        if (listener != null) {
            listener.onItemsChanged();
        }
    }
}
