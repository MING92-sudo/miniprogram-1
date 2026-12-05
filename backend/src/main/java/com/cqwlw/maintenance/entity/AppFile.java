package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Data;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("app_file")
@Data
public class AppFile {
    @TableId
    public String id;
    public String objectKey;
    public String url;
    public String contentType;
    public Long sizeBytes;
    public LocalDateTime createdAt;
    /** 保留至；到期不自动删除，只进入留存报告。 */
    public LocalDateTime retentionUntil;
}
