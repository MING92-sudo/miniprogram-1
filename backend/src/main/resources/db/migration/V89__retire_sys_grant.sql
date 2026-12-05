-- 限时授权（sys_grant）从未接入判定链，退役；先备份再删表，备份保留一个发布周期。
CREATE TABLE sys_grant_backup_20261205 AS SELECT * FROM sys_grant;
DROP TABLE sys_grant;
