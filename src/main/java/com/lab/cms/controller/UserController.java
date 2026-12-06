package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.AssignRoleDTO;
import com.lab.cms.dto.PasswordResetDTO;
import com.lab.cms.dto.StatusDTO;
import com.lab.cms.dto.UserQueryDTO;
import com.lab.cms.dto.UserSaveDTO;
import com.lab.cms.dto.UserUpdateDTO;
import com.lab.cms.service.GrantExpireService;
import com.lab.cms.service.UserImportService;
import com.lab.cms.service.UserService;
import com.lab.cms.util.CsvUtil;
import com.lab.cms.vo.TemporaryGrantVO;
import com.lab.cms.vo.UserVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 用户管理接口。
 *
 * <p>每个方法最多挂三套注解，各自解决一件事：
 * <ul>
 *   <li>{@code @RequirePermission}：<b>能不能调</b>这个接口（垂直越权防护）</li>
 *   <li>{@code @RepeatSubmit}：<b>能不能再调一次</b>（双击 / 网络重试，只挂在写接口上）</li>
 *   <li>{@code @OperLog}：调了之后<b>留下痕迹</b>（谁、什么时候、成功没有）</li>
 * </ul>
 * 数据层面"能看到哪些用户"由 Service 上的 {@code @DataScope} 控制，不在这层。
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    @Autowired
    private UserService userService;

    @Autowired
    private GrantExpireService grantExpireService;

    @Autowired
    private UserImportService userImportService;

    /** 分页查询（受数据权限约束） */
    @GetMapping
    @RequirePermission("system:user:list")
    public Result<PageResult<UserVO>> page(UserQueryDTO query) {
        return Result.success(userService.page(query));
    }

    /** 下拉选项（登录即可，供审批/分配角色弹窗选择人员） */
    @GetMapping("/options")
    public Result<List<UserVO>> options() {
        return Result.success(userService.options());
    }

    /**
     * 导出用户（CSV，Excel 可直接打开）。
     *
     * <p>三个细节：
     * <ul>
     *   <li>不套 {@code Result}：文件下载要的是二进制体，套一层 JSON 就没法存成 csv；</li>
     *   <li>用 {@code filename*=UTF-8''} 传中文文件名（HTTP 头是 Latin-1，直接写中文会乱码）；</li>
     *   <li>数据权限与列表一致：别人的部门导不出来。</li>
     * </ul>
     */
    @GetMapping("/export")
    @RequirePermission("system:user:export")
    @OperLog(module = "用户管理", type = OperType.EXPORT, desc = "导出用户")
    public ResponseEntity<byte[]> export(UserQueryDTO query) {
        byte[] csv = userService.exportCsv(query);
        String fileName = "users-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
        String encoded = CsvUtil.encodeFileName(fileName);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + encoded)
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .body(csv);
    }

    /**
     * 批量导入用户（CSV 文本）。
     *
     * <p>用 {@code text/csv} 请求体而不是 multipart 文件上传：纯 SSM 下 multipart 需要额外注册
     * {@code MultipartResolver} 与 {@code MultipartConfigElement}，而"文本 CSV"同样能覆盖
     * "从 Excel 复制粘贴一列导入"的真实场景，联调成本更低。
     * 真实项目若要传 xlsx，再补 POI + multipart 即可，解析层不动。
     *
     * <p>返回逐行结果（成功几条、失败第几行为什么），不是"整体成功/整体失败"。
     */
    @PostMapping(value = "/import", consumes = "text/csv")
    @RequirePermission("system:user:add")
    @RepeatSubmit(interval = 2000)
    @OperLog(module = "用户管理", type = OperType.IMPORT, desc = "批量导入用户", saveParams = false)
    public Result<com.lab.cms.vo.UserImportResultVO> importUsers(@RequestBody String csvText) {
        com.lab.cms.vo.UserImportResultVO result = userImportService.importCsv(csvText);
        return Result.success(
                String.format("导入完成：成功 %d 条，失败 %d 条",
                        result.getSuccess() == null ? 0 : result.getSuccess(),
                        result.getFailed() == null ? 0 : result.getFailed()),
                result);
    }

    /** 详情 */
    @GetMapping("/{id}")
    @RequirePermission("system:user:list")
    public Result<UserVO> detail(@PathVariable("id") Long id) {
        return Result.success(userService.detail(id));
    }

    /** 新增 */
    @PostMapping
    @RequirePermission("system:user:add")
    @RepeatSubmit
    @OperLog(module = "用户管理", type = OperType.CREATE, desc = "新增用户", saveParams = false)
    public Result<Long> create(@Valid @RequestBody UserSaveDTO dto) {
        return Result.success("新增成功", userService.create(dto));
    }

    /** 修改 */
    @PutMapping("/{id}")
    @RequirePermission("system:user:edit")
    @RepeatSubmit
    @OperLog(module = "用户管理", type = OperType.UPDATE, desc = "修改用户")
    public Result<Void> update(@PathVariable("id") Long id,
                               @Valid @RequestBody UserUpdateDTO dto) {
        userService.update(id, dto);
        return Result.success("修改成功", null);
    }

    /** 删除（逻辑删除） */
    @DeleteMapping("/{id}")
    @RequirePermission("system:user:delete")
    @OperLog(module = "用户管理", type = OperType.DELETE, desc = "删除用户")
    public Result<Void> delete(@PathVariable("id") Long id) {
        userService.delete(id);
        return Result.success("删除成功", null);
    }

    /** 批量删除（逐个走同一套校验，不绕过"不能删自己/不能删超管"） */
    @DeleteMapping
    @RequirePermission("system:user:delete")
    @OperLog(module = "用户管理", type = OperType.DELETE, desc = "批量删除用户")
    public Result<Integer> batchDelete(@RequestBody List<Long> ids) {
        int count = userService.batchDelete(ids);
        return Result.success("已删除 " + count + " 个用户", count);
    }

    /** 启用/禁用（禁用会同时踢掉该用户全部在线会话） */
    @PutMapping("/{id}/status")
    @RequirePermission("system:user:status")
    @RepeatSubmit
    @OperLog(module = "用户管理", type = OperType.UPDATE, desc = "修改用户状态")
    public Result<Void> changeStatus(@PathVariable("id") Long id,
                                     @Valid @RequestBody StatusDTO dto) {
        userService.changeStatus(id, dto.getStatus());
        return Result.success("状态已更新", null);
    }

    /** 重置密码（新口令必须通过强度校验） */
    @PutMapping("/{id}/password")
    @RequirePermission("system:user:resetPwd")
    @RepeatSubmit
    @OperLog(module = "用户管理", type = OperType.UPDATE, desc = "重置用户密码", saveParams = false)
    public Result<Void> resetPassword(@PathVariable("id") Long id,
                                      @Valid @RequestBody PasswordResetDTO dto) {
        userService.resetPassword(id, dto.getNewPassword());
        return Result.success("密码已重置", null);
    }

    /** 分配角色（全量覆盖） */
    @PutMapping("/{id}/roles")
    @RequirePermission("system:user:assignRole")
    @RepeatSubmit
    @OperLog(module = "用户管理", type = OperType.UPDATE, desc = "分配用户角色")
    public Result<Void> assignRoles(@PathVariable("id") Long id,
                                    @Valid @RequestBody AssignRoleDTO dto) {
        userService.assignRoles(id, dto.getRoleIds());
        return Result.success("角色已更新", null);
    }

    /** 查用户的临时授权（含剩余时长、是否到期；默认不含已到期的） */
    @GetMapping("/{id}/roles/temporary")
    @RequirePermission("system:user:list")
    public Result<List<TemporaryGrantVO>> temporaryGrants(
            @PathVariable("id") Long id,
            @RequestParam(value = "includeExpired", required = false, defaultValue = "false") Boolean includeExpired) {
        return Result.success(grantExpireService.listByUser(id, Boolean.TRUE.equals(includeExpired)));
    }
    /** 查用户持有的角色ID列表 */
    @GetMapping("/{id}/roles")
    @RequirePermission("system:user:list")
    public Result<List<Long>> roleIds(@PathVariable("id") Long id) {
        return Result.success(userService.getRoleIds(id));
    }
}
