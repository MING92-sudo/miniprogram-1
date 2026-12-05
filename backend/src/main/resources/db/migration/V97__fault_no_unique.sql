-- 急修单号并发重号兜底：同分钟 count+1 生成方式需要唯一索引，应用层冲突后重算计数
ALTER TABLE fault ADD UNIQUE KEY uk_fault_no (fault_no);
