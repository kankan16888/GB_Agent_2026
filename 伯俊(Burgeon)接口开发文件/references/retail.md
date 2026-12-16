# 零售业务地图

按 **商品价格 → 下单/收款 → 履约或退换 → 库存/日结 → 人员和顾客权益** 追查。先用 `AD_TABLE/AD_COLUMN/AD_REFBYTABLE` 验证页面定义，再沿实际过程和脱敏样本核对。以下「已验证」表示目标 BOS 3.1 中看到了指定元数据或源码，是否启用、发生与覆盖哪些店仓需要现场复核。

## 交易、商品、支付及过账

| 事实与粒度 | 来源和关系 | 容易误读的点 |
|---|---|---|
| 每张零售单 | `M_RETAIL.ID`、`BILLDATE`、`C_STORE_ID`、`STATUS`、`RETAILBILLTYPE`、`DOCTYPE`、`TOT_AMT_LIST`、`TOT_AMT_ACTUAL`、`TOT_AMT_ACC`、`TOT_AMT_ACC1` | 标价、成交、结算和业绩是不同口径。单据日、`DATEOUT`、支付时间和日结日分别使用。 |
| 每个商品行 | `M_RETAILITEM.M_RETAIL_ID`，行键 `ID`，款号、条码、ASI、`TYPE`、`QTY`、`PRICELIST/PRICEACTUAL`、`TOT_AMT_ACTUAL` | 商品行类型样例为 1 正常、2 退货、3 赠品、5 换货、6 云仓下单。按实际有符号金额和数量核对，不用单头 `DOCTYPE` 推断退货。 |
| 每条支付行 | `M_RETAILPAYITEM.M_RETAIL_ID`，按 `C_PAYWAY_ID`、`C_CURRENCY_ID` 区分方式和币种，`PAYAMOUNT` 是源支付明细额，`CNY_PAYAMOUNT/BASE_PAYAMOUNT` 需验证后换算 | 付款明细也可能包含优惠券、预收、储值等。银行卡、支付标识等敏感列不进示例和看板。单头净额、支付净额和外部到账可不同。 |
| 原单退货与红冲 | `M_RETAIL.ORG_M_RETAIL_ID`，商品原行用 `ORG_M_RETAILITEM_ID`，付款原行用 `ORG_M_RETAILPAYITEM_ID`。红冲另查 `IS_RCOPY/M_ORGRETAIL_ID/RCOPY_STATUS` 及行级原冲关系 | `M_RETAIL_SUBMIT` 在有原单的版本分支检查原行、条码和可退约束；分次部分退货、退款、换货及红冲各自追链。存储已带负号时不能再次取反。 |

- 样例 `RETAILBILLTYPE` 有 CMR 正常、PRS 商场预售、RES 商品预订、FZC 特殊、NBG 内购、OSS 线上商城等。样例头 `DOCTYPE` 的 1 正常、2 挂单，`UPLOADTYPE` 也有自己的枚举。POS/线上渠道归类必须检查程序和客户映射。
- `M_RETAIL_AC/AM/BD` 是配置回调，`PROPS.before_submit=M_RETAIL_BS`。`M_RETAIL_BS` 有单/多导购和负库存条件，提交主过程继续完成金额、付款、库存、券、积分和汇总分支。样例在 1164–1184 行对预订或特定来源排除，在库存流水中写 `DATEOUT` 与 `-QTY`，2224–2232 行更新头状态并触发 `RETAIL_UPDATEDATA/BI_RETAIL_UPDATEDATA`。遇到跨日数据滞后，先确认源单提交流水再查中间表刷新。

## 按实际证据向门店经营延伸

