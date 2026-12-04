package com.cms.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;

/**
 * MyBatis-Plus 整合配置（非 Spring Boot 环境）。
 *
 * <p>用 {@link MybatisSqlSessionFactoryBean} 替代原生 MyBatis 的
 * SqlSessionFactoryBean，才能启用 MP 的通用 CRUD、条件构造器与分页能力；
 * 分页插件以内部拦截器形式注册，需手动挂到工厂的 plugins 上。</p>
 */
@Configuration
@PropertySource("classpath:jdbc.properties")
@MapperScan("com.cms.mapper")
@EnableTransactionManagement
public class MybatisPlusConfig {

    @Value("${jdbc.driver}")
    private String driver;

    @Value("${jdbc.url}")
    private String url;

    @Value("${jdbc.username}")
    private String username;

    @Value("${jdbc.password}")
    private String password;

    @Value("${hikari.minimum-idle}")
    private Integer minimumIdle;

    @Value("${hikari.maximum-pool-size}")
    private Integer maximumPoolSize;

    /** HikariCP 数据源 */
    @Bean
    public DataSource dataSource() {
        HikariDataSource ds = new HikariDataSource();
        ds.setDriverClassName(driver);
        ds.setJdbcUrl(url);
        ds.setUsername(username);
        ds.setPassword(password);
        ds.setMinimumIdle(minimumIdle);
        ds.setMaximumPoolSize(maximumPoolSize);
        ds.setPoolName("cms-hikari-pool");
        return ds;
    }

    /**
     * MP 拦截器链：当前注册分页内部拦截器（MySQL 方言）。
     * 后续可继续追加乐观锁、多租户、数据权限等内部拦截器。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /** MP 专属 SqlSessionFactory */
    @Bean
    public SqlSessionFactory sqlSessionFactory(DataSource dataSource,
                                               MybatisPlusInterceptor interceptor) throws Exception {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPlugins(interceptor);
        // 自定义 XML（通用 CRUD 无需 XML，复杂查询时放 resources/mapper 下）
        Resource[] mapperLocations = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mapper/**/*.xml");
        factory.setMapperLocations(mapperLocations);
        return factory.getObject();
    }

    /** 事务管理器，配合 @Transactional 使用 */
    @Bean
    public PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }
}
