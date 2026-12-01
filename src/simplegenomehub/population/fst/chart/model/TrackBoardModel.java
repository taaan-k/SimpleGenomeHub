package simplegenomehub.population.fst.chart.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 轨道板模型：管理所有轨道
 */
public class TrackBoardModel {
    private final List<TrackModel> tracks;
    private int nextTrackId = 1;

    /** 当前纵向缩放倍数；新轨道创建时必须立即套用。 */
    private double zoom = 1.0;

    /** 新轨道的未缩放基准高度；用户手动调整某个轨道后会更新。 */
    private int preferredBaseHeight = TrackModel.DEFAULT_HEIGHT;
    
    public TrackBoardModel() {
        this.tracks = new ArrayList<>();
    }
    
    public List<TrackModel> getTracks() {
        return new ArrayList<>(tracks);
    }
    
    public TrackModel createTrack() {
        // 新轨道不能只拿 DEFAULT_HEIGHT：必须继承当前缩放倍数和最近的基准高度，
        // 否则在已有轨道缩放后新加入的卡片会保持原始高度。
        TrackModel track = new TrackModel("track_" + nextTrackId++, preferredBaseHeight);
        track.applyZoom(zoom);
        tracks.add(track);
        return track;
    }

    /** 记录当前纵向缩放倍数；之后创建的轨道会直接按该倍数计算显示高度。 */
    public void setZoom(double zoom) {
        if (Double.isFinite(zoom) && zoom > 0) {
            this.zoom = zoom;
        }
    }

    public double getZoom() {
        return zoom;
    }

    /** 设置新轨道使用的未缩放基准高度。 */
    public void setPreferredBaseHeight(int baseHeight) {
        this.preferredBaseHeight = Math.max(1, baseHeight);
    }

    public int getPreferredBaseHeight() {
        return preferredBaseHeight;
    }
    
    public void addTrack(TrackModel track) {
        if (track != null && !tracks.contains(track)) {
            track.applyZoom(zoom);
            tracks.add(track);
        }
    }
    
    public void removeTrack(String trackId) {
        tracks.removeIf(t -> t.getId().equals(trackId));
    }
    
    public void moveTrack(int fromIndex, int toIndex) {
        if (fromIndex < 0 || fromIndex >= tracks.size() ||
            toIndex < 0 || toIndex >= tracks.size() ||
            fromIndex == toIndex) {
            return;
        }
        TrackModel track = tracks.remove(fromIndex);
        tracks.add(toIndex, track);
    }
    
    public TrackModel getTrack(String trackId) {
        for (TrackModel track : tracks) {
            if (track.getId().equals(trackId)) {
                return track;
            }
        }
        return null;
    }
    
    public int getTrackIndex(String trackId) {
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).getId().equals(trackId)) {
                return i;
            }
        }
        return -1;
    }
}
