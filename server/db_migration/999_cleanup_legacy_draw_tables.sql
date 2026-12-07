-- ============================================================
-- Phase 5 Final Cleanup Script: Legacy Draw / Gallery Tables
-- 存量冗余文生图/图库表独立清理脚本（按需手动执行，不纳入自动初始化）
-- ============================================================
--
-- 【重要：执行前必读与备份步骤 / PRE-EXECUTION BACKUP REQUIRED】
-- 1. 本脚本会永久删除历史文生图与图库相关的 3 张存量表：
--      - adi_draw_comment
--      - adi_draw_star
--      - adi_draw
--    并软删除 adi_workflow_component 中已废弃的生图节点（OpenAiImage / ImageGenerator）。
--
-- 2. 执行前请务必先完成全量或定向备份（示例命令）：
--      pg_dump -h <host> -p <port> -U <user> -d <dbname> \
--        -t adi_draw -t adi_draw_star -t adi_draw_comment -t adi_workflow_component \
--        --format=custom --file=backup_legacy_draw_$(date +%Y%m%d_%H%M%S).dump
--
-- 3. 执行前请先确认以下 2 项前提已满足：
--      (a) 应用代码与 MyBatis Mapper（含 FileGcMapper.xml）已确认无任何 adi_draw* 引用；
--      (b) 若历史启用过文件 GC，建议先在业务低峰期执行一次文件引用巡检再删表。
--
-- 4. 建议先在事务中执行下方只读核查查询（Pre-flight Check），确认历史行数符合预期后再取消注释或执行清理段。
-- ============================================================

-- [Pre-flight Check] 查看存量表行数与外键依赖（只读）
SELECT tablename,
       pg_size_pretty(pg_total_relation_size(quote_ident(schemaname) || '.' || quote_ident(tablename))) AS total_size
FROM pg_tables
WHERE schemaname = current_schema()
  AND tablename IN ('adi_draw', 'adi_draw_star', 'adi_draw_comment');

SELECT conname AS constraint_name,
       conrelid::regclass AS referencing_table,
       confrelid::regclass AS referenced_table
FROM pg_constraint
WHERE confrelid IN (
    to_regclass('adi_draw'),
    to_regclass('adi_draw_star'),
    to_regclass('adi_draw_comment')
);

-- ============================================================
-- [Cleanup Execution] 事务内安全清理存量冗余表与历史生图组件行
-- ============================================================
BEGIN;

-- 1. 清理触发器与子表 -> 主表（幂等）
DROP TRIGGER IF EXISTS trigger_draw_comment_update_time ON adi_draw_comment;
DROP TRIGGER IF EXISTS trigger_draw_star_update_time ON adi_draw_star;
DROP TRIGGER IF EXISTS trigger_draw_update_time ON adi_draw;

DROP TABLE IF EXISTS adi_draw_comment;
DROP TABLE IF EXISTS adi_draw_star;
DROP TABLE IF EXISTS adi_draw;

-- 2. 软删除工作流组件表中历史废弃的文生图节点（保留审计记录，避免破坏历史工作流引用）
UPDATE adi_workflow_component
SET is_enable = false,
    is_deleted = true
WHERE name IN ('OpenAiImage', 'ImageGenerator', 'Dalle3')
  AND is_deleted = false;

COMMIT;

-- [Post-flight Verification] 确认 3 张表均已不存在
SELECT COUNT(*) AS remaining_legacy_draw_tables
FROM pg_tables
WHERE schemaname = current_schema()
  AND tablename IN ('adi_draw', 'adi_draw_star', 'adi_draw_comment');