| 场景 | 已验证入口或现有配置 | 继续查什么 |
|---|---|---|
| **价格与促销** | `C_WEBPOSDIS` 促销策略，头上 `TDEFPOSDIS_ID`，商品上 `SIG_TDEFPOSDIS_ID/COM_TDEFPOSDIS_ID/B_RETAILDISSKU_ID`。`M_RETAIL_DISITEM_GENERATE` 写 `M_RETAIL_DISITEM`。元数据还挂了 `M_RETAIL_PREFER/M_RETAIL_ITEM_PREFER` 和云促销执行明细。 | 从已核实的促销执行行和金额字段取规则，不把促销定义与激活、成交混为一谈。一行多活动先按商品行归集。红冲与退货核对促销贡献及原行。 |
| **优惠券和退款** | `M_RETAIL_VERIFYVOUCHERS` 写 `M_RETAIL_VOUCHERSITEM`、更新 `C_VOUCHERS` 的核销或额度数据。`M_RETAIL_SUBMIT` 有付款原行部分退款累计与校验。 | 区分折扣优惠和充当支付的券。退款、券返还、积分回退、库存回补各自对来源及日期，已有充值的实赠扣回按现场规则。 |
| **门店日结与对账** | `C_STORE_CHKDAY`、`C_STORE_CHKDAYITEM` 及 `C_STORE_CHKDAY_DOC`；`C_STORE_CHKDAY_SUBMIT` 读本日结来源。门店对账配置存在 `DM_FA_STORE_ACCOUNT`、按日结及付款方式的子对象。 | 核对 POS、店仓、营业日、付款类型、系统已结与渠道到账的粒度及管控。交班或跨午夜算到哪天，查门店配置、动作和日报实际证据。 |
| **渠道与履约** | `M_RETAIL.O2O_SO_ID` 链云仓订单；`O2O_SO_SUBMIT` 引用 `O2O_TORETAIL_GEN`。零售提交引用 `O2O_RETSO_CREATE`，存在预约 `M_STAY/M_STAYITEM`、预收 `M_RECEIPTS` 和内购应收分支。 | 区分下单渠道、成交店、发货仓、自提店及退货店。沿实际订单状态与接口事件找占用、释放和物理过账。页面字段存在本身不证明可自提或跨店退货。 |
| **人员与业绩** | 头、行均有 `SALESREP_ID`。多导购 `SALESREPS_ID/SALESREPS_RATE` 生成 `M_RETAIL_RATEITEM`。营业员业绩报表 `RP_RETAILANLY_GENERATE` 连接零售头与分摊行，分别乘 `RATE` 求 `QTY/TOT_AMT_ACTUAL/AMT_ACC`。 | 以 `M_RETAILITEM_ID + SALESREP_ID` 核实分摊。一行多个导购检查比例；样例单导购分支写 `RATE=1`。按员工计算单量时，多个导购共享同一单，员工单量相加不可当门店单量。分别验证原单退货冲减、跨店人员有效期、客户要求的业绩规则。 |
| **会员与售后** | `C_VIP_ID` 连接会员，`M_RETAIL_INTEGRAL_RULE`、`FA_VIPINTEGRAL_FTP` 和 `FA_VIPACC` 追积分与储值；详见[账务与账户](accounts.md)。 | 营业计数区分未识别会员、有效会员和按期首购复购。追积分撤销、有效期、实赠余额及储值退款。导购绑定、卡合并或外部会员同步需要独立校验。 |
| **门店补货与缺货** | 零售实物变动入 `FA_STORAGE_FTP`，再经触发器汇入库存。用[八大单据](documents.md)分解采购、调拨和盘点调整。 | 结合在途、在单、冻结和可售口径。缺货小时依赖库存时点数据，补货建议还需要需求窗口、补货周期和安全库存条件。 |

## 用行业实践推导下一步

- 把交班、营业日、渠道回款当作不同事件。客户若需要现金差异看板，建议按营业日、收银设备、交班和支付方式拆分，先确认 BOS 是否留存各事件。[门店对账实践](https://learn.microsoft.com/en-us/dynamics365/commerce/fin-recon) · [跨自然日的营业日](https://learn.microsoft.com/en-us/dynamics365/commerce/retail-statements)
- 自提、门店发货和跨店退货需要订单、履约、逆向、库存与原支付的稳定关联。用事件主键设计钻取，再核对 BOS 已验证对象和需要补的来源。[全渠道订单](https://learn.microsoft.com/en-us/dynamics365/commerce/customer-orders-overview) · [POS 退货](https://learn.microsoft.com/en-us/dynamics365/commerce/pos-returns)
- 对扩展指标附前提。促销覆盖或毛利可按清楚口径描述，增量效果需要适当基准和分组。复购以可识别顾客与历史可观察窗口为基础。营销触达、客流和外部支付可能是独立系统数据。客户定制列可用其 `AD_COLUMN` 与过程证据定位，保持样例通用。

主要源码锚点为 `M_RETAIL_BS` 14–57、`M_RETAIL_SUBMIT` 883–972、1164–1184、1322–1324、1456–1616、2224–2232，`M_RETAIL_RATEITEM_GENERATE` 43–136、`RP_RETAILANLY_GENERATE` 55–100。配置和调用痕迹、实际样本、行业扩展分开标注。
