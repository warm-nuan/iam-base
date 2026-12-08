package com.iambase.it;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.modules.system.service.SysUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** createdAt / updatedAt 自动填充对着真实 MySQL 的行为 */
class AuditTimestampIntegrationTest extends MysqlIntegrationSupport {

    @Autowired
    private SysUserService userService;
    @Autowired
    private SysUserMapper userMapper;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void insertFillsBothTimestamps() {
        userService.create("ts_insert", "Temp#Pass1", null, null, null, List.of(), 1L);

        SysUser user = userMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, "ts_insert"));

        assertNotNull(user);
        assertNotNull(user.getCreatedAt());
        assertNotNull(user.getUpdatedAt());
        // 雪花 id 与自动填充都在 insert 时由 MyBatis-Plus 完成
        assertNotNull(user.getId());
    }

    @Test
    void updatingAUserRefreshesUpdatedAtEvenThoughTheEntityAlreadyCarriesOne() {
        userService.create("ts_update", "Temp#Pass1", "运维", null, null, List.of(), 1L);
        SysUser user = userMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, "ts_update"));
        LocalDateTime past = LocalDateTime.of(2020, 1, 1, 0, 0);
        jdbc.update("update sys_user set created_at = ?, updated_at = ? where id = ?", past, past, user.getId());

        // 服务层的更新都是「查出来 → 改字段 → updateById(实体)」：实体上的 updatedAt 是从库里读出的旧值
        userService.update(user.getId(), "新昵称", null, null, null, 1L);

        SysUser reloaded = userMapper.selectById(user.getId());
        assertEquals("新昵称", reloaded.getNickname());
        assertEquals(past, reloaded.getCreatedAt(), "创建时间不可变");
        assertTrue(reloaded.getUpdatedAt().isAfter(past.plusDays(1)),
                "更新后 updated_at 仍是旧值: " + reloaded.getUpdatedAt());
    }
}
