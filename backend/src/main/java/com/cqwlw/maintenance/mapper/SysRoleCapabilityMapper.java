package com.cqwlw.maintenance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqwlw.maintenance.entity.SysRoleCapability;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SysRoleCapabilityMapper extends BaseMapper<SysRoleCapability> {

    @Delete("DELETE FROM sys_role_capability WHERE role_code = #{roleCode}")
    int deleteByRole(@Param("roleCode") String roleCode);

    @Insert("INSERT INTO sys_role_capability (role_code, cap_code, state) VALUES (#{roleCode}, #{capCode}, #{state})")
    int insertGrant(@Param("roleCode") String roleCode, @Param("capCode") String capCode,
                    @Param("state") String state);
}
