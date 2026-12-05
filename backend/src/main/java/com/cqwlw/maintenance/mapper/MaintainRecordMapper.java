package com.cqwlw.maintenance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqwlw.maintenance.entity.MaintainRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface MaintainRecordMapper extends BaseMapper<MaintainRecord> {

    /** 统计窗口聚合：一次合格率与双签完整率的分子/分母（90 天窗口由调用方传入）。 */
    @Select("<script>SELECT COUNT(*) AS totalCount, "
            + "COALESCE(SUM(CASE WHEN problem_codes_json IS NULL OR problem_codes_json = '' "
            + "OR problem_codes_json = '[]' "
            + "OR (JSON_VALID(problem_codes_json) AND JSON_LENGTH(problem_codes_json) = 1 "
            + "AND JSON_CONTAINS(problem_codes_json, '\"S0\"')) "
            + "THEN 1 ELSE 0 END), 0) AS passCount, "
            + "COALESCE(SUM(CASE WHEN worker_signature_url IS NOT NULL AND worker_signature_url != '' "
            + "AND assistant_signature_url IS NOT NULL AND assistant_signature_url != '' "
            + "THEN 1 ELSE 0 END), 0) AS dualCount "
            + "FROM maintain_record WHERE COALESCE(checkout_time, created_at) >= #{since} "
            + "<if test='ids != null'> AND (worker_platform_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "OR assistant_platform_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>) </if>"
            + "</script>")
    Map<String, Object> aggregateWindow(@Param("since") LocalDateTime since,
                                        @Param("ids") Collection<String> ids);

    @Select("SELECT * FROM maintain_record WHERE id = #{id} FOR UPDATE")
    MaintainRecord selectByIdForUpdate(@Param("id") String id);

    @Update("UPDATE maintain_record SET report_status = 'REPORTING' "
            + "WHERE id = #{id} AND report_status = 'SUBMITTED'")
    int beginUpload(@Param("id") String id);

    @Update("UPDATE maintain_record parent LEFT JOIN maintain_record child ON child.prev_version_id = parent.id "
            + "SET parent.report_status = 'REUPLOADING' "
            + "WHERE parent.id = #{id} AND parent.report_status = 'FAILED' AND child.id IS NULL")
    int beginReupload(@Param("id") String id);

    @Update("UPDATE maintain_record SET report_status = #{reportStatus} "
            + "WHERE id = #{id} AND report_status = 'REUPLOADING'")
    int completeReupload(@Param("id") String id, @Param("reportStatus") String reportStatus);

    @Update("UPDATE maintain_record parent LEFT JOIN maintain_record child ON child.prev_version_id = parent.id "
            + "SET parent.report_status = 'LEGACY_UPLOADING' "
            + "WHERE parent.id = #{id} AND parent.report_status = 'SUBMITTED' AND child.id IS NULL")
    int beginLegacyUpload(@Param("id") String id);

    @Update("UPDATE maintain_record SET report_status = #{reportStatus} "
            + "WHERE id = #{id} AND report_status = 'LEGACY_UPLOADING'")
    int completeLegacyUpload(@Param("id") String id, @Param("reportStatus") String reportStatus);

    @Update("UPDATE maintain_record SET report_status = #{reportStatus}, retry_count = #{retryCount} "
            + "WHERE id = #{id}")
    int updateReportProgress(@Param("id") String id, @Param("reportStatus") String reportStatus,
                             @Param("retryCount") Integer retryCount);

    @Update("UPDATE maintain_record SET report_status = #{outcome} WHERE id = #{id} "
            + "AND report_status IN ('REPORTING','REUPLOADING','LEGACY_UPLOADING','UNKNOWN')")
    int reconcileReport(@Param("id") String id, @Param("outcome") String outcome);
}
