insert into tenant (id, code, name) values
  ('11111111-1111-1111-1111-111111111111', 'trial-a', '试点租户A'),
  ('22222222-2222-2222-2222-222222222222', 'trial-b', '试点租户B');

insert into permission (code, name, description) values
  ('SESSION_CREATE', '新建会话', '创建 Agent 会话'),
  ('ARTIFACT_VIEW_OWN', '查看本人产物', '查看自己创建的产物'),
  ('ARTIFACT_VIEW_SCOPE', '查看范围内他人产物', '查看授权范围内的他人产物'),
  ('ARTIFACT_EXPORT', '导出产物', '导出 HTML / Excel 产物'),
  ('TEMPLATE_UPLOAD', '上传模板', '上传报表模板'),
  ('TEMPLATE_MANAGE', '管理模板', '修改、删除模板'),
  ('SHARE_ARTIFACT', '分享产物', '在授权范围内分享产物'),
  ('COST_VIEW', '查看成本', '查看成本价与毛利（需用户额外授权）'),
  ('USER_MANAGE', '管理用户', '创建、停用用户与分配角色'),
  ('SCOPE_MANAGE', '管理数据范围', '维护用户门店与品类范围'),
  ('AUDIT_VIEW', '查看审计', '查询租户审计事件'),
  ('CONNECTION_MANAGE', '配置 ERP 连接', '维护 ERP 连接状态与凭据');

insert into app_role (id, tenant_id, code, name) values
  ('a1000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111', 'store_manager', '店长'),
  ('a1000000-0000-0000-0000-000000000002', '11111111-1111-1111-1111-111111111111', 'regional_manager', '区域经理'),
  ('a1000000-0000-0000-0000-000000000003', '11111111-1111-1111-1111-111111111111', 'merchandise_manager', '商品主管'),
  ('a1000000-0000-0000-0000-000000000004', '11111111-1111-1111-1111-111111111111', 'merchandise_specialist', '商品专员'),
  ('a1000000-0000-0000-0000-000000000005', '11111111-1111-1111-1111-111111111111', 'tenant_admin', '租户管理员'),
  ('b1000000-0000-0000-0000-000000000001', '22222222-2222-2222-2222-222222222222', 'store_manager', '店长'),
  ('b1000000-0000-0000-0000-000000000002', '22222222-2222-2222-2222-222222222222', 'regional_manager', '区域经理'),
  ('b1000000-0000-0000-0000-000000000003', '22222222-2222-2222-2222-222222222222', 'merchandise_manager', '商品主管'),
  ('b1000000-0000-0000-0000-000000000004', '22222222-2222-2222-2222-222222222222', 'merchandise_specialist', '商品专员'),
  ('b1000000-0000-0000-0000-000000000005', '22222222-2222-2222-2222-222222222222', 'tenant_admin', '租户管理员');

insert into role_permission (tenant_id, role_id, permission_code)
select r.tenant_id, r.id, m.permission_code
from app_role r
join (values
  ('store_manager', 'SESSION_CREATE'),
  ('store_manager', 'ARTIFACT_VIEW_OWN'),
  ('store_manager', 'ARTIFACT_EXPORT'),
  ('store_manager', 'SHARE_ARTIFACT'),
  ('regional_manager', 'SESSION_CREATE'),
  ('regional_manager', 'ARTIFACT_VIEW_OWN'),
  ('regional_manager', 'ARTIFACT_VIEW_SCOPE'),
  ('regional_manager', 'ARTIFACT_EXPORT'),
  ('regional_manager', 'SHARE_ARTIFACT'),
  ('regional_manager', 'COST_VIEW'),
  ('merchandise_manager', 'SESSION_CREATE'),
  ('merchandise_manager', 'ARTIFACT_VIEW_OWN'),
  ('merchandise_manager', 'ARTIFACT_VIEW_SCOPE'),
  ('merchandise_manager', 'ARTIFACT_EXPORT'),
  ('merchandise_manager', 'TEMPLATE_UPLOAD'),
  ('merchandise_manager', 'TEMPLATE_MANAGE'),
  ('merchandise_manager', 'SHARE_ARTIFACT'),
  ('merchandise_manager', 'COST_VIEW'),
  ('merchandise_specialist', 'SESSION_CREATE'),
  ('merchandise_specialist', 'ARTIFACT_VIEW_OWN'),
  ('merchandise_specialist', 'ARTIFACT_VIEW_SCOPE'),
  ('merchandise_specialist', 'ARTIFACT_EXPORT'),
  ('merchandise_specialist', 'SHARE_ARTIFACT'),
  ('tenant_admin', 'SESSION_CREATE'),
  ('tenant_admin', 'ARTIFACT_VIEW_OWN'),
  ('tenant_admin', 'ARTIFACT_VIEW_SCOPE'),
  ('tenant_admin', 'ARTIFACT_EXPORT'),
  ('tenant_admin', 'TEMPLATE_UPLOAD'),
  ('tenant_admin', 'TEMPLATE_MANAGE'),
  ('tenant_admin', 'SHARE_ARTIFACT'),
  ('tenant_admin', 'COST_VIEW'),
  ('tenant_admin', 'USER_MANAGE'),
  ('tenant_admin', 'SCOPE_MANAGE'),
  ('tenant_admin', 'AUDIT_VIEW'),
  ('tenant_admin', 'CONNECTION_MANAGE')
) as m(role_code, permission_code) on m.role_code = r.code;

insert into store (id, tenant_id, code, name, region_code, region_name) values
  ('a5000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111', 'S001', '上海一店', 'EAST', '华东区'),
  ('a5000000-0000-0000-0000-000000000002', '11111111-1111-1111-1111-111111111111', 'S002', '上海二店', 'EAST', '华东区'),
  ('a5000000-0000-0000-0000-000000000003', '11111111-1111-1111-1111-111111111111', 'S003', '杭州一店', 'EAST', '华东区'),
  ('b5000000-0000-0000-0000-000000000001', '22222222-2222-2222-2222-222222222222', 'S101', '北京一店', 'NORTH', '华北区');

insert into category (id, tenant_id, code, name, parent_id, level, path) values
  ('a6000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111', 'C100', '女装', null, 1, 'C100'),
  ('a6000000-0000-0000-0000-000000000002', '11111111-1111-1111-1111-111111111111', 'C110', '上装', 'a6000000-0000-0000-0000-000000000001', 2, 'C100/C110'),
  ('a6000000-0000-0000-0000-000000000003', '11111111-1111-1111-1111-111111111111', 'C111', '裙装', 'a6000000-0000-0000-0000-000000000001', 2, 'C100/C111'),
  ('a6000000-0000-0000-0000-000000000004', '11111111-1111-1111-1111-111111111111', 'C200', '男装', null, 1, 'C200'),
  ('b6000000-0000-0000-0000-000000000001', '22222222-2222-2222-2222-222222222222', 'C900', '童装', null, 1, 'C900');
