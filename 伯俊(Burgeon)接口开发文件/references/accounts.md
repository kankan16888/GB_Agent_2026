# 核价、往来账、积分和储值

## 采购、销售和资金确认

| 口径 | 查证路径 |
|---|---|
| 采购金额、核价与应付 | 采购单价、实际入库、最终核价与费用分别取源。样例 `M_PUR_PRICE_SUBMIT` 的 `portal.4119='PRI'` 分支生成 `B_PAYABLE/B_PAYABLE_BWPURINVITEM` 并提交。发票后动账的客户另查发票链及退货、红字分支。 |
| 销售核价与应收 | `M_SALE_PCK_SUBMIT` 有创建 `B_RECEIVABLE/B_RECEIVABLE_ITEM` 的分支，按 `M_SALE_ID` 追源单。销售提交、出库与退货入库可先影响占用资金。查 `FA_FEECHECKED_FTP_PRO/FA_FEECHECKEDIN_FTP_PRO` 写的占用/在途流水，区分实物、核价、应收与实收。 |
| 供应商付款 | `B_PAYABLE_SUBMIT` 写 `FA_SUPPLIER_FTP.B_PAYABLE_ID/AMT_PAYABLE`。样例 `B_PAY_SUBMIT` 仅提交申请，写付款流水的旧逻辑在注释内。付款由 `B_PAYQR_SUBMIT` 更新 `B_PAY.STATUS_QR` 并记 `B_PAY_ID/AMT_PAY`。 |
| 供应商汇总 | `TIFASUPPLIERFTP` 维护 `FA_SUPPLIER`，还以 `AMT_PAY-AMT_PAYABLE` 更新 `C_SUPPLIER.FEEREMAIN`，押金另算。若报表指标是「应付未付」，先定义是否需显示相反方向。反提交样例可删原应付流水并重算，不能机械按系统创建时间还原历史。 |
| 经销商客户级或账户级 | `B_RECEIVABLE_SUBMIT`、`B_RECEIVE_SUBMIT` 的普通经销商分支写 `FA_CUSTOMER_FTP` 与 `FA_CUSTOMERBLOCK_FTP`，分别有 `TIFACUSTOMERFTP/TIFACUSTOMERBLOCKFTP` 更新 `FA_CUSTOMER/FA_CUSTOMERBLOCK`。来源用 `B_RECEIVABLE_ID/B_RECEIVE_ID`。账户级多 `C_ACCOUNT_ID`，选择适当层级汇总。 |

客户资金 `FEEREMAIN` 与订单、押金及资金占用各有口径。`V_FA_CUSTOMERBLOCK` 的样例将 `FEEREMAIN+FEECHECKEDIN-FEECHECKED` 算作 `FEEPRE`，而 `FEECANTAKE` 还按现场视图考虑在单、下限和有效信用额度。按账户及客户验证源单业务日期、期间、币种、押金、跨期核销与冲销后余额。当前库存流水的标准价、实际金额或常见为零的成本列，各自不能推导出实际往来余额。

证据锚点为 `M_PUR_PRICE_SUBMIT` 120–178、`M_SALE_PCK_SUBMIT` 160–245、`B_PAY_SUBMIT/B_PAYQR_SUBMIT` 281–296、`B_RECEIVABLE_SUBMIT` 173–222、`B_RECEIVE_SUBMIT` 138–185 与三类数据库流水触发器。

## 会员账户与权益

- 样例 `C_VIP` 是基于 `C_CLIENT_VIP` 的视图。档案上的可用积分、升级积分、累计账户与消费业绩分别确认。`FA_VIPACC` 按客户和 VIP 汇总积分、储值实赠等。`FA_VIPINTEGRAL_FTP` 是带来源、数字日期 `CHANGDATE` 和符号的变动明细，包含 `INTEGRAL`、`VIP_PAYAMT`、`AMOUNT_FACT/AMOUNT_GIFT`、`AMT_FACT/AMT_GIVE`。
- `TIVIPINTEGRALFTP` 是启用的数据库 BEFORE INSERT 触发器，更新累计账户并按卡种和流水条件处理有效期。`M_RETAIL_SUBMIT` 对正常与退零售调用积分规则的不同类型，活动查 `C_INTEGRALADD`、`C_INTEGRALMIN` 等配置。积分消费 `C_VIPINTEGRALUSE_SUBMIT` 记负积分并更新档案。积分清零有生成及提交调分单的路径，定时生成路径需复核。
- `B_VIPMONEY_SUBMIT` 将实充、赠送和店仓写入流水，支付明细从 `B_VIPMONEYPAY` 取。`B_RETVIPMONEY_SUBMIT` 读 `B_VIPMONEY` 写流水的验证样例没有在插入表达式直接取负，应确认逻辑表和上游符号。零售支付要核实实充与赠送分摊，以及退款恢复、账户汇总和外部同步。

在同一会员（只保留脱敏键）和同一截至点，用一个正售及对应退货、一次积分抵扣或到期、一次实赠储值验证。账户期间变化与带符号流水核对。遇到补写或重算，再追过程中的档案与账户更新，避免把同一事件重复计算。

证据锚点为 `TIVIPINTEGRALFTP` 74–100、`M_RETAIL_SUBMIT` 1219–1337、`C_VIPINTEGRALUSE_SUBMIT` 224–245、`B_VIPMONEY_SUBMIT` 73–87、`B_RETVIPMONEY_SUBMIT` 49–58。
