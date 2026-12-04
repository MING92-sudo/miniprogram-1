package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 能力目录（sys_capability）：access 仅用于展示分组。 */
@Data
@TableName("sys_capability")
public class SysCapability {
    @TableId
    public String code;
    public String module;
    public String name;
    public String access;
    public Integer sort;
    public Integer status;
}
