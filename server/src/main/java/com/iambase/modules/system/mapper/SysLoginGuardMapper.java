package com.iambase.modules.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iambase.modules.system.entity.SysLoginGuard;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface SysLoginGuardMapper extends BaseMapper<SysLoginGuard> {

    /** 原子累加失败次数（不存在则插入，从 1 开始） */
    @Insert("INSERT INTO sys_login_guard (guard_key, fail_count, updated_at) "
            + "VALUES (#{key}, 1, NOW()) "
            + "ON DUPLICATE KEY UPDATE fail_count = fail_count + 1")
    int incrementFail(@Param("key") String key);

    @Update("UPDATE sys_login_guard SET locked_until = #{until} WHERE guard_key = #{key}")
    int lock(@Param("key") String key, @Param("until") LocalDateTime until);
}
