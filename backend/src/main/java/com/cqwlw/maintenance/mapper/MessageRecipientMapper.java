package com.cqwlw.maintenance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cqwlw.maintenance.entity.MessageRecipient;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MessageRecipientMapper extends BaseMapper<MessageRecipient> {

    @Insert("INSERT IGNORE INTO message_recipient "
            + "(id, message_id, principal_type, principal_id, read_flag, read_at, created_at) "
            + "VALUES (#{id}, #{messageId}, 'EMPLOYEE', #{employeeId}, 0, NULL, #{now})")
    int insertEmployeeRecipient(@Param("id") String id, @Param("messageId") String messageId,
                                @Param("employeeId") String employeeId, @Param("now") LocalDateTime now);

    @Select("SELECT COUNT(*) FROM message_recipient "
            + "WHERE message_id = #{messageId} AND principal_type = 'EMPLOYEE' AND principal_id = #{employeeId}")
    int existsForEmployee(@Param("messageId") String messageId, @Param("employeeId") String employeeId);

    @Update("UPDATE message_recipient SET read_flag = 1, read_at = #{now} "
            + "WHERE message_id = #{messageId} AND principal_type = 'EMPLOYEE' AND principal_id = #{employeeId}")
    int markRead(@Param("messageId") String messageId, @Param("employeeId") String employeeId,
                 @Param("now") LocalDateTime now);

    @Update("UPDATE message_recipient SET read_flag = 1, read_at = #{now} "
            + "WHERE principal_type = 'EMPLOYEE' AND principal_id = #{employeeId} AND read_flag = 0")
    int markAllRead(@Param("employeeId") String employeeId, @Param("now") LocalDateTime now);

    @Select("SELECT COUNT(*) FROM message_recipient "
            + "WHERE principal_type = 'EMPLOYEE' AND principal_id = #{employeeId} AND read_flag = 0")
    int unreadCount(@Param("employeeId") String employeeId);

    @Select("SELECT message_id FROM message_recipient "
            + "WHERE principal_type = 'EMPLOYEE' AND principal_id = #{employeeId}")
    List<String> messageIdsForEmployee(@Param("employeeId") String employeeId);

    @Select("SELECT message_id FROM message_recipient "
            + "WHERE principal_type = 'EMPLOYEE' AND principal_id = #{employeeId} AND read_flag = 1")
    List<String> readMessageIdsForEmployee(@Param("employeeId") String employeeId);
}
