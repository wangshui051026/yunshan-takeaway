package com.yunshan.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.admin.dto.AdminAccountDTO;
import com.yunshan.admin.entity.Admin;
import com.yunshan.admin.mapper.AdminMapper;
import com.yunshan.admin.vo.AdminVO;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 后台账号管理（W4）。只有超级管理员（role=1）能进这一块。
 *
 * <p>三条防呆规则，都是为了"别把最后一个管理员锁在门外"：
 * <ol>
 *   <li>不能停用/删除自己；</li>
 *   <li>系统里必须至少留一个「启用状态的超级管理员」；</li>
 *   <li>改密码走独立接口，不和改资料混在一起。</li>
 * </ol>
 */
@Service
public class AdminAccountService {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountService.class);

    private static final int ROLE_SUPER = 1;
    private static final int ROLE_OPERATOR = 2;

    private final AdminMapper adminMapper;
    private final BCryptPasswordEncoder passwordEncoder;

    public AdminAccountService(AdminMapper adminMapper, BCryptPasswordEncoder passwordEncoder) {
        this.adminMapper = adminMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public List<AdminVO> list() {
        List<Admin> admins = adminMapper.selectList(
                new LambdaQueryWrapper<Admin>().orderByAsc(Admin::getRole).orderByAsc(Admin::getId));
        List<AdminVO> result = new ArrayList<>(admins.size());
        for (Admin admin : admins) {
            result.add(toVO(admin));
        }
        return result;
    }

    @Transactional
    public AdminVO create(AdminAccountDTO dto) {
        if (dto.getPassword() == null || dto.getPassword().length() < 6) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "新增账号必须设置至少 6 位的密码");
        }
        ensureUsernameFree(dto.getUsername(), null);

        Admin admin = new Admin();
        admin.setUsername(dto.getUsername().trim());
        admin.setPassword(passwordEncoder.encode(dto.getPassword()));
        admin.setName(dto.getName().trim());
        admin.setPhone(emptyToNull(dto.getPhone()));
        admin.setRole(normalizeRole(dto.getRole()));
        admin.setStatus(dto.getStatus() == null || dto.getStatus() != 0 ? 1 : 0);
        adminMapper.insert(admin);
        log.info("新增后台账号 id={} username={} role={}", admin.getId(), admin.getUsername(), admin.getRole());
        return toVO(adminMapper.selectById(admin.getId()));
    }

    @Transactional
    public AdminVO update(Long id, AdminAccountDTO dto, Long operatorId) {
        Admin admin = require(id);
        if (!admin.getUsername().equals(dto.getUsername())) {
            ensureUsernameFree(dto.getUsername(), id);
            admin.setUsername(dto.getUsername().trim());
        }
        // 不能把自己降级：降完就再也进不来账号管理页
        if (id.equals(operatorId) && hasRole(admin, ROLE_SUPER) && normalizeRole(dto.getRole()) != ROLE_SUPER) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "不能取消自己的超级管理员身份");
        }
        if (hasRole(admin, ROLE_SUPER) && normalizeRole(dto.getRole()) != ROLE_SUPER) {
            ensureAnotherSuperAdmin(id);
        }
        admin.setName(dto.getName().trim());
        admin.setPhone(emptyToNull(dto.getPhone()));
        admin.setRole(normalizeRole(dto.getRole()));
        adminMapper.updateById(admin);
        log.info("编辑后台账号 id={} username={}", id, admin.getUsername());
        return toVO(adminMapper.selectById(id));
    }

    @Transactional
    public AdminVO setStatus(Long id, Integer status, Long operatorId) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "状态只能是 0 停用或 1 启用");
        }
        Admin admin = require(id);
        if (status == 0) {
            if (id.equals(operatorId)) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "不能停用自己的账号");
            }
            if (hasRole(admin, ROLE_SUPER)) {
                ensureAnotherSuperAdmin(id);
            }
        }
        admin.setStatus(status);
        adminMapper.updateById(admin);
        log.info("后台账号 {} → {}", id, status == 1 ? "启用" : "停用");
        return toVO(adminMapper.selectById(id));
    }

    @Transactional
    public void resetPassword(Long id, String password) {
        if (password == null || password.length() < 6) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "密码至少 6 位");
        }
        Admin admin = require(id);
        admin.setPassword(passwordEncoder.encode(password));
        adminMapper.updateById(admin);
        log.info("重置后台账号密码 id={}", id);
    }

    @Transactional
    public void delete(Long id, Long operatorId) {
        Admin admin = require(id);
        if (id.equals(operatorId)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "不能删除自己的账号");
        }
        if (hasRole(admin, ROLE_SUPER)) {
            ensureAnotherSuperAdmin(id);
        }
        adminMapper.deleteById(id);
        log.info("删除后台账号 id={} username={}", id, admin.getUsername());
    }

    // ---------------- 内部 ----------------

    private Admin require(Long id) {
        Admin admin = id == null ? null : adminMapper.selectById(id);
        if (admin == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "账号不存在或已删除");
        }
        return admin;
    }

    private void ensureUsernameFree(String username, Long excludeId) {
        LambdaQueryWrapper<Admin> query = new LambdaQueryWrapper<Admin>()
                .eq(Admin::getUsername, username == null ? null : username.trim());
        if (excludeId != null) {
            query.ne(Admin::getId, excludeId);
        }
        Long exists = adminMapper.selectCount(query);
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "登录名「" + username + "」已被占用");
        }
    }

    /** 除了 excludeId 之外，必须还有至少一个启用的超级管理员。 */
    private void ensureAnotherSuperAdmin(Long excludeId) {
        Long others = adminMapper.selectCount(new LambdaQueryWrapper<Admin>()
                .eq(Admin::getRole, ROLE_SUPER)
                .eq(Admin::getStatus, 1)
                .ne(Admin::getId, excludeId));
        if (others == null || others == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "这是最后一个启用的超级管理员，停用或删除后将没人能管理后台");
        }
    }

    private boolean hasRole(Admin admin, int role) {
        return admin.getRole() != null && admin.getRole() == role;
    }

    private int normalizeRole(Integer role) {
        return role != null && role == ROLE_SUPER ? ROLE_SUPER : ROLE_OPERATOR;
    }

    private String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private AdminVO toVO(Admin admin) {
        AdminVO vo = new AdminVO();
        vo.setId(admin.getId());
        vo.setUsername(admin.getUsername());
        vo.setName(admin.getName());
        vo.setPhone(admin.getPhone());
        vo.setRole(admin.getRole());
        vo.setStatus(admin.getStatus());
        vo.setLastLoginTime(admin.getLastLoginTime());
        vo.setCreateTime(admin.getCreateTime());
        return vo;
    }
}
