package com.bsfeng.monitor.finance

import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * finance.db 的 **schema 等价守卫**：全新安装的库必须与「从 V1 逐级升级上来的库」结构一致。
 *
 * 为什么需要：`onCreate` 与 `onUpgrade` 各写一套 DDL，加索引时只改升级分支是常见漏点 ——
 * 第三轮审视实测 `idx_finance_tx_merchant` 只在 V1→V2 建，新装用户的库缺它，
 * `findLastByMerchant` 的全表扫只出现在「新用户」身上，而现有迁移测试只断言升级路径。
 *
 * 这条守卫一次性覆盖三个库的同类漂移：新增索引写进 `createIndexes`，两侧都会用上。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FinanceSchemaParityTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    @After
    fun tearDown() {
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    @Test
    fun `全新库与从 V1 逐级升级的库 schema 一致`() {
        val fresh = FinanceDatabaseHelper(context).also { it.writableDatabase }.readableDatabase
        val freshIndexes = indexNames(fresh)
        val freshColumns = columnsOf(fresh)
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)

        val upgraded = upgradeFromV1()
        val upgradedIndexes = indexNames(upgraded)
        val upgradedColumns = columnsOf(upgraded)

        assertEquals("索引集合不一致：onCreate 与 onUpgrade 必须建同一套", upgradedIndexes, freshIndexes)
        assertEquals("表/列集合不一致：新装库与升级库的列必须一致", upgradedColumns, freshColumns)
    }

    /** 手工造一个 V1 库（只含 V1 的列与表），再让 helper 打开它触发 onUpgrade。 */
    private fun upgradeFromV1(): SQLiteDatabase {
        val path = context.getDatabasePath(FinanceDatabaseHelper.DATABASE_NAME)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(V1_TRANSACTIONS)
            db.execSQL(CategoryEntity.CREATE_TABLE)
            db.execSQL(AccountEntity.CREATE_TABLE)
            db.execSQL(BudgetEntity.CREATE_TABLE)
            db.execSQL(TagEntity.CREATE_TABLE)
            // V1 当年就建了这四个索引（历史快照必须完整，否则会把「快照缺索引」误判成
            // 「升级路径漏建索引」）。merchant 索引不在其中 —— 它正是 V1→V2 才加的。
            val tx = TransactionEntity.TABLE_NAME
            db.execSQL("CREATE INDEX idx_finance_tx_date ON $tx(${TransactionEntity.COL_DATE})")
            db.execSQL("CREATE INDEX idx_finance_tx_month ON $tx(${TransactionEntity.COL_DATE}, ${TransactionEntity.COL_TYPE})")
            db.execSQL("CREATE INDEX idx_finance_tx_source ON $tx(${TransactionEntity.COL_SOURCE})")
            db.execSQL("CREATE INDEX idx_finance_budget_month ON ${BudgetEntity.TABLE_NAME}(${BudgetEntity.COL_MONTH})")
            db.version = 1
        }
        return FinanceDatabaseHelper(context).also { it.writableDatabase }.readableDatabase
    }

    private fun indexNames(db: SQLiteDatabase): Set<String> =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND name NOT LIKE 'sqlite_autoindex%' ORDER BY name",
            null,
        ).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun columnsOf(db: SQLiteDatabase): Map<String, Set<String>> {
        val tables = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' ORDER BY name",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        return tables.associateWith { table ->
            db.rawQuery("PRAGMA table_info('$table')", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(1)) }
            }
        }
    }

    private companion object {
        /** V1 的 transactions 表（历史快照，别随当前 CREATE_TABLE 一起改）。 */
        val V1_TRANSACTIONS = """
            CREATE TABLE ${TransactionEntity.TABLE_NAME} (
                ${TransactionEntity.COL_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${TransactionEntity.COL_TYPE} INTEGER NOT NULL DEFAULT 0,
                ${TransactionEntity.COL_CATEGORY_NAME} TEXT NOT NULL DEFAULT '',
                ${TransactionEntity.COL_AMOUNT} REAL NOT NULL DEFAULT 0.0,
                ${TransactionEntity.COL_ACCOUNT_NAME} TEXT NOT NULL DEFAULT '',
                ${TransactionEntity.COL_REMARK} TEXT NOT NULL DEFAULT '',
                ${TransactionEntity.COL_TAG} TEXT NOT NULL DEFAULT '',
                ${TransactionEntity.COL_DATE} TEXT NOT NULL DEFAULT '',
                ${TransactionEntity.COL_DATE_TIME} TEXT NOT NULL DEFAULT '',
                ${TransactionEntity.COL_CREATED_AT} INTEGER NOT NULL,
                ${TransactionEntity.COL_UPDATED_AT} INTEGER NOT NULL,
                ${TransactionEntity.COL_SOURCE} TEXT NOT NULL DEFAULT 'manual',
                ${TransactionEntity.COL_SOURCE_ID} TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent()
    }
}
