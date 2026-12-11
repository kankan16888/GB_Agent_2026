-- S2-T5 指标字典：版本化口径，只追加不改写。
create table metric_definition (
  id uuid primary key,
  tenant_id uuid not null references tenant (id),
  code text not null,
  name text not null,
  aliases text[] not null default '{}',
  definition text not null,
  formula text not null,
  source jsonb not null default '{}'::jsonb,
  grain text[] not null default '{}',
  filters text[] not null default '{}',
  exclusions text[] not null default '{}',
  unit text not null check (unit in ('quantity', 'amount', 'percent', 'days', 'count')),
  precision integer not null default 2 check (precision between 0 and 6),
  currency text,
  owner text not null,
  version text not null,
  effective_from date not null,
  reconciliation text not null default '未对账'
    check (reconciliation in ('未对账', '已对账', '有差异')),
  notes text,
  created_by uuid,
  created_at timestamptz not null default now(),
  unique (tenant_id, id),
  unique (tenant_id, code, version)
);

create index metric_definition_code_idx on metric_definition (tenant_id, code);

alter table metric_definition enable row level security;
alter table metric_definition force row level security;
drop policy if exists tenant_isolation on metric_definition;
create policy tenant_isolation on metric_definition
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- 口径历史只追加：应用账号只能查询与新增，不能改写或删除。
revoke all on metric_definition from cdagent_app;
grant select, insert on metric_definition to cdagent_app;

-- 试点租户 A 的 8 个暂定口径（owner 待定，未对账；客户确认后升版，不改写本版本）。
-- 迁移账号也是表 owner，FORCE RLS 同样生效，因此先设置本次会话的租户上下文。
select set_config('app.tenant_id', '11111111-1111-1111-1111-111111111111', false);

insert into metric_definition
  (id, tenant_id, code, name, aliases, definition, formula, source, grain, filters, exclusions,
   unit, precision, currency, owner, version, effective_from, reconciliation, notes)
values
  ('b7000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111',
   'retail_quantity', '零售数量', array['零售件数', '销售数量', 'sales_qty'],
   '统计周期内零售明细有效销售行的数量之和，扣除退货行。',
   'sum(case when TYPE = 1 then QTY when TYPE = 2 then -QTY else 0 end)',
   '{"table": "V_RETAIL", "quantity": "QTY", "type": "TYPE"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array['TYPE in (1,2)', 'ISACTIVE equals Y'], array['赠品', '样品'],
   'quantity', 0, null, '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '退货符号与单据状态待客户确认；品类维度需经商品档案关联。'),

  ('b7000000-0000-0000-0000-000000000002', '11111111-1111-1111-1111-111111111111',
   'retail_amount', '零售金额', array['销售额', '销售金额', 'sales_amount'],
   '统计周期内零售明细有效销售行的成交金额之和，扣除退货行。',
   'sum(case when TYPE = 1 then TOT_AMT_ACTUAL when TYPE = 2 then -TOT_AMT_ACTUAL else 0 end)',
   '{"table": "V_RETAIL", "amount": "TOT_AMT_ACTUAL", "type": "TYPE"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array['TYPE in (1,2)', 'ISACTIVE equals Y'], array['赠品', '样品'],
   'amount', 2, 'CNY', '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '含税/不含税与退货符号待客户确认。'),

  ('b7000000-0000-0000-0000-000000000003', '11111111-1111-1111-1111-111111111111',
   'tag_amount', '吊牌金额', array['标准金额', '牌价金额', 'tag_price_amount'],
   '统计周期内零售明细按标准价计算的数量金额之和，用于折扣率分母。',
   'sum(TOT_AMT_LIST)',
   '{"table": "V_RETAIL", "amount": "TOT_AMT_LIST", "price": "PRICELIST"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array['TYPE in (1,2)', 'ISACTIVE equals Y'], array['赠品'],
   'amount', 2, 'CNY', '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '标准金额为数量与标准价乘积之和，是否含税待确认。'),

  ('b7000000-0000-0000-0000-000000000004', '11111111-1111-1111-1111-111111111111',
   'discount_rate', '折扣率', array['折扣', 'discount'],
   '零售金额占吊牌金额的比例。',
   'retail_amount / tag_amount',
   '{"base": "retail_amount", "divide_by": "tag_amount"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array['TYPE in (1,2)'], array['赠品'],
   'percent', 2, null, '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '券与活动优惠是否计入待客户确认；分母为 0 时结果为空。'),

  ('b7000000-0000-0000-0000-000000000005', '11111111-1111-1111-1111-111111111111',
   'avg_ticket', '客单价', array['客单', 'atv', 'average_ticket'],
   '统计周期内零售金额除以零售交易笔数。',
   'retail_amount / count(distinct M_RETAIL_ID)',
   '{"amount": "retail_amount", "ticket": "M_RETAIL_ID"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category'],
   array['TYPE in (1,2)', 'ISACTIVE equals Y'], array['零元购'],
   'amount', 2, 'CNY', '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '交易笔数按零售单去重，是否排除零元购与退货单待确认。'),

  ('b7000000-0000-0000-0000-000000000006', '11111111-1111-1111-1111-111111111111',
   'closing_inventory_qty', '期末库存数量', array['期末库存', '库存数量', 'inventory_qty'],
   '统计时点的可用库存数量之和。',
   'sum(available_qty)',
   '{"table": "库存快照", "quantity": "可用数量"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array[]::text[], array['在途', '锁定', '残次'],
   'quantity', 0, null, '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '库存快照表与在途/锁定口径尚未确认，对账前不得对外承诺。'),

  ('b7000000-0000-0000-0000-000000000007', '11111111-1111-1111-1111-111111111111',
   'inventory_amount', '库存金额', array['库存成本', 'inventory_amount'],
   '统计时点可用库存数量乘以成本价。',
   'sum(available_qty * cost_price)',
   '{"table": "库存快照", "quantity": "可用数量", "cost": "成本价"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array[]::text[], array['在途', '锁定', '残次'],
   'amount', 2, 'CNY', '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '成本价来源与是否含税待确认；成本字段受权限控制。'),

  ('b7000000-0000-0000-0000-000000000008', '11111111-1111-1111-1111-111111111111',
   'sell_through_rate', '售罄率', array['售罄', 'sell-through', 'sell_through'],
   '统计周期内累计销售数量占累计销售数量与期末库存数量之和的比例。',
   'retail_quantity / (retail_quantity + closing_inventory_qty)',
   '{"numerator": "retail_quantity", "denominator": "retail_quantity + closing_inventory_qty"}'::jsonb,
   array['day', 'week', 'month', 'store', 'category', 'sku'],
   array['TYPE in (1,2)'], array['赠品'],
   'percent', 2, null, '待定', '2026.12-provisional', date '2026-12-01', '未对账',
   '统计窗口默认上市后 30 天，待客户确认；分母为 0 时结果为空。');

select set_config('app.tenant_id', '', false);
