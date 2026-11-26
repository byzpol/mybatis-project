package com.cms.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.cms.common.context.UserContext;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * 公共字段自动填充处理器。
 *
 * <p>插入时自动写入 createBy/createTime/updateBy/updateTime/deleted，
 * 更新时自动刷新 updateBy/updateTime；操作人取自 {@link UserContext}。
 * strict 系列方法仅在字段为空时填充，不会覆盖业务显式设置的值。</p>
 */
@Component
public class MyMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        Date now = new Date();
        Long userId = UserContext.getUserId();
        this.strictInsertFill(metaObject, "createBy", Long.class, userId);
        this.strictInsertFill(metaObject, "createTime", Date.class, now);
        this.strictInsertFill(metaObject, "updateBy", Long.class, userId);
        this.strictInsertFill(metaObject, "updateTime", Date.class, now);
        this.strictInsertFill(metaObject, "deleted", Integer.class, 0);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        this.strictUpdateFill(metaObject, "updateBy", Long.class, UserContext.getUserId());
        this.strictUpdateFill(metaObject, "updateTime", Date.class, new Date());
    }
}
