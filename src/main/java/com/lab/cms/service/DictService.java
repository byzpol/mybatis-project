package com.lab.cms.service;

import com.lab.cms.common.enums.ApplyStatus;
import com.lab.cms.common.enums.ApplyType;
import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.enums.PermType;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 字典服务：把系统里所有"码值 → 中文"集中对外提供。
 *
 * <h3>为什么要有它</h3>
 * <p>没有字典端点时，前端只能把 `applyType=1 是角色申请` 这类映射硬编码在页面里。
 * 一旦后端加了新类型（比如这次的"临时授权=4"），前端不改就显示成空白。
 * 有了字典端点，前端渲染下拉框、状态标签、权限类型都从接口取，契约只有一份。
 *
 * <h3>为什么从枚举现场生成，而不是查数据库字典表</h3>
 * <p>这些码值是<b>代码的一部分</b>（switch 分支、状态机都依赖它们），
 * 放数据库反而可能出现"库里改了但代码没改"的错位。
 * 枚举是唯一真相来源，这里只做序列化。
 */
@Service
public class DictService {

    /**
     * 全部字典（一次返回，前端缓存即可，数据量极小）。
     */
    public Map<String, List<Map<String, Object>>> all() {
        Map<String, List<Map<String, Object>>> dicts = new LinkedHashMap<>();

        // 数据权限档位
        List<Map<String, Object>> dataScopes = new ArrayList<>();
        for (DataScopeType t : DataScopeType.values()) {
            dataScopes.add(item(t.getCode(), t.getDesc()));
        }
        dicts.put("dataScopes", dataScopes);

        // 权限类型
        List<Map<String, Object>> permTypes = new ArrayList<>();
        for (PermType t : PermType.values()) {
            permTypes.add(item(t.getCode(), t.getDesc()));
        }
        dicts.put("permTypes", permTypes);

        // 工单类型（含本次新增的临时授权）
        List<Map<String, Object>> applyTypes = new ArrayList<>();
        for (ApplyType t : ApplyType.values()) {
            applyTypes.add(item(t.getCode(), t.getDesc()));
        }
        dicts.put("applyTypes", applyTypes);

        // 工单状态（tag 是前端标签文案）
        List<Map<String, Object>> applyStatuses = new ArrayList<>();
        for (ApplyStatus s : ApplyStatus.values()) {
            Map<String, Object> m = item(s.getCode(), s.getDesc());
            m.put("tag", s.getTag());
            m.put("finalStatus", s.isFinal());
            applyStatuses.add(m);
        }
        dicts.put("applyStatuses", applyStatuses);

        // 操作类型
        List<Map<String, Object>> operTypes = new ArrayList<>();
        for (OperType t : OperType.values()) {
            operTypes.add(item(t.name(), t.getDescription()));
        }
        dicts.put("operTypes", operTypes);

        // 用户/角色状态（0/1 这种最容易被硬编码的）
        dicts.put("enableStatuses", statusList("0", "禁用", "1", "启用"));
        dicts.put("loginStatuses", statusList("1", "成功", "2", "失败"));
        return dicts;
    }

    private Map<String, Object> item(Object code, String label) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("label", label);
        return m;
    }

    private List<Map<String, Object>> statusList(String code1, String label1,
                                                 String code2, String label2) {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(item(Integer.valueOf(code1), label1));
        list.add(item(Integer.valueOf(code2), label2));
        return list;
    }
}
