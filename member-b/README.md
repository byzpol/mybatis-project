# 成员B（成员二）独立实现：内容分类与标签体系

本目录是成员B 负责模块的**独立工程副本**，与仓库根目录的整合工程（包名 `com.lab.cms`）隔离存放，互不影响，便于独立查看与备份。

## 技术栈

传统 SSM（非 Spring Boot）：Spring 5.3.31 + Spring MVC + MyBatis-Plus 3.5.3.1 + MySQL 8 + HikariCP，打包 war 部署 Tomcat 9，JDK 17。

根包名 `com.cms`。

## 模块能力

- **自关联无限级分类**：层级自动计算、防环校验、末级标记维护、批量排序。
- **分类变更审批流**：先审后改 + 前后值快照，审批通过生效、驳回恢复，留痕永久保存。
- **标签库**：标签 CRUD、启停、名称唯一、删除占用校验。
- **文章打标**：批量打标/解绑、联合唯一幂等、use_count 联动、N+1 批量治理。

共 24 个 REST 接口，54 个单元测试全部通过。

## 运行方式

1. 建库：执行设计目录中的 `cms_category_tag_ddl.sql`。
2. 配置：复制 `src/main/resources/jdbc.properties.example` 为 `jdbc.properties`，填入本机 MySQL 密码。
3. 构建：`mvn clean package`，得到 target/cms-system.war。
4. 部署：将 war 放入 Tomcat 9 的 webapps 启动。

## 目录说明

| 路径 | 说明 |
| --- | --- |
| src/main/java/com/cms | 主代码（entity/mapper/service/controller/dto/vo/enums/config/util） |
| src/main/resources | 配置与映射目录 |
| src/test/java/com/cms | 单元测试（含边界与并发用例） |
| pom.xml | Maven 依赖与构建配置 |
