package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.entity.MessageRecipient;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.mapper.MessageRecipientMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;

/** 员工消息投递：写消息 + 按人收件；区域/角色目标由调用方解析。 */
@Service
public class MessageDeliveryService {

    private final MessageMapper messageMapper;
    private final MessageRecipientMapper recipientMapper;

    public MessageDeliveryService(MessageMapper messageMapper, MessageRecipientMapper recipientMapper) {
        this.messageMapper = messageMapper;
        this.recipientMapper = recipientMapper;
    }

    /** 目标为空时保留消息但无人可见（fail-closed）；调用方应先兜底目标。 */
    public void sendToEmployees(Message message, Collection<String> employeeIds) {
        if (message.id == null || message.id.isBlank()) {
            message.id = Ids.next("msg");
        }
        if (message.createdAt == null) {
            message.createdAt = TimeUtil.now();
        }
        if (message.readFlag == null) {
            message.readFlag = false;
        }
        messageMapper.insert(message);
        LinkedHashSet<String> targets = new LinkedHashSet<>();
        if (employeeIds != null) {
            employeeIds.stream().filter(id -> id != null && !id.isBlank()).forEach(targets::add);
        }
        for (String employeeId : targets) {
            recipientMapper.insertEmployeeRecipient(Ids.next("mr"), message.id, employeeId, TimeUtil.now());
        }
    }
}
