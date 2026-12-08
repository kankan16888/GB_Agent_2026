create or replace function audit.forbid_mutation() returns trigger
language plpgsql as $$
begin
  raise exception 'audit.audit_events is append-only';
end $$;

drop trigger if exists audit_events_no_mutation on audit.audit_events;
create trigger audit_events_no_mutation
before update or delete on audit.audit_events
for each row execute function audit.forbid_mutation();

-- 再次确认应用账号对审计事件只有 SELECT / INSERT。
revoke all on audit.audit_events from cdagent_app;
grant select, insert on audit.audit_events to cdagent_app;
