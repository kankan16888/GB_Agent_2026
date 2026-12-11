# S2 暂定指标口径（2026.12-provisional）

日期：2026-12-12（Asia/Shanghai）
状态：**暂定，待客户 owner 签字冻结**。`owner=待定`、`reconciliation=未对账`。

- 存储：`metric_definition`（`V7__metrics.sql`），同一 `code` 的不同 `version` 是独立快照，只追加不覆盖。
- 首期租户：`trial-a`（试点租户 A）。其他租户由后续导入/配置提供，不共享口径。
- 来源依据：真实字典 `V_RETAIL`（15457 零售明细查询）字段已核对：`QTY`、`PRICELIST`、`TOT_AMT_LIST`、`TOT_AMT_ACTUAL`、`TYPE`（1 正常零售 / 2 退货 / 3 赠品 / 4 全额）、`C_STORE_ID`、`M_RETAIL_ID`、`BILLDATE`、`ISACTIVE`、`STATUS`。
- `V_RETAIL` 无品类字段；品类维度需经商品档案关联，且 Bos `Query` 不支持聚合/连接，因此品类口径在 S2 仅登记，实际汇总留 T6。

## 1. 指标清单

| code | 名称 | 单位 | 精度 | 公式 | 来源 | 待确认 |
|---|---|---|---|---|---|---|
| retail_quantity | 零售数量 | quantity | 0 | `sum(case when TYPE = 1 then QTY when TYPE = 2 then -QTY else 0 end)` | `V_RETAIL.QTY/TYPE` | 退货符号、单据状态 |
| retail_amount | 零售金额 | amount / CNY | 2 | `sum(case when TYPE = 1 then TOT_AMT_ACTUAL when TYPE = 2 then -TOT_AMT_ACTUAL else 0 end)` | `V_RETAIL.TOT_AMT_ACTUAL/TYPE` | 含税/不含税、退货符号 |
| tag_amount | 吊牌金额 | amount / CNY | 2 | `sum(TOT_AMT_LIST)` | `V_RETAIL.TOT_AMT_LIST/PRICELIST` | 是否含税 |
| discount_rate | 折扣率 | percent | 2 | `retail_amount / tag_amount` | 派生 | 券与活动是否计入；分母为 0 |
| avg_ticket | 客单价 | amount / CNY | 2 | `retail_amount / count(distinct M_RETAIL_ID)` | `V_RETAIL.M_RETAIL_ID` | 交易笔数定义、零元购排除 |
| closing_inventory_qty | 期末库存数量 | quantity | 0 | `sum(available_qty)` | 库存快照（表待确认） | 库存表、在途/锁定/残次 |
| inventory_amount | 库存金额 | amount / CNY | 2 | `sum(available_qty * cost_price)` | 库存快照 + 成本价 | 成本价来源、是否含税 |
| sell_through_rate | 售罄率 | percent | 2 | `retail_quantity / (retail_quantity + closing_inventory_qty)` | 派生 | 统计窗口（默认上市后 30 天） |

## 2. 统一默认过滤与排除

- 销售类指标：`TYPE in (1,2)`、`ISACTIVE equals Y`；排除赠品、样品（入库时逐指标登记）。
- 客单价额外排除零元购；库存类排除在途、锁定、残次。
- 过滤项以字典登记为准；未登记或未确认的过滤不得在报表中静默启用。

## 3. 版本与解析规则

- 当前版本：`2026.12-provisional`，`effective_from=2026-12-01`。
- 解析入口：`MetricRegistry.resolve(tenantId, nameOrAlias[, version])`。
- 未登记指标 → `口径未定义`，模型不得自创指标。
- 同一指标存在多版本或多定义 → `MetricAmbiguousException`，必须显式指定版本；不默认取最新。
- 报表生成时固化版本（T6/T7 落地）；新版本不回溯改写历史快照。

## 4. 未验证与风险

| 项目 | 状态 | 说明 |
|---|---|---|
| 8 个口径与客户业务确认 | BLOCKED | owner 待定，`reconciliation=未对账`，对账前不得对外承诺 |
| 库存快照表与成本字段 | BLOCKED | 真实字典未确认库存事实表；成本字段受 `is_cost` 权限控制 |
| 毛利/毛利率等 | 未登记 | 不在首期 8 个指标内，必须提示“口径未定义” |
| 品类维度 | 待 T6 | `V_RETAIL` 无品类列，需商品档案关联后再汇总 |
