-- elevator_name 为纯派生值（单位内编号，兜底电梯编码），列已无独立语义，直接删除；展示层动态计算
ALTER TABLE elevator DROP COLUMN elevator_name;
ALTER TABLE handover_order DROP COLUMN elevator_name;
