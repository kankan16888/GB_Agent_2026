-- S2-T2 字典版本、表字典与字段字典。
create table dictionary_version (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  version text not null,
  status text not null check (status in ('active', 'inactive')),
  source text,
  table_count integer not null default 0,
  field_count integer not null default 0,
  failed_table_count integer not null default 0,
  imported_by uuid,
  imported_at timestamptz not null default now(),
  unique (tenant_id, id),
  unique (tenant_id, version)
);

create unique index dictionary_version_one_active
  on dictionary_version (tenant_id) where status = 'active';

create table table_dictionary (
  id uuid primary key,
  tenant_id uuid not null,
  version_id uuid not null,
  bos_table_id integer not null,
  table_code text not null,
  table_name text,
  subsystem text,
  category text,
  meta_text text,
  source_status text not null default 'ok' check (source_status in ('ok', 'failed')),
  source_error text,
  unique (tenant_id, id),
  unique (tenant_id, version_id, table_code),
  foreign key (tenant_id, version_id) references dictionary_version (tenant_id, id)
);

create index table_dictionary_version_idx
  on table_dictionary (tenant_id, version_id);

create table field_dictionary (
  id uuid primary key,
  tenant_id uuid not null,
  version_id uuid not null,
  table_dictionary_id uuid not null,
  section text not null,
  field_code text not null,
  description text,
  data_type text,
  default_value text,
  related_table text,
  remark text,
  is_sensitive boolean not null default false,
  is_cost boolean not null default false,
  unique (tenant_id, id),
  unique (tenant_id, version_id, table_dictionary_id, section, field_code),
  foreign key (tenant_id, version_id) references dictionary_version (tenant_id, id),
  foreign key (tenant_id, table_dictionary_id) references table_dictionary (tenant_id, id)
);

create index field_dictionary_table_idx
  on field_dictionary (tenant_id, version_id, table_dictionary_id);

alter table dictionary_version enable row level security;
alter table dictionary_version force row level security;
drop policy if exists tenant_isolation on dictionary_version;
create policy tenant_isolation on dictionary_version
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table table_dictionary enable row level security;
alter table table_dictionary force row level security;
drop policy if exists tenant_isolation on table_dictionary;
create policy tenant_isolation on table_dictionary
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table field_dictionary enable row level security;
alter table field_dictionary force row level security;
drop policy if exists tenant_isolation on field_dictionary;
create policy tenant_isolation on field_dictionary
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- 版本表允许插入新版本、切换 active；表/字段字典只允许只追加，不允许覆盖历史。
revoke all on dictionary_version, table_dictionary, field_dictionary from cdagent_app;
grant select, insert on dictionary_version to cdagent_app;
grant update on dictionary_version to cdagent_app;
grant select, insert on table_dictionary to cdagent_app;
grant select, insert on field_dictionary to cdagent_app;
