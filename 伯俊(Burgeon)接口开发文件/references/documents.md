# 八大单据及过账路线

核对对象时按同一顺序记录 **主明细键 → 上下游 → 状态和业务日期 → 配置入口和执行分支 → 流水 → 余额 → 撤销**。下表以 BOS 3.1 的普通及已能追到的分支为锚点。触发条件、代理、跨级、WMS、储位、箱、分批和月结需要用本客户配置与样本复核。

| 单据与主明细 | 上下游、过账状态与日期 | 库存、金额与撤销 |
|---|---|---|
| **采购** `M_PURCHASE → M_PURCHASEITEM.M_PURCHASE_ID` | 主单可关联 `B_PO_ID`，采购店仓 `C_STORE_ID`、供应商 `C_SUPPLIER_ID`。读 `M_PURCHASE_BS → M_PURCHASE_SUBMIT`，再追 `M_IN_SUBMIT → M_PURCHASEIN_SUBMIT` 或配置的自动入库。入库看 `IN_STATUS`、`DATEIN` 与 `QTYIN`。 | 主单可增加 `QTYPREIN`。入库流水 `M_PURCHASEIN` 增库存。采购核价 `M_PUR_PRICE_SUBMIT` 的配置分支生成应付。反提交会在入库已提交/待批、装箱等情形阻止，未入库分支释放待入。 |
| **采购退货** `M_RET_PUR → M_RET_PURITEM.M_RET_PUR_ID` | 原采购 `M_PURCHASE_ID`、原采购订单 `B_PO_ID`、退货仓 `C_STORE_ID`。读 `M_RET_PUR_BS → M_RET_PUR_SUBMIT`；实出用 `M_RET_PUROUT_SUBMIT`，查 `OUT_STATUS`、`DATEOUT`、`QTYOUT`。 | `M_RET_PUROUT` 是发出仓负变动。核价或发票时点及红字应付按客户分支核实。反提交有已出库、装箱和锁仓限制，相应分支释放待出并登记反向在单流水。 |
| **销售** `M_SALE → M_SALEITEM.M_SALE_ID` | `B_SO_ID` 是销售订单内部引用，显示单号从关联对象取；发方 `C_STORE_ID`、收方 `C_DEST_ID`。读 `M_SALE_BS → M_SALE_SUBMIT`，沿 `M_SALEOUT_SUBMIT / M_SALEIN_SUBMIT` 核对出入库阶段。有实收链路时同时看 `DATEIN/IN_STATUS`。 | 出库流水 `M_SALEOUT` 扣库存，`QTYAMOUNT` 可用实际出库金额 `TOT_AMTOUT_ACTUAL`。`M_SALEIN` 对应收货入库场景。销售提交与出库可维护资金占用，满足条件时走核价生成应收。反提交区分确认单、已出入库、装箱、WMS、跨级等限制。 |
| **销售退货** `M_RET_SALE → M_RET_SALEITEM.M_RET_SALE_ID` | 发货仓为 `C_ORIG_ID`、收货仓为 `C_STORE_ID`，两者与普通销售的字段不同。核对退货明细来源和业务类型，通过 `M_RET_SALEOUT_SUBMIT / M_RET_SALEIN_SUBMIT` 区分收发状态、数量和日期。 | `M_RET_SALEOUT` 在退货发出仓扣减，`M_RET_SALEIN` 在退回接收仓增加。部分分支释放在途资金占用或生成差异收款。反提交对已出入库、装箱、锁仓、跨级有约束。 |
| **调拨** `M_TRANSFER → M_TRANSFERITEM.M_TRANSFER_ID` | `C_ORIG_ID` 发方、`C_DEST_ID` 收方。方案需判断订单 `B_SO_ID`、调拨申请和其他来源分支。走 `M_TRANSFER_BS → M_TRANSFER_SUBMIT`，再分别核对 `M_TRANSFEROUT_SUBMIT / M_TRANSFERIN_SUBMIT`，见下。 | 分离计划、实出、实入、在途和差异。流水 `QTYAMOUNT` 样例用实出/实入标准价金额，不代表成本或调拨结算款。反提交检查确认、出入库、锁仓、装箱及 WMS，未过账分支可释放在单。 |
| **零售** `M_RETAIL → M_RETAILITEM.M_RETAIL_ID` | `BILLDATE` 单据日、`C_STORE_ID` 店仓，`STATUS=2` 为提交样例，付款状态另查。原单通过 `ORG_M_RETAIL_ID`，商品及付款行有各自原行键。读 `M_RETAIL_BS → M_RETAIL_SUBMIT`，详见[零售](retail.md)。 | 库存分支 `M_RETAIL` 写 `QTYCHANGE=-明细.QTY`，用 `DATEOUT` 作库存流水日期，`TOT_AMT_ACTUAL` 作流水金额。预约及部分来源会排除。会员、储值、促销、付款、结算和业绩有独立分支，当前反提交过程拒绝，继续追红冲及原单退货。 |
| **盘点** `M_INVENTORY → M_INVENTORYITEM.M_INVENTORY_ID` | 用店仓、商品特征和盘点日期对照账面、实盘、差异；储位、箱、良残和 WMS 有独立明细。由 `M_INVENTORY_BS → M_INVENTORY_SUBMIT` 判断差异原因、月结和前后业务日期。 | 普通 `M_INVENTORY` 流水按有符号 `QTYDIFF`，正盘盈负盘亏。保存盘点备注和提交不等同于重新写全量库存。当前 `_UNSUBMIT` 拒绝，修正查差异/冲销流程。 |
| **物理调整** `M_OTHER_INOUT → M_OTHER_INOUTITEM.M_OTHER_INOUT_ID` | 区分 `OTHERBILLTYPE/BILLTYPE` 及虚拟页面过滤，核实手工、差异生成、储位和箱。用 `M_OTHER_INOUT_BS → M_OTHER_INOUT_SUBMIT` 查日期与期间规则。 | 普通 `M_OTHER_INOUT` 流水用 `DATEOUT` 作为变动日、有符号 `QTY` 作为变动。当前取消提交过程拒绝。以原差异来源和反向业务追查修正。 |

