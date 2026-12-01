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
import com.wozai.shibie.entity.CfgKeyword;
import com.wozai.shibie.service.CfgKeywordService;

/**
 * 接口层：cfg_keyword 资源（对应需求卡第 5 条）。
 * 只做参数接收与返回包装，不含匹配逻辑。
 */
@RestController
@RequestMapping("/api/cfg/keyword")
public class CfgKeywordController {

    private final CfgKeywordService service;

    public CfgKeywordController(CfgKeywordService service) {
        this.service = service;
    }

    @GetMapping("/page")
    public ApiResponse<PageResult<CfgKeyword>> page(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(service.page(page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<CfgKeyword> get(@PathVariable Integer id) {
        return ApiResponse.ok(service.get(id));
    }

    @PutMapping
    public ApiResponse<CfgKeyword> save(@RequestBody CfgKeyword body) {
        return ApiResponse.ok(service.save(body));
    }
}
