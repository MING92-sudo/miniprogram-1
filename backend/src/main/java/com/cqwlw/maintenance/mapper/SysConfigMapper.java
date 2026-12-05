package com.cqwlw.maintenance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqwlw.maintenance.entity.SysConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface SysConfigMapper extends BaseMapper<SysConfig> {

    /** 原子递增权限版本，避免并发保存时读取-改写丢更新。 */
    @Update("""
            UPDATE sys_config
            SET cfg_value = CAST(cfg_value AS SIGNED) + 1,
                updated_by = #{actor},
                updated_at = #{now}
            WHERE cfg_key = 'permission.version'
            """)
    int bumpPermissionVersion(@Param("actor") String actor, @Param("now") LocalDateTime now);
}