## 入口和关联

- AC/AM 都要沿配置阅读。样例采购 AC 校验来源订单，AM 回写明细和头。采购退货 AM 核原采购供应商和商品。销售 AC 检查订单和箱模式，AM 校验扫描状态。销售退货 AC 检查收发主体和店仓，AM 回写合计。调拨 AM 检查收发仓不同。零售 AC 查店仓与期间，AM 调用变更逻辑，BD 有单号连续性的删除限制。盘点 AC/AM 检查 WMS、已有单和储位/箱，并维护期间及汇总。物理调整 AC 调用日期控制，AM 回写头。条件以访问到的完整源码为准。
- 可共用 `M_IN/M_INITEM`、`M_OUT/M_OUTITEM`。统一头上 `REAL_ID` 与 `BILLTYPE` 指向业务来源，子行用 `M_IN_ID/M_OUT_ID` 并核对 `REAL_ID`、来源条码和状态。验证库的通用 submit 入口会解析编码 ID 的末两位并路由；不可自行把原单 ID 当作通用入口 ID。
- `STATUS`（原单）、`IN_STATUS`、`OUT_STATUS`、审批状态是独立字段。样例常见 `2` 为提交或该阶段已完成。查 `AD_COLUMN.AD_LIMITVALUE_GROUP_ID` 的真实枚举与源码的写入点。`BILLDATE` 多为 YYYYMMDD，`DATEIN/DATEOUT` 是业务发生日，`INTIME/OUTTIME/STATUSTIME` 是记录时间。
- 无法直接取某类来源时，按查证流程先查 `AD_REFBYTABLE` 和对应代码。`BILLTYPE + DOCNO` 结合客户、店仓、款号、ASI、事件日期，可定位库存流水；条码展示从 `M_PRODUCT_ALIAS` 查，确认关联唯一性。

## 调拨及月结

| 事件 | 实物量 | 在单/在途 |
|---|---|---|
| 提交 | 普通分步链尚未出库 | 发方 `QTYPREOUT` 增计划 `QTY` |
| 实际出库 | 原仓 `QTYCHANGE=-QTYOUT`，变动日 `DATEOUT` | 释放发方计划占用，收方增加实出在途 `QTYOUT` |
| 实际入库 | 目标仓 `QTYCHANGE=QTYIN`，变动日 `DATEIN` | 验证库普通分支按实出 `QTYOUT` 释放在途，另处理收货差异 |

实出 10、实入 8 时，先确认入库是否针对整次出库结案。典型分支会释放 10 件在途，实物差额 2 件追差异单，不能直接把 2 件当系统剩余在途。`M_QTYPREOUT_FTP.PREOUTQTY` 和 `M_QTYPREIN_FTP.PREINQTY` 提供带符号的在单/在途流水，写入入口为 `M_QTYPREOUT_PRO`、`M_QTYPREIN_PRO`。后者 170–193 行把 `M_TRANSFER_OUT` 和 `M_TRANSFER_IN` 记到目标店仓，分别用 `DATEOUT/+QTYOUT` 与 `DATEIN/-QTYOUT`。实物流水用不带下划线的 `M_TRANSFEROUT/M_TRANSFERIN`。只读定位时使用表和源码。对于库存可用量及负库存校验，查 `FA_STORAGE_NEG_CRL`、`FA_STORAGEOUTIN_NEG_CRL` 的参数和实际分支，核对冻结、在单、特殊箱与 WMS 条件。

`FA_STORAGE_FTP` 插入时，启用的 `TIFASTOREGEFTP` 按客户、店仓、款号、ASI 匹配并累加 `FA_STORAGE.QTY`。读 `TRI_FA_STORAGE_TOT` 区分插入后的累计统计维护。储位和标准箱有独立流水，不直接加回条码总库存。换货、冲销以实际写入的符号和业务类型分组。

`QTYBEGIN_GAIN_CUS` 以 `C_STORE.C_CUSTOMER_ID` 找 `C_PERIOD` 里 `ISMONTHSUM='Y'` 且 `ISENDACCOUNT='Y'` 的期间。历史库存用 `FA_MONTHSTORE.QTYEND` 顺推，未找到符合条件的期间时按本期结存逆推。`M_BILLDATE_CAN` 是已见日期控制入口，跨期改动应复核业务过程采用的店仓和日期。报表问题按库存取数口径复核。

源码锚点：`M_IN_SUBMIT` 62–72、236–275，`M_OUT_SUBMIT` 66–75、235–268；`M_PURCHASEIN_SUBMIT` 614–744；`M_RET_PUROUT_SUBMIT` 436–557；`M_SALEOUT_SUBMIT` 674–687；`M_RET_SALEIN_SUBMIT` 389–405、510–521；`M_TRANSFEROUT_SUBMIT` 586–661、`M_TRANSFERIN_SUBMIT` 391–434；`M_INVENTORY_SUBMIT` 313–325；`M_OTHER_INOUT_SUBMIT` 405–417。行号随版本变化，使用时按对象与关键词重新定位。
