package com.iambase.modules.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iambase.modules.member.entity.MemberUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MemberUserMapper extends BaseMapper<MemberUser> {
}
