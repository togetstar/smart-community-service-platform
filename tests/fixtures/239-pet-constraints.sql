-- #239 MySQL 8.4 评审片段，仅用于空白测试库。不是 Flyway 迁移，不自动执行。
-- 先由团队迁移创建 Pet 和 CheckInRecord，并确保两个外键和业务日均为 NOT NULL。
-- 对照物理表名与已有约束后，将缺少的唯一键合入相应 CREATE TABLE。
ALTER TABLE Pet
    ADD CONSTRAINT uq_pet_user UNIQUE (user_id);
ALTER TABLE CheckInRecord
    ADD CONSTRAINT uq_pet_day UNIQUE (pet_id, business_date);

-- 隔离恢复核验：三条查询预期均为空。
SELECT user_id, COUNT(*) FROM Pet GROUP BY user_id HAVING COUNT(*) > 1;
SELECT pet_id, business_date, COUNT(*) FROM CheckInRecord
 GROUP BY pet_id, business_date HAVING COUNT(*) > 1;
SELECT p.id, p.growth_value, COALESCE(SUM(c.growth_delta), 0) AS earned
  FROM Pet p LEFT JOIN CheckInRecord c ON c.pet_id = p.id
 GROUP BY p.id, p.growth_value
HAVING p.growth_value <> COALESCE(SUM(c.growth_delta), 0);
