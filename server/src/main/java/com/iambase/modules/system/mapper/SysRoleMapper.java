package com.iambase.modules.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iambase.modules.system.entity.SysRole;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    @Select("""
            select distinct r.code from sys_role r
              join sys_user_role ur on ur.role_id = r.id
             where ur.user_id = #{userId} and r.status = 1
            """)
    List<String> selectRoleCodesByUserId(Long userId);
}
