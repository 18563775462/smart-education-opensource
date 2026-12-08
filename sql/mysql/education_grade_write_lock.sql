-- 每租户一行事务锁；只协调成绩/组卷写入，不存储学生信息。
CREATE TABLE IF NOT EXISTS edu_grade_write_lock (
  tenant_id BIGINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;
