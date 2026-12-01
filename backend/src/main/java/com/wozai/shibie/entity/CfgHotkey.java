package com.wozai.shibie.entity;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 对应表 cfg_hotkey（需求卡第 2 条：热键可改、改完记住）。
 */
public class CfgHotkey {

    private Integer id;
    private String hotkey;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private LocalDateTime updatedAt;

    public CfgHotkey() {
    }

    public CfgHotkey(Integer id, String hotkey, LocalDateTime updatedAt) {
        this.id = id;
        this.hotkey = hotkey;
        this.updatedAt = updatedAt;
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getHotkey() {
        return hotkey;
    }

    public void setHotkey(String hotkey) {
        this.hotkey = hotkey;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
