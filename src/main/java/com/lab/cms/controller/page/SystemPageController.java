package com.lab.cms.controller.page;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.dto.OperLogQueryDTO;
import com.lab.cms.dto.UserQueryDTO;
import com.lab.cms.service.LogService;
import com.lab.cms.service.PermissionService;
import com.lab.cms.service.RoleService;
import com.lab.cms.service.UserService;
import com.lab.cms.vo.PermissionVO;
import com.lab.cms.vo.RoleVO;
import lombok.Data;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import javax.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统管理页面控制器（V2-JSP）。
 *
 * <p>本类只做三件事：接页面参数、调用 V2 既有 Service、把结果放进 Model。
 * 不复制任何业务规则，也不新增用户/角色/日志的写接口。</p>
 */
@Controller
@RequestMapping("/system")
public class SystemPageController {

    @Autowired
    private UserService userService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private PermissionService permissionService;

    @Autowired
    private LogService logService;

    // ==================================================================
    //  一、用户管理
    // ==================================================================

    @GetMapping("/user/list")
    public String userList(@RequestParam(value = "keyword", required = false) String keyword,
                           @RequestParam(value = "status", required = false) Integer status,
                           @RequestParam(value = "page", defaultValue = "1") int page,
                           @RequestParam(value = "size", defaultValue = "10") int size,
                           Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "user:view");

        UserQueryDTO query = new UserQueryDTO();
        query.setPage(page);
        query.setSize(size);
        query.setStatus(status);
        if (keyword != null && !keyword.trim().isEmpty()) {
            // 页面只有一个关键字输入框：用户名与昵称都用同一个词做模糊匹配。
            query.setUsername(keyword.trim());
            query.setNickname(keyword.trim());
        }

        model.addAttribute("pageData", userService.page(query));
        model.addAttribute("keyword", keyword);
        model.addAttribute("statusFilter", status);
        model.addAttribute("canManage", user.hasPermission("user:manage"));
        model.addAttribute("currentUserId", user.getUserId());

        model.addAttribute("activeMenu", "user-list");
        model.addAttribute("pageTitle", "用户管理");
        return "system/user/list";
    }

    /** 启用 / 停用账号。V2 的 UserService 已经做了自停用保护。 */
    @PostMapping("/user/status/{id}")
    public String changeUserStatus(@PathVariable("id") Long id,
                                   @RequestParam("status") Integer status,
                                   RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "user:manage");

        userService.changeStatus(id, status);
        ra.addFlashAttribute("success", status != null && status == 1 ? "账号已启用" : "账号已停用");
        return "redirect:/system/user/list";
    }

    // ==================================================================
    //  二、角色管理（只读矩阵）
    // ==================================================================

    @GetMapping("/role/list")
    public String roleList(Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "role:manage");

        List<RoleVO> roles = roleService.listAll();

        // 一次取全量权限点，建立 id -> code 映射；角色只有 4 个，逐角色取
        // permissionIds 的查询量也很小。这里只做展示拼装，不改授权数据。
        List<PermissionVO> allPermissions = permissionService.list(new ListQueryDTO());
        Map<Long, String> codeById = new HashMap<>();
        for (PermissionVO permission : allPermissions) {
            codeById.put(permission.getId(), permission.getPermissionCode());
        }

        List<RoleMatrixVO> matrix = new ArrayList<>(roles.size());
        for (RoleVO role : roles) {
            RoleMatrixVO row = new RoleMatrixVO();
            row.setId(role.getId());
            row.setRoleCode(role.getRoleCode());
            row.setRoleName(role.getRoleName());
            row.setDescription(role.getDescription());
            row.setStatus(role.getStatus());

            List<String> codes = new ArrayList<>();
            for (Long permissionId : roleService.getPermissionIds(role.getId())) {
                String code = codeById.get(permissionId);
                if (code != null) {
                    codes.add(code);
                }
            }
            row.setPermissionCodes(codes);
            // listAll() 的 RoleVO 不保证带 permissionCount（那是分页查询才补的统计列），
            // 页面以实际查到的权限码数量为准，避免徽章显示成“项权限”。
            row.setPermissionCount((long) codes.size());
            matrix.add(row);
        }

        model.addAttribute("roles", matrix);
        model.addAttribute("activeMenu", "role-list");
        model.addAttribute("pageTitle", "角色管理");
        return "system/role/list";
    }

    // ==================================================================
    //  三、操作日志
    // ==================================================================

    @GetMapping("/log/list")
    public String logList(OperLogQueryDTO query, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "log:view");

        model.addAttribute("pageData", logService.pageOperLogs(query));
        model.addAttribute("query", query);

        model.addAttribute("activeMenu", "log-list");
        model.addAttribute("pageTitle", "操作日志");
        return "system/log/list";
    }

    // ==================================================================
    //  四、内部工具
    // ==================================================================

    private LoginUser currentUser(HttpSession session) {
        Object attr = session.getAttribute(SessionConstant.LOGIN_USER);
        if (!(attr instanceof LoginUser)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return (LoginUser) attr;
    }

    private void require(LoginUser user, String permissionCode) {
        if (!user.hasPermission(permissionCode)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    /** 角色权限矩阵的页面专用行对象；只用于 JSP 展示。 */
    @Data
    public static class RoleMatrixVO {
        private Long id;
        private String roleCode;
        private String roleName;
        private String description;
        private Integer status;
        private Long permissionCount;
        private List<String> permissionCodes;
    }
}
