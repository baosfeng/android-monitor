package com.bsfeng.monitor.testing

import android.content.Context
import com.bsfeng.monitor.finance.FinanceDao
import com.bsfeng.monitor.finance.FinanceDatabaseHelper
import com.bsfeng.monitor.finance.FinanceManager
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment

/**
 * finance.db 的用例级净库夹具（Robolectric 真库）。
 *
 * 「先复位单例再删库」的顺序固化在这里：单例还拿着旧连接时直接删库，
 * 文件句柄会指回旧 inode，下一次 getInstance 读到的仍是旧数据 —— 用例之间互相污染。
 * before 与 after 都收尾，单独跑一个用例与整类连着跑结果一致。
 */
class FinanceDbRule : ExternalResource() {

    lateinit var context: Context
        private set

    /** 直接用 SQLiteOpenHelper 的用例（Dao 层）才拿它；FinanceManager 走单例。 */
    private var directHelper: FinanceDatabaseHelper? = null

    val helper: FinanceDatabaseHelper
        get() = directHelper ?: FinanceDatabaseHelper(context).also { directHelper = it }

    val dao: FinanceDao by lazy { FinanceDao(helper) }

    val manager: FinanceManager by lazy { FinanceManager(context) }

    override fun before() {
        context = RuntimeEnvironment.getApplication()
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    /** 用例中途要重造库时调用：顺序与 before 一致，先复位单例再删文件。 */
    fun recreate() {
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    override fun after() {
        directHelper?.close()
        directHelper = null
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }
}
