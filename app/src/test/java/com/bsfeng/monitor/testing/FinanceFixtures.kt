package com.bsfeng.monitor.testing

import com.bsfeng.monitor.finance.model.Transaction

/**
 * 记账测试的共用造数器：13 个 finance 用例的私有 tx/expense/income 取并集。
 *
 * 默认值沿用绝大多数用例的口径（支付宝 / 餐饮 / 12:00），差异参数显式传，
 * 不靠「猜默认值」保持断言：`dateTime` 默认到分，[com.bsfeng.monitor.finance.FinanceDaoTest]
 * 的断言就是按这种粒度写的。
 */
fun tx(
    type: Int = 0,
    category: String = "餐饮",
    amount: Double = 10.0,
    date: String = "2026-01-15",
    hour: String = "12",
    dateTime: String = "$date $hour:00",
    account: String = "支付宝",
    remark: String = "",
    tag: String = "",
    source: String = "manual",
    sourceId: String = "",
    merchant: String = "",
    productDesc: String = "",
    payMethod: String = "",
    orderId: String = "",
    platformCategory: String = "",
    tradeTime: String = "",
    toAccountName: String = "",
    groupKey: String = "",
): Transaction = Transaction(
    type = type,
    categoryName = category,
    amount = amount,
    accountName = account,
    remark = remark,
    tag = tag,
    date = date,
    dateTime = dateTime,
    source = source,
    sourceId = sourceId,
    merchant = merchant,
    productDesc = productDesc,
    payMethod = payMethod,
    orderId = orderId,
    platformCategory = platformCategory,
    tradeTime = tradeTime,
    toAccountName = toAccountName,
    groupKey = groupKey,
)

/** 支出（type=0）：FinanceManagerTest 的 remark、FinanceGroupManagerTest 的纯金额/日期都在这里。 */
fun expense(
    amount: Double,
    date: String = "2026-11-08",
    category: String = "餐饮",
    remark: String = "",
    hour: String = "12",
    account: String = "支付宝",
): Transaction = tx(
    type = 0,
    category = category,
    amount = amount,
    date = date,
    hour = hour,
    account = account,
    remark = remark,
)

/** 收入（type=1）：默认 09:00，与 FinanceManagerTest 的 income 一致。 */
fun income(
    amount: Double,
    date: String,
    category: String = "薪资",
    hour: String = "09",
    account: String = "支付宝",
): Transaction = tx(
    type = 1,
    category = category,
    amount = amount,
    date = date,
    hour = hour,
    account = account,
)
