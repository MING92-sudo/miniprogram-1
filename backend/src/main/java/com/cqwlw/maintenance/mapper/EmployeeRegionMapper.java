package com.cqwlw.maintenance.mapper;

import com.cqwlw.maintenance.entity.EmployeeRegion;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EmployeeRegionMapper {

    @Select("SELECT region_id FROM sys_employee_region WHERE employee_id = #{employeeId} ORDER BY region_id")
    List<String> selectRegionIds(@Param("employeeId") String employeeId);

    @Select("<script>SELECT employee_id, region_id FROM sys_employee_region WHERE employee_id IN "
            + "<foreach collection='employeeIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<EmployeeRegion> selectByEmployeeIds(@Param("employeeIds") Collection<String> employeeIds);

    @Select("<script>SELECT DISTINCT employee_id FROM sys_employee_region WHERE region_id IN "
            + "<foreach collection='regionIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<String> selectEmployeeIdsByRegions(@Param("regionIds") Collection<String> regionIds);

    @Insert("INSERT IGNORE INTO sys_employee_region (employee_id, region_id) "
            + "VALUES (#{employeeId}, #{regionId})")
    int insertIgnore(@Param("employeeId") String employeeId, @Param("regionId") String regionId);

    @Delete("DELETE FROM sys_employee_region WHERE employee_id = #{employeeId}")
    int deleteByEmployee(@Param("employeeId") String employeeId);
}
