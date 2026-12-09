-- S2-T1：ERP 连接运行参数；不修改 V1–V4，RLS 已在 V3 启用并 FORCE。
alter table erp_connection
  add column envelope text not null default 'v08',
  add column client_id text,
  add column org_id text,
  add column page_size integer not null default 100,
  add column timeout_ms integer not null default 60000,
  add column rate_limit_per_minute integer not null default 60,
  add column table_dict_version text,
  add column secret_updated_at timestamptz;

-- 连接配置不允许应用账号删除。
revoke delete on erp_connection from cdagent_app;
