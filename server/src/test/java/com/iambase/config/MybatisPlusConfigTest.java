package com.iambase.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.iambase.modules.system.entity.SysUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** createdAt / updatedAt 自动填充与分页插件配置 */
class MybatisPlusConfigTest {

    private final MybatisPlusConfig config = new MybatisPlusConfig();

    @BeforeAll
    static void initEntityMetadata() {
        // 真实应用里由 Mapper 扫描完成；单测手动初始化一次
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), SysUser.class);
    }

    private static MetaObject meta(Object entity) {
        return SystemMetaObject.forObject(entity);
    }

    @Test
    void insertFillPopulatesBothTimestampsWhenAbsent() {
        SysUser user = new SysUser();
        config.metaObjectHandler().insertFill(meta(user));
        assertNotNull(user.getCreatedAt());
        assertNotNull(user.getUpdatedAt());
    }

    @Test
    void insertFillKeepsCallerSuppliedTimestamps() {
        SysUser user = new SysUser();
        LocalDateTime given = LocalDateTime.of(2026, 1, 1, 0, 0);
        user.setCreatedAt(given);
        user.setUpdatedAt(given);
        config.metaObjectHandler().insertFill(meta(user));
        assertEquals(given, user.getCreatedAt());
        assertEquals(given, user.getUpdatedAt());
    }

    @Test
    void updateFillTouchesOnlyUpdatedAtAndNeverCreatedAt() {
        SysUser user = new SysUser();
        LocalDateTime createdAt = LocalDateTime.of(2026, 1, 1, 0, 0);
        user.setCreatedAt(createdAt);
        config.metaObjectHandler().updateFill(meta(user));
        assertEquals(createdAt, user.getCreatedAt(), "创建时间不可被更新填充改写");
        assertNotNull(user.getUpdatedAt());
    }

    @Test
    void updateFillRefreshesUpdatedAtEvenWhenTheEntityAlreadyCarriesOne() {
        // 服务层的更新都是「查出来 → 改字段 → updateById(实体)」：实体上的 updatedAt 是库里的旧值。
        // 填充必须无条件覆盖，否则旧值被原样写回，updated_at 永远停在创建那一刻
        SysUser user = new SysUser();
        LocalDateTime stale = LocalDateTime.of(2020, 1, 1, 0, 0);
        user.setCreatedAt(stale);
        user.setUpdatedAt(stale);

        config.metaObjectHandler().updateFill(meta(user));

        assertEquals(stale, user.getCreatedAt(), "创建时间不可被更新填充改写");
        assertTrue(user.getUpdatedAt().isAfter(stale.plusDays(1)), "updatedAt 未被刷新: " + user.getUpdatedAt());
    }

    @Test
    void paginationInterceptorTargetsMysql() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor();
        assertEquals(1, interceptor.getInterceptors().size());
        PaginationInnerInterceptor pagination =
                (PaginationInnerInterceptor) interceptor.getInterceptors().get(0);
        assertEquals(DbType.MYSQL, pagination.getDbType());
    }
}
