-- 所有租户业务表启用 RLS ENABLE + FORCE；策略按事务局部的 app.tenant_id 判定。
do $$
declare
  t text;
begin
  foreach t in array array[
    'app_user', 'app_role', 'role_permission', 'user_role', 'store', 'category',
    'user_store_scope', 'user_region_scope', 'user_category_scope', 'erp_connection'
  ] loop
    execute format('alter table %I enable row level security', t);
    execute format('alter table %I force row level security', t);
    execute format('drop policy if exists tenant_isolation on %I', t);
    execute format($f$
      create policy tenant_isolation on %I
      using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
      with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    $f$, t);
  end loop;
end $$;

-- 审计事件：读仅限本租户；写入允许 tenant_id 为空（租户解析前的失败登录）。
alter table audit.audit_events enable row level security;
alter table audit.audit_events force row level security;
drop policy if exists tenant_isolation on audit.audit_events;
create policy tenant_isolation on audit.audit_events
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id is null or tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- tenant 是租户根表、permission 是全局字典：应用账号只读。
revoke all on tenant from cdagent_app;
grant select on tenant to cdagent_app;
revoke insert, update, delete on permission from cdagent_app;
grant select on permission to cdagent_app;

-- 审计事件只追加；链头允许更新。
revoke all on audit.audit_events from cdagent_app;
grant select, insert on audit.audit_events to cdagent_app;

-- 主数据不允许应用账号删除；范围表允许维护。
revoke delete on app_user, store, category, app_role from cdagent_app;
grant delete on user_store_scope, user_region_scope, user_category_scope to cdagent_app;

-- 会话表不参与 RLS，应用账号需要 DML。
grant select, insert, update, delete on spring_session, spring_session_attributes to cdagent_app;
