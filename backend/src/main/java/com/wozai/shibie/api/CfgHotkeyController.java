package com.wozai.shibie.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.wozai.shibie.common.ApiResponse;
import com.wozai.shibie.common.PageResult;
import com.wozai.shibie.entity.CfgHotkey;
import com.wozai.shibie.service.CfgHotkeyService;

/**
 * 接口层：cfg_hotkey 资源（对应需求卡第 2 条）。
 */
@RestController
@RequestMapping("/api/cfg/hotkey")
public class CfgHotkeyController {

    private final CfgHotkeyService service;

    public CfgHotkeyController(CfgHotkeyService service) {
        this.service = service;
    }

    @GetMapping("/page")
    public ApiResponse<PageResult<CfgHotkey>> page(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(service.page(page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<CfgHotkey> get(@PathVariable Integer id) {
        return ApiResponse.ok(service.get(id));
    }

    @PutMapping
    public ApiResponse<CfgHotkey> save(@RequestBody CfgHotkey body) {
        return ApiResponse.ok(service.save(body));
    }
}
