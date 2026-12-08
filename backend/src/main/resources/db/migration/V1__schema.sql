create table tenant (
  id uuid primary key,
  code text not null unique,
  name text not null,
  status text not null default 'active',
  created_at timestamptz not null default now()
);

create table app_user (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  username text not null,
  display_name text not null,
  password_hash text not null,
  status text not null default 'active',
  is_cost_authorized boolean not null default false,
  created_at timestamptz not null default now(),
  unique (tenant_id, username),
  unique (tenant_id, id)
);

create table app_role (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  code text not null,
  name text not null,
  created_at timestamptz not null default now(),
  unique (tenant_id, code),
  unique (tenant_id, id)
);

create table permission (
  code text primary key,
  name text not null,
  description text
);

create table role_permission (
  tenant_id uuid not null,
  role_id uuid not null,
  permission_code text not null references permission (code),
  created_at timestamptz not null default now(),
  primary key (role_id, permission_code),
  foreign key (tenant_id, role_id) references app_role (tenant_id, id)
);

create table user_role (
  tenant_id uuid not null,
  user_id uuid not null,
  role_id uuid not null,
  created_at timestamptz not null default now(),
  primary key (user_id, role_id),
  foreign key (tenant_id, user_id) references app_user (tenant_id, id),
  foreign key (tenant_id, role_id) references app_role (tenant_id, id)
);

create table store (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  code text not null,
  name text not null,
  region_code text not null,
  region_name text not null,
  status text not null default 'active',
  created_at timestamptz not null default now(),
  unique (tenant_id, code),
  unique (tenant_id, id)
);

create table category (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  code text not null,
  name text not null,
  parent_id uuid,
  level integer not null,
  path text not null,
  created_at timestamptz not null default now(),
  unique (tenant_id, code),
  unique (tenant_id, id),
  foreign key (tenant_id, parent_id) references category (tenant_id, id)
);

create index category_parent_idx on category (tenant_id, parent_id);

create table user_store_scope (
  tenant_id uuid not null,
  user_id uuid not null,
  store_id uuid not null,
  created_at timestamptz not null default now(),
  primary key (user_id, store_id),
  foreign key (tenant_id, user_id) references app_user (tenant_id, id),
  foreign key (tenant_id, store_id) references store (tenant_id, id)
);

create table user_region_scope (
  tenant_id uuid not null,
  user_id uuid not null,
  region_code text not null,
  created_at timestamptz not null default now(),
  primary key (user_id, region_code),
  foreign key (tenant_id, user_id) references app_user (tenant_id, id)
);

create table user_category_scope (
  tenant_id uuid not null,
  user_id uuid not null,
  category_id uuid not null,
  created_at timestamptz not null default now(),
  primary key (user_id, category_id),
  foreign key (tenant_id, user_id) references app_user (tenant_id, id),
  foreign key (tenant_id, category_id) references category (tenant_id, id)
);

create table erp_connection (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  name text not null,
  base_url text,
  appkey text,
  secret_ciphertext bytea,
  status text not null default 'unconfigured',
  last_check_at timestamptz,
  created_at timestamptz not null default now()
);

-- Spring Session JDBC 官方 PostgreSQL DDL（initialize-schema=never）。
create table spring_session (
  primary_id char(36) not null,
  session_id char(36) not null,
  creation_time bigint not null,
  last_access_time bigint not null,
  max_inactive_interval integer not null,
  expiry_time bigint not null,
  principal_name varchar(100),
  constraint spring_session_pk primary key (primary_id)
);

create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
  session_primary_id char(36) not null,
  attribute_name varchar(200) not null,
  attribute_bytes bytea not null,
  constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
  constraint spring_session_attributes_fk foreign key (session_primary_id)
    references spring_session (primary_id) on delete cascade
);

create schema if not exists audit;

create table audit.audit_events (
  audit_id bigint generated always as identity primary key,
  tenant_id uuid references public.tenant (id),
  user_id uuid,
  action text not null,
  object_type text,
  object_id text,
  result text not null,
  ip text,
  user_agent text,
  trace_id text,
  detail jsonb not null default '{}'::jsonb,
  occurred_at timestamptz not null default now(),
  prev_hash text not null,
  payload_hash text not null,
  chain_hash text not null
);

create index audit_events_tenant_time_idx on audit.audit_events (tenant_id, occurred_at desc);

create table audit.audit_chain_head (
  tenant_id uuid primary key references public.tenant (id),
  last_audit_id bigint,
  last_hash text not null,
  updated_at timestamptz not null default now()
);

-- 运行账号权限：业务表 DML；审计事件仅 SELECT/INSERT；链头允许更新。
grant usage on schema public to cdagent_app;
grant usage on schema audit to cdagent_app;
grant select, insert, update, delete on all tables in schema public to cdagent_app;
grant usage, select on all sequences in schema public to cdagent_app;
grant select, insert on audit.audit_events to cdagent_app;
grant select, insert, update on audit.audit_chain_head to cdagent_app;
grant usage, select on all sequences in schema audit to cdagent_app;

alter default privileges in schema public grant select, insert, update, delete on tables to cdagent_app;
alter default privileges in schema public grant usage, select on sequences to cdagent_app;
