package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 角色×能力三态授权（sys_role_capability）：无行即 DENY。 */
@Data
@TableName("sys_role_capability")
public class SysRoleCapability {
    public String roleCode;
    public String capCode;
    public String state;
}
