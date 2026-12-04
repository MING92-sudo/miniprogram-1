package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 角色目录（sys_role）：PLATFORM_ADMIN 冻结，其余授权可编辑。 */
@Data
@TableName("sys_role")
public class SysRoleDef {
    @TableId
    public String roleCode;
    public String name;
    public String department;
    public String principalType;
    public Integer adminConsole;
    public String parentRole;
    public Integer builtin;
    public Integer status;
    public Integer sort;
}
