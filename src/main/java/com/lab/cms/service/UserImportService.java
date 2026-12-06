package com.lab.cms.service;

import com.lab.cms.dto.UserSaveDTO;
import com.lab.cms.vo.UserImportResultVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户批量导入（CSV 文本）。
 *
 * <h3>格式</h3>
 * <pre>
 *   username,password,nickname,deptId,roleIds,status
 *   zhangsan01,Lab@2026aa,张三三,101,3;5,1
 * </pre>
 * <ul>
 *   <li>{@code username}：沿用建号的用户名规则（字母开头，4~20 位）；</li>
 *   <li>{@code password}：同样过口令强度策略（大小写/数字/弱口令字典/不得含用户名）；</li>
 *   <li>{@code deptId}：可空；填了就必须存在；</li>
 *   <li>{@code roleIds}：可空；多个用分号分隔（如 {@code 3;5}）；</li>
 *   <li>{@code status}：可空，缺省 1（正常）。</li>
 * </ul>
 * 首行如果以 {@code username} 或 {@code 用户名} 开头，视为表头自动跳过。
 *
 * <h3>⚠️ 为什么逐行独立事务</h3>
 * <p>本类<b>不加</b> {@code @Transactional}，内部逐行调用 {@code UserService#create}（它自己带事务）。
 * 这样第 7 行口令太弱、第 9 行部门不存在，都不影响其他 98 行落库 ——
 * 这才是批量导入该有的语义：部分成功 + 明细反馈，而不是"一行错全部回滚"。
 *
 * <h3>⚠️ 已知限制</h3>
 * <p>为不引入 POI/Excal 解析库，导入只接受 CSV 文本，且<b>不支持字段内含逗号</b>。
 * 真实项目应解析 xlsx 并用流式读取（SXSSF）以支持大文件；课程数据量无需。
 */
@Service
public class UserImportService {

    /** 单次导入最大行数：防止一次贴十万行把请求线程占死 */
    public static final int MAX_ROWS = 500;

    private final UserService userService;

    @Autowired
    public UserImportService(UserService userService) {
        this.userService = userService;
    }

    /**
     * 解析并导入。
     *
     * @param csvText CSV 文本（UTF-8）
     * @return 逐行结果
     */
    public UserImportResultVO importCsv(String csvText) {
        UserImportResultVO result = new UserImportResultVO();
        if (csvText == null || csvText.trim().isEmpty()) {
            result.setTotal(0);
            result.setSuccess(0);
            result.setFailed(0);
            result.addError(1, null, "导入内容为空");
            return result;
        }

        String[] lines = csvText.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        int total = 0;
        int success = 0;
        int skippedHeader = 0;
        // 有表头就按列名取列（模板里列顺序换了也不怕），没有表头就按固定位置取列
        java.util.Map<String, Integer> headerMap = null;

        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            int lineNo = i + 1;
            String line = raw.trim();

            // 表头检测（只允许出现在第一行）：只要第一行能被解析成"含用户名/口令/昵称的列名映射"，
            // 就当作表头用 —— 不再要求它必须以 username 开头，否则 nickname,username,… 这种
            // 列序换了的模板会被当成数据行（真机巡检踩过：表头被当数据，报了一句莫名其妙的口令长度错误）。
            if (skippedHeader == 0 && lineNo == 1) {
                java.util.Map<String, Integer> maybeHeader = parseHeader(line);
                if (maybeHeader != null) {
                    headerMap = maybeHeader;
                    skippedHeader = 1;
                    continue;
                }
            }
            if (total >= MAX_ROWS) {
                result.addError(lineNo, null, "超过单次导入上限 " + MAX_ROWS + " 行，本行及之后未处理");
                break;
            }
            total++;

            String username = line.split(",", -1)[0].trim();
            try {
                UserSaveDTO dto = parseLine(line, headerMap);
                userService.create(dto);
                success++;
            } catch (IllegalArgumentException e) {
                // 格式错误（列数不够 / 数字字段非法）：不抛到 Service，直接记该行
                result.addError(lineNo, username, e.getMessage());
            } catch (Exception e) {
                // 业务校验失败（用户名重复、口令太弱、部门不存在…）：逐行记录，不中断整批
                result.addError(lineNo, username, e.getMessage() == null ? "导入失败" : e.getMessage());
            }
        }

        result.setTotal(total);
        result.setSuccess(success);
        if (result.getErrors() == null || result.getErrors().isEmpty()) {
            result.setFailed(0);
        } else {
            result.setFailed(result.getErrors().size());
        }
        return result;
    }

    /**
     * 解析一行 CSV 为建号入参。
     *
     * <p>抽成静态方法是为了<b>能单测</b>：批量导入最容易错的就是"列错位、空列、数字列非数字"，
     * 而这些都能在不连数据库、不起 Spring 容器的情况下验证。
     *
     * @throws IllegalArgumentException 列数不足或数字列非法（message 可直接展示给用户）
     */
    static UserSaveDTO parseLine(String line) {
        return parseLine(line, null);
    }

    /**
     * 解析表头行，得到「列名 → 下标」。
     *
     * <p>为什么要按表头取列：批量导入的模板是人手写的，列顺序很容易换
     * （有人喜欢把昵称写在口令前面）。如果只按位置取，错位不会报"列错位"，
     * 而是把昵称当口令、把手机号当部门 ID，最后报一句"部门不存在"——
     * 排查时根本想不到是列序问题（真机巡检时就踩过这个）。
     *
     * <p>列名中英文都认；认不出来的列直接忽略，不影响其它列。
     *
     * @return 列名→下标；若表头里连用户名/口令/昵称都凑不齐，返回 null 表示退回按位置解析
     */
    static java.util.Map<String, Integer> parseHeader(String line) {
        String[] cols = line.split(",", -1);
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        for (int i = 0; i < cols.length; i++) {
            String key = normalizeHeader(cols[i]);
            if (key == null) {
                continue;
            }
            if (!map.containsKey(key)) {
                map.put(key, i);
            }
        }
        if (!map.containsKey("username") || !map.containsKey("password") || !map.containsKey("nickname")) {
            return null;
        }
        return map;
    }

    /** 列名归一化：英文小写去空格，中文按同义词归到英文字段名。 */
    private static String normalizeHeader(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().replace("\uFEFF", "").replace("\"", "").replace(" ", "").toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        if (s.equals("username") || s.equals("用户名") || s.equals("账号") || s.equals("用户")) {
            return "username";
        }
        if (s.equals("password") || s.equals("口令") || s.equals("密码")) {
            return "password";
        }
        if (s.equals("nickname") || s.equals("昵称") || s.equals("姓名")) {
            return "nickname";
        }
        if (s.equals("deptid") || s.equals("部门id") || s.equals("部门")) {
            return "deptid";
        }
        if (s.equals("roleids") || s.equals("角色id") || s.equals("角色")) {
            return "roleids";
        }
        if (s.equals("status") || s.equals("状态")) {
            return "status";
        }
        return null;
    }

    /**
     * 解析一行 CSV 为建号入参。
     *
     * <p>抽成静态方法是为了<b>能单测</b>：批量导入最容易错的就是"列错位、空列、数字列非数字"，
     * 而这些都能在不连数据库、不起 Spring 容器的情况下验证。
     *
     * @param header 表头映射（可为 null，表示这行按固定位置取列）
     * @throws IllegalArgumentException 列数不足或数字列非法（message 可直接展示给用户）
     */
    static UserSaveDTO parseLine(String line, java.util.Map<String, Integer> header) {
        String[] cols = line.split(",", -1);
        UserSaveDTO dto = new UserSaveDTO();
        try {
            if (header != null && !header.isEmpty()) {
                String username = pick(cols, header.get("username"));
                String password = pick(cols, header.get("password"));
                String nickname = pick(cols, header.get("nickname"));
                if (username.isEmpty() || password.isEmpty() || nickname.isEmpty()) {
                    throw new IllegalArgumentException("用户名/口令/昵称不能为空");
                }
                dto.setUsername(username);
                dto.setPassword(password);
                dto.setNickname(nickname);
                String deptId = pick(cols, header.get("deptid"));
                if (!deptId.isEmpty()) {
                    dto.setDeptId(Long.parseLong(deptId));
                }
                String roleIds = pick(cols, header.get("roleids"));
                if (!roleIds.isEmpty()) {
                    dto.setRoleIds(parseRoleIds(roleIds));
                }
                String status = pick(cols, header.get("status"));
                if (!status.isEmpty()) {
                    dto.setStatus(Integer.parseInt(status));
                }
                return dto;
            }

            if (cols.length < 3) {
                throw new IllegalArgumentException("列数不足（至少需要 用户名,口令,昵称）");
            }
            if (cols[0].trim().isEmpty() || cols[1].trim().isEmpty() || cols[2].trim().isEmpty()) {
                throw new IllegalArgumentException("用户名/口令/昵称不能为空");
            }
            dto.setUsername(cols[0].trim());
            dto.setPassword(cols[1].trim());
            dto.setNickname(cols[2].trim());
            if (cols.length > 3 && !cols[3].trim().isEmpty()) {
                dto.setDeptId(Long.parseLong(cols[3].trim()));
            }
            if (cols.length > 4 && !cols[4].trim().isEmpty()) {
                dto.setRoleIds(parseRoleIds(cols[4].trim()));
            }
            if (cols.length > 5 && !cols[5].trim().isEmpty()) {
                dto.setStatus(Integer.parseInt(cols[5].trim()));
            }
            return dto;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("部门ID/状态/角色ID 必须是数字");
        }
    }

    /** 按下标取列，越界或空返回空串。 */
    private static String pick(String[] cols, Integer index) {
        if (index == null || index < 0 || index >= cols.length || cols[index] == null) {
            return "";
        }
        return cols[index].trim();
    }
    /** 角色ID：支持' {@code 3;5}、{@code 3|5} 两种分隔（Excel 里粘逗号会被当列分隔符） */
    private static List<Long> parseRoleIds(String text) {
        List<Long> ids = new ArrayList<>();
        for (String part : text.split("[;|]")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                ids.add(Long.parseLong(trimmed));
            }
        }
        return ids;
    }
}
