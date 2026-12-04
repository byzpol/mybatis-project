# 成员 B 独立工程：CMS 内容分类与标签体系

传统 SSM 架构的内容管理后台，覆盖**多级分类树、分类变更审批流、标签库、文章打标**四大业务，并自带一套零依赖的原生 HTML/CSS/JS 前端控制台。本目录为成员 B 的独立可运行版本，与团队统一工程（根目录 `src`、`frontend`）隔离存放，**不含真实数据库凭据**。

## 技术栈

- Spring 5.3.31 + Spring MVC（`@EnableWebMvc`，纯注解配置，无 web.xml）
- MyBatis-Plus 3.5.3.1 + HikariCP 4.0.3
- MySQL 8（mysql-connector-j 8.0.33）
- Jackson 2.17.2、Hibernate Validator 6.2.5、Lombok
- 打包方式：WAR，部署于 **Tomcat 9（javax 命名空间）**，JDK 21
- 前端：原生 HTML/CSS/JavaScript，同源静态资源，无任何 CDN/构建依赖

## 目录结构

```
member-b/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/cms/        # annotation/common/config/controller/dto/entity/enums/mapper/service/util/vo
    │   ├── resources/
    │   │   └── jdbc.properties.example   # 数据源模板（真实 jdbc.properties 不入库）
    │   └── webapp/              # 前端控制台
    │       ├── index.html
    │       └── static/
    │           ├── css/style.css
    │           └── js/  (api.js / ui.js / app.js + views/ 下 5 个模块)
    └── test/java/com/cms/service/        # 单元测试、边界与并发测试
```

前端五大模块：**仪表盘、分类管理、审批中心、标签库、文章打标**。

## 运行步骤

1. **准备数据库**：启动本机 MySQL，创建库 `cms_db` 并建好四张表（`cms_category`、`cms_category_audit_log`、`cms_tag`、`cms_article_tag`）。
2. **配置凭据**：把 `src/main/resources/jdbc.properties.example` 复制为同目录下的 `jdbc.properties`，将 `jdbc.password` 改成本机 MySQL 密码。
3. **构建**：执行 `mvn clean package`，在 `target/` 下生成 `cms-system.war`。
4. **部署到 Tomcat 9**：将 war 放入 Tomcat 9 的 `webapps/` 目录后启动。
   - 注意：必须用 **Tomcat 9**，Tomcat 10/11 是 jakarta 命名空间，与本工程不兼容。
   - 若系统环境变量 `CATALINA_HOME` 指向了其他 Tomcat，启动前需在当前进程把 `CATALINA_HOME`、`CATALINA_BASE` 显式覆盖为 Tomcat 9 路径，否则会被带偏。
5. **访问**：浏览器打开 `http://localhost:8080/cms-system/`，根路径会自动跳转到 `index.html`。

## 状态口径

- 分类 `status`：0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用
- 审批 `audit_result`：0 待审批 / 1 通过 / 2 驳回
- 变更 `change_type`：1 新增 / 2 编辑 / 3 启用 / 4 停用 / 5 删除
- 标签 `status`：0 停用 / 1 启用
- 统一返回体 `Result`：`code` / `message` / `data` / `timestamp`，成功码 200
