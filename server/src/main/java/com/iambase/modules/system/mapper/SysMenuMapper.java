package com.iambase.modules.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iambase.modules.system.entity.SysMenu;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysMenuMapper extends BaseMapper<SysMenu> {

    @Select("""
            select distinct m.perms from sys_menu m
              join sys_role_menu rm on rm.menu_id = m.id
              join sys_user_role ur on ur.role_id = rm.role_id
              join sys_role r on r.id = ur.role_id
             where ur.user_id = #{userId} and m.status = 1 and r.status = 1
               and m.perms is not null and m.perms <> ''
            """)
    List<String> selectPermsByUserId(Long userId);

    /**
     * 用户经由启用角色绑定的全部菜单。不过滤 m.status：停用的父菜单也要返回，
     * 由 SysMenuService 组树时连同子树一起收起；过滤掉的话子菜单会「找不到父级」而被提升到根
     */
    @Select("""
            select distinct m.* from sys_menu m
              join sys_role_menu rm on rm.menu_id = m.id
              join sys_user_role ur on ur.role_id = rm.role_id
              join sys_role r on r.id = ur.role_id
             where ur.user_id = #{userId} and r.status = 1
             order by m.sort
            """)
    List<SysMenu> selectMenusByUserId(Long userId);
}
