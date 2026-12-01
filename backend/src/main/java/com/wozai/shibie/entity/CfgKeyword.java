package com.wozai.shibie.entity;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 对应表 cfg_keyword（需求卡：按自定义内容画框 / 图片模式共用同一行配置）。
 * 字段与表设计一一对应，V1 只有一行。
 *
 * keyword 保留为"第一条启用项"，用于兼容旧接口；items 存全部条目（含停用项）。
 * mode 是本轮新增：TEXT=文字识别（默认），IMAGE=图片识别；threshold 只在 IMAGE 下生效。
 */
public class CfgKeyword {

    /** 文字识别模式（默认）。 */
    public static final String MODE_TEXT = "TEXT";
    /** 图片识别模式。 */
    public static final String MODE_IMAGE = "IMAGE";
    /** 图片模式相似度默认值（卡：0.6–0.95，默认 0.8）。 */
    public static final double DEFAULT_THRESHOLD = 0.8d;
    /** 字位微调默认值：不偏移、不缩放。 */
    public static final int DEFAULT_OFFSET_X = 0;
    public static final int DEFAULT_OFFSET_Y = 0;
    public static final double DEFAULT_SCALE_X = 1.0d;

    private Integer id;
    private String keyword;
    private String matchType;
    private Integer caseInsensitive;
    private List<CfgKeywordItem> items;
    private String mode;
    private Double threshold;
    /** 字位微调：只对"只框词"生效，整框左右平移的像素数（负=左）。 */
    private Integer offsetX;
    /** 字位微调：只对"只框词"生效，整框上下平移的像素数（负=上）。 */
    private Integer offsetY;
    /** 字位微调：只对"只框词"生效，以行框左边为原点把字位横向缩放（1.0=不动）。 */
    private Double scaleX;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;

    public CfgKeyword() {
    }

    public CfgKeyword(Integer id, String keyword, String matchType, Integer caseInsensitive, LocalDateTime updatedAt) {
        this(id, keyword, matchType, caseInsensitive, updatedAt, null, MODE_TEXT, DEFAULT_THRESHOLD);
    }

    public CfgKeyword(Integer id, String keyword, String matchType, Integer caseInsensitive, LocalDateTime updatedAt,
                      List<CfgKeywordItem> items) {
        this(id, keyword, matchType, caseInsensitive, updatedAt, items, MODE_TEXT, DEFAULT_THRESHOLD);
    }

    public CfgKeyword(Integer id, String keyword, String matchType, Integer caseInsensitive, LocalDateTime updatedAt,
                      List<CfgKeywordItem> items, String mode, Double threshold) {
        this.id = id;
        this.keyword = keyword;
        this.matchType = matchType;
        this.caseInsensitive = caseInsensitive;
        this.updatedAt = updatedAt;
        this.items = items;
        this.mode = mode;
        this.threshold = threshold;
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public String getMatchType() {
        return matchType;
    }

    public void setMatchType(String matchType) {
        this.matchType = matchType;
    }

    public Integer getCaseInsensitive() {
        return caseInsensitive;
    }

    public void setCaseInsensitive(Integer caseInsensitive) {
        this.caseInsensitive = caseInsensitive;
    }

    public List<CfgKeywordItem> getItems() {
        return items;
    }

    public void setItems(List<CfgKeywordItem> items) {
        this.items = items;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public Double getThreshold() {
        return threshold;
    }

    public void setThreshold(Double threshold) {
        this.threshold = threshold;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Integer getOffsetX() {
        return offsetX == null ? DEFAULT_OFFSET_X : offsetX;
    }

    public void setOffsetX(Integer offsetX) {
        this.offsetX = offsetX;
    }

    public Integer getOffsetY() {
        return offsetY == null ? DEFAULT_OFFSET_Y : offsetY;
    }

    public void setOffsetY(Integer offsetY) {
        this.offsetY = offsetY;
    }

    public Double getScaleX() {
        return scaleX == null ? DEFAULT_SCALE_X : scaleX;
    }

    public void setScaleX(Double scaleX) {
        this.scaleX = scaleX;
    }
}
