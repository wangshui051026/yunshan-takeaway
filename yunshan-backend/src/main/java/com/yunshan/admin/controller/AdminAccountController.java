package com.yunshan.admin.controller;

import com.yunshan.admin.dto.AdminAccountDTO;
import com.yunshan.admin.dto.PasswordDTO;
import com.yunshan.admin.service.AdminAccountService;
import com.yunshan.admin.service.OperationLogService;
import com.yunshan.admin.vo.AdminVO;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 后台账号管理：仅超级管理员（role=1）可进。
 *
 * <p>权限判定放在这里而不是只靠前端隐藏菜单 —— 前端隐藏只是「看不见」，
 * 拿运营账号直接打接口照样能改，那就等于没权限。
 */
@RestController
@RequestMapping("/api/admin/account")
public class AdminAccountController {

    private static final int ROLE_SUPER = 1;

    private final AdminAccountService adminAccountService;
    private final OperationLogService operationLogService;

    public AdminAccountController(AdminAccountService adminAccountService,
                                  OperationLogService operationLogService) {
        this.adminAccountService = adminAccountService;
        this.operationLogService = operationLogService;
    }

    @GetMapping("/list")
    public Result<List<AdminVO>> list(@RequestAttribute(AuthInterceptor.ATTR_ROLE) Integer role) {
        requireSuper(role);
        return Result.ok(adminAccountService.list());
    }

    @PostMapping
    public Result<AdminVO> create(@RequestAttribute(AuthInterceptor.ATTR_ROLE) Integer role,
                                  @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long operatorId,
                                  @Valid @RequestBody AdminAccountDTO dto) {
        requireSuper(role);
        AdminVO vo = adminAccountService.create(dto);
        operationLogService.record(operatorId, "account", "新增后台账号 " + vo.getUsername(), dto, true);
        return Result.ok(vo);
    }

    @PutMapping("/{id}")
    public Result<AdminVO> update(@RequestAttribute(AuthInterceptor.ATTR_ROLE) Integer role,
                                  @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long operatorId,
                                  @PathVariable Long id,
                                  @Valid @RequestBody AdminAccountDTO dto) {
        requireSuper(role);
        AdminVO vo = adminAccountService.update(id, dto, operatorId);
        operationLogService.record(operatorId, "account", "编辑后台账号 " + vo.getUsername(), dto, true);
        return Result.ok(vo);
    }

    @PostMapping("/{id}/status")
    public Result<AdminVO> setStatus(@RequestAttribute(AuthInterceptor.ATTR_ROLE) Integer role,
                                     @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long operatorId,
                                     @PathVariable Long id,
                                     @RequestParam Integer value) {
        requireSuper(role);
        AdminVO vo = adminAccountService.setStatus(id, value, operatorId);
        operationLogService.record(operatorId, "account",
                (value == 1 ? "启用" : "停用") + "后台账号 " + vo.getUsername(), null, true);
        return Result.ok(vo);
    }

    @PostMapping("/{id}/password")
    public Result<Void> resetPassword(@RequestAttribute(AuthInterceptor.ATTR_ROLE) Integer role,
                                      @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long operatorId,
                                      @PathVariable Long id,
                                      @Valid @RequestBody PasswordDTO dto) {
        requireSuper(role);
        adminAccountService.resetPassword(id, dto.getPassword());
        // 密码本身不进日志，只记动作
        operationLogService.record(operatorId, "account", "重置账号密码 id=" + id, null, true);
        return Result.ok(null);
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@RequestAttribute(AuthInterceptor.ATTR_ROLE) Integer role,
                               @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long operatorId,
                               @PathVariable Long id) {
        requireSuper(role);
        adminAccountService.delete(id, operatorId);
        operationLogService.record(operatorId, "account", "删除后台账号 id=" + id, null, true);
        return Result.ok(null);
    }

    private void requireSuper(Integer role) {
        if (role == null || role != ROLE_SUPER) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只有超级管理员可以管理账号");
        }
    }
}
