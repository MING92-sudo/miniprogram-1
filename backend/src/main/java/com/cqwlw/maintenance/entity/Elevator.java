package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Data;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
@Data


/** 电梯档案（平台 2.7 回填字段 + 本地维护字段 + 维保绑定配置） */
@TableName("elevator")
public class Elevator {
    @TableId
    public String id;
    public String elevatorCode;
    public String projectId;
    public String projectName;
    public String regionId;
    public Integer archiveSource;
    public LocalDate supervisionPassDate;
    public LocalDateTime handoverAt;
    public String location;
    public String regCode;
    public String certNo;
    public String deviceCode;
    public String insideNumber;
    public String model;
    public String useUnitId;
    public String category;
    public LocalDate nextCheckDate;
    /** 年检报告（一梯一档）：PDF 存 COS/本地文件服务，元数据落库 */
    public String inspectionReportFileId;
    public String inspectionReportUrl;
    public java.time.LocalDateTime inspectionReportUploadedAt;
    public LocalDate nextMaintenanceDate;
    public String factoryNumber;
    public String useUnitEntityId;
    public String elevatorAdminister;
    public String elevatorAdministerPhone;
    public String emergencyPhone;
    public LocalDateTime platformSyncedAt;
    public BigDecimal lng;
    public BigDecimal lat;
    public String brand;
    public String manufacturer;
    public String driveMode;
    public Integer ratedLoad;
    public String ratedLoadUnit;
    public BigDecimal ratedSpeed;
    public String ratedSpeedUnit;
    public String stationsDoors;
    public String workTypeCode;
    public Integer intervalDays;
    public String status;
    /** 特殊类别：消防/防爆/NULL（匹配自定义检查项模板 category_scope，缺失即 1006 提示，TSG 第二条） */
    public String specialType;
    public Integer checkinThreshold;
    public String geoStatus;
    public String workerName;
    public String workerPhone;
    public String workerPlatformId;
    public String assistantName;
    public String assistantPlatformId;
    public LocalDateTime lastMaintenanceAt;
    /** 展示名：单位内编号，兜底电梯编码 */
    public String displayName() {
        return insideNumber == null || insideNumber.isBlank() ? elevatorCode : insideNumber;
    }
}
