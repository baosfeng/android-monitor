package com.bsfeng.monitor.finance

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 记账模块 SQLite 数据库帮助类。
 *
 * 独立于监控模块的 monitor.db，使用 finance.db。
 * 遵循项目规范：使用 SQLiteOpenHelper，不使用 Room。
 */
class FinanceDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context, DATABASE_NAME, null, DATABASE_VERSION
) {
    companion object {
        internal const val DATABASE_NAME = "finance.db"

        /**
         * 数据库版本。
         *
         * - V1：初始版本（交易 + 分类 + 账户 + 预算 + 标签）
         * - V2：[TransactionEntity] 增 6 列，把原先只能挤进 remark 的结构化信息拆开
         *   （商户 / 商品说明 / 付款方式 / 订单号 / 平台分类 / 原始交易时间），便于统计与分析
         * - V3：[TransactionEntity] 增 1 列 to_account_name —— 转账（type=2）需要「转出 → 转入」
         *   两个账户才能把余额算对（[com.bsfeng.monitor.finance.FinanceManager] 按此双向增减）
         * - V4：给 (source, source_id) 与 order_id 建索引 —— 账单导入逐行查重，
         *   原先这两个条件都走全表扫描，上千条导入 × 上万行账本会把单事务拖到几十秒
         * - V5：[TransactionEntity] 增 1 列 group_key —— 同一订单的多笔（拆单支付 / 退款）
         *   共享一个标识，列表折叠成一行显示净额；老数据为空串表示独立一笔
         */
        internal const val DATABASE_VERSION = 5

        @Volatile
        private var INSTANCE: FinanceDatabaseHelper? = null

        fun getInstance(context: Context): FinanceDatabaseHelper =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: FinanceDatabaseHelper(context.applicationContext).also { INSTANCE = it }
            }

        /** 仅供测试：关闭并释放单例，使每个用例都能拿到干净的 finance.db */
        internal fun resetForTesting() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(TransactionEntity.CREATE_TABLE)
        db.execSQL(CategoryEntity.CREATE_TABLE)
        db.execSQL(AccountEntity.CREATE_TABLE)
        db.execSQL(BudgetEntity.CREATE_TABLE)
        db.execSQL(TagEntity.CREATE_TABLE)

        createIndexes(db)
    }

    /**
     * 全部索引只在这里定义，[onCreate] 与「新库」路径共用。
     *
     * 为什么必须共用：加索引时只改 onUpgrade 是常见漏点 —— 实测
     * `idx_finance_tx_merchant` 曾只在 V1→V2 分支建，导致**新装用户**的库缺这个索引、
     * `findLastByMerchant` 走全表扫，而升级用户却正常。schema 等价守卫见
     * `FinanceSchemaParityTest`（全新库 vs 从 V1 逐级升级的库，索引与列集合必须相等）。
     */
    private fun createIndexes(db: SQLiteDatabase) {
        val tx = TransactionEntity.TABLE_NAME
        db.execSQL("CREATE INDEX idx_finance_tx_date ON $tx(${TransactionEntity.COL_DATE})")
        db.execSQL("CREATE INDEX idx_finance_tx_month ON $tx(${TransactionEntity.COL_DATE}, ${TransactionEntity.COL_TYPE})")
        db.execSQL("CREATE INDEX idx_finance_tx_source ON $tx(${TransactionEntity.COL_SOURCE})")
        // 按商户 / 付款方式做统计要分组；V1→V2 升级路径同样会建（IF NOT EXISTS，两处幂等）
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_finance_tx_merchant ON $tx(${TransactionEntity.COL_MERCHANT})")
        db.execSQL("CREATE INDEX idx_finance_budget_month ON ${BudgetEntity.TABLE_NAME}(${BudgetEntity.COL_MONTH})")
        // 账单导入的查重条件（V4 起；新库直接在这里建，老库由 onUpgrade 补）
        db.execSQL(DedupeIndex.SOURCE_ID_IF_NOT_EXISTS)
        db.execSQL(DedupeIndex.ORDER_ID_IF_NOT_EXISTS)
        db.execSQL(GroupIndex.CREATE_IF_NOT_EXISTS)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // V1 → V2：新增 6 列。全部 NOT NULL DEFAULT ''，老数据（手动录入 / 熊猫导入）自动为空串，
        // 不破坏任何既有行；ALTER TABLE ADD COLUMN 在 SQLite 里是元数据操作，代价可忽略。
        if (oldVersion < 2) {
            val t = TransactionEntity.TABLE_NAME
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_MERCHANT} TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_PRODUCT_DESC} TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_PAY_METHOD} TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_ORDER_ID} TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_PLATFORM_CATEGORY} TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_TRADE_TIME} TEXT NOT NULL DEFAULT ''")
            // 按商户 / 付款方式做统计要分组，先建索引
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_finance_tx_merchant ON $t(${TransactionEntity.COL_MERCHANT})")
        }
        // V2 → V3：转账的转入账户。同样 NOT NULL DEFAULT ''，老数据（含熊猫导入）为空串；
        // 空串时 FinanceManager 会跳过该侧的余额变动，不会把差额算到别的账户上。
        if (oldVersion < 3) {
            db.execSQL(
                "ALTER TABLE ${TransactionEntity.TABLE_NAME} ADD COLUMN " +
                    "${TransactionEntity.COL_TO_ACCOUNT_NAME} TEXT NOT NULL DEFAULT ''"
            )
        }
        // V3 → V4：只加索引、不动数据。账单导入每条记录都要按 (source, source_id) 再按 order_id
        // 查一次重，没有索引就是两次全表扫描；用 IF NOT EXISTS 兼容「索引已在新库里建过」的情况。
        if (oldVersion < 4) {
            db.execSQL(DedupeIndex.SOURCE_ID_IF_NOT_EXISTS)
            db.execSQL(DedupeIndex.ORDER_ID_IF_NOT_EXISTS)
        }
        // V4 → V5：订单组的共享标识。老数据一律空串（= 每笔独立），不改任何既有行；
        // 索引支撑「按组取成员」与「按组计数」，否则列表每次加载都要全表扫 group_key。
        if (oldVersion < 5) {
            val t = TransactionEntity.TABLE_NAME
            db.execSQL("ALTER TABLE $t ADD COLUMN ${TransactionEntity.COL_GROUP_KEY} TEXT NOT NULL DEFAULT ''")
            db.execSQL(GroupIndex.CREATE_IF_NOT_EXISTS)
        }
    }

    /**
     * 允许降级。
     *
     * 默认实现会抛 `SQLiteDowngradeFailedException`（库版本比代码新）。但本项目侧载自用，
     * 用户完全可能装回旧版 APK —— 而读取一律按**列名**取值（[TransactionEntity.fromCursor]），
     * 多出来的列会被自然忽略，所以降级是安全的，不该让 App 直接起不来。
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 故意留空：保留数据，不做任何结构变更
    }

    /** 账单导入查重用的两个索引；SQL 集中在这里，onCreate 与 onUpgrade 不会各写一份漂移 */
    private object DedupeIndex {
        private const val T = TransactionEntity.TABLE_NAME

        val SOURCE_ID = "CREATE INDEX idx_finance_tx_source_id ON $T(${TransactionEntity.COL_SOURCE}, ${TransactionEntity.COL_SOURCE_ID})"
        val ORDER_ID = "CREATE INDEX idx_finance_tx_order_id ON $T(${TransactionEntity.COL_ORDER_ID})"

        val SOURCE_ID_IF_NOT_EXISTS = SOURCE_ID.replace("CREATE INDEX ", "CREATE INDEX IF NOT EXISTS ")
        val ORDER_ID_IF_NOT_EXISTS = ORDER_ID.replace("CREATE INDEX ", "CREATE INDEX IF NOT EXISTS ")
    }

    /** 订单组索引；理由同上，SQL 集中在这里，onCreate 与 onUpgrade 不各写一份。 */
    private object GroupIndex {
        private const val T = TransactionEntity.TABLE_NAME

        val CREATE = "CREATE INDEX idx_finance_tx_group ON $T(${TransactionEntity.COL_GROUP_KEY})"
        val CREATE_IF_NOT_EXISTS = CREATE.replace("CREATE INDEX ", "CREATE INDEX IF NOT EXISTS ")
    }
}
