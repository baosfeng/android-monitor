package com.bsfeng.monitor.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 通知脱敏口径。
 *
 * 核心是「宁可漏脱敏，不可误脱敏」：验证码必须数字与上下文关键词同现，
 * 金额 3.50、订单号、运单号这类没有验证码字样的数字一律原样保留 ——
 * 误伤的代价是记账与对账拿不到原文，比漏掉一个码严重得多。
 */
class NotificationSanitizerTest {

    private fun sanitizeText(raw: String?): String = NotificationSanitizer.sanitize(null, raw).text

    // ───────────────────────────── 验证码：正例 ─────────────────────────────

    @Test
    fun `验证码数字被替换成占位符`() {
        val text = sanitizeText("【某银行】验证码 123456，5分钟内有效，请勿泄露")
        assertTrue("验证码应被抹掉：$text", text.contains(NotificationSanitizer.VERIFICATION_MASK))
        assertTrue("不能残留 123456：$text", !text.contains("123456"))
    }

    @Test
    fun `四种中文关键词与英文关键词都触发脱敏`() {
        listOf("验证码", "校验码", "动态码").forEach { keyword ->
            val text = sanitizeText("您的$keyword 8848 请查收")
            assertTrue("关键词 $keyword 应触发脱敏：$text", text.contains(NotificationSanitizer.VERIFICATION_MASK))
            assertTrue("关键词 $keyword 不能残留数字：$text", !text.contains("8848"))
        }
        val english = sanitizeText("Your 552211 is the verification code")
        assertTrue("英文全称应触发脱敏：$english", english.contains(NotificationSanitizer.VERIFICATION_MASK))
        val shortEnglish = sanitizeText("code: 778899")
        assertTrue("独立单词 code 应触发脱敏：$shortEnglish", shortEnglish.contains(NotificationSanitizer.VERIFICATION_MASK))
    }

    @Test
    fun `验证码与关键词被换行拆开也能同现`() {
        // 真机短信正文常是「验证码\n1234」；不先压空白就永远同现不了
        val text = sanitizeText("验证码\n\n  1234\n请勿告知他人")
        assertTrue("换行拆开也要脱敏：$text", text.contains(NotificationSanitizer.VERIFICATION_MASK))
        assertTrue("不能残留 1234：$text", !text.contains("1234"))
    }

    @Test
    fun `4 位与 8 位边界验证码都脱敏`() {
        assertTrue(sanitizeText("验证码 1234").contains(NotificationSanitizer.VERIFICATION_MASK))
        assertTrue(sanitizeText("校验码 12345678").contains(NotificationSanitizer.VERIFICATION_MASK))
    }

    @Test
    fun `标题里的验证码也会被抹掉`() {
        val out = NotificationSanitizer.sanitize("验证码 889900", "请于 5 分钟内输入")
        assertTrue("标题应脱敏：${out.title}", out.title.contains(NotificationSanitizer.VERIFICATION_MASK))
        assertTrue("标题不能残留 889900：${out.title}", !out.title.contains("889900"))
    }

    // ───────────────────────── 验证码：负例（最容易写错的部分）─────────────────────────

    @Test
    fun `金额不因为小数点和关键词被当成验证码`() {
        // 小数点是候选边界的一部分：3.50 不是「独立成词的 4–8 位数字」
        assertEquals("支出 3.50 元", sanitizeText("支出 3.50 元"))
        assertEquals("订单金额 1234.56 元", sanitizeText("订单金额 1234.56 元"))
        // 带上关键词也不该把金额吃掉（数字不是独立词）
        assertEquals("验证码 1234.56", sanitizeText("验证码 1234.56"))
    }

    @Test
    fun `没有验证码上下文时数字一律不动`() {
        // 同一条数字，带关键词脱敏、不带关键词保留 —— 证明判定是同现而不是只看数字
        assertTrue(sanitizeText("验证码 123456").contains(NotificationSanitizer.VERIFICATION_MASK))
        assertEquals("订单号 123456", sanitizeText("订单号 123456"))
        assertEquals("流水号 12345678", sanitizeText("流水号 12345678"))
    }

    @Test
    fun `11 位手机号不会被验证码规则吃掉`() {
        // 长数字串的小窗口子串都被边界挡住：手机号整串走手机号规则，不会变成一段段占位符
        val text = sanitizeText("验证码已发送至 13812345678，请查收")
        assertEquals("验证码已发送至 138****78，请查收", text)
        // 同一句里另有真验证码时，两者各走各的规则，互不干扰
        val both = sanitizeText("验证码 1234 已发送至 13812345678")
        assertEquals("验证码 [验证码] 已发送至 138****78", both)
    }

    @Test
    fun `decode 与 barcode 里的 code 不算验证码上下文`() {
        assertEquals("decode 123456", sanitizeText("decode 123456"))
        assertEquals("barcode 123456", sanitizeText("barcode 123456"))
    }

    // ───────────────────────────── 手机号 ─────────────────────────────

    @Test
    fun `手机号保留前 3 后 2`() {
        assertEquals("联系 138****78", sanitizeText("联系 13812345678"))
        assertEquals("号段 199****99", sanitizeText("号段 19912345699"))
    }

    @Test
    fun `不是手机号的 11 位数字不被掩码`() {
        // 第二位不是 3–9：不是合法号段
        assertEquals("单号 12812345678", sanitizeText("单号 12812345678"))
        // 首位不是 1
        assertEquals("单号 23812345678", sanitizeText("单号 23812345678"))
        // 长度差一位
        assertEquals("单号 1381234567", sanitizeText("单号 1381234567"))
        assertEquals("单号 138123456789", sanitizeText("单号 138123456789"))
    }

    // ───────────────────────────── 银行卡号 ─────────────────────────────

    @Test
    fun `16 位与 19 位卡号只保留后 4 位`() {
        assertEquals("卡号 ****7890", sanitizeText("卡号 6222021234567890"))
        assertEquals("卡号 ****0123", sanitizeText("卡号 6222021234567890123"))
    }

    @Test
    fun `卡号按空格分组也识别且中间数字不残留`() {
        val text = sanitizeText("卡号 6222 0212 3456 7890")
        assertEquals("带空格的卡号应整体掩码：$text", "卡号 ****7890", text)
    }

    @Test
    fun `验证码与分组卡号同时出现时卡号整块掩码`() {
        // 掩码顺序写反（验证码先跑）会把分组卡号切成四段占位符，尾号线索全丢
        assertEquals("验证码 [验证码] 卡号 ****7890", sanitizeText("验证码 1234 卡号 6222 0212 3456 7890"))
    }

    @Test
    fun `卡号后面紧跟金额时不多吃数字`() {
        // 「数字 + 可选分隔符」的分组写法会跨过空格把 3.50 并进卡号，尾号变成 8903
        assertEquals("卡号 ****7890 消费 3.50 元", sanitizeText("卡号 6222021234567890 消费 3.50 元"))
    }

    @Test
    fun `15 位数字不是卡号不掩码`() {
        assertEquals("单号 622202123456789", sanitizeText("单号 622202123456789"))
    }

    // ───────────────────────────── 截断与归一 ─────────────────────────────

    @Test
    fun `正文超过 500 字符截断并补省略号`() {
        val text = sanitizeText("字".repeat(800))
        assertEquals(NotificationSanitizer.MAX_TEXT_LENGTH + 1, text.length)
        assertTrue("截断后应以省略号结尾：" + text.takeLast(1), text.endsWith("…"))
    }

    @Test
    fun `正文正好 500 字符不截断`() {
        val text = sanitizeText("字".repeat(500))
        assertEquals(500, text.length)
        assertTrue("未超限不应加省略号", !text.endsWith("…"))
    }

    @Test
    fun `标题超过 100 字符截断并补省略号`() {
        val out = NotificationSanitizer.sanitize("标".repeat(300), null)
        assertEquals(NotificationSanitizer.MAX_TITLE_LENGTH + 1, out.title.length)
        assertTrue(out.title.endsWith("…"))
    }

    @Test
    fun `连续空白与换行压成一个空格`() {
        assertEquals("a b c", sanitizeText("a\n\n   b\t\t c"))
        assertEquals("今天 有 3 条消息", sanitizeText("  今天\n有  3   条消息  "))
    }

    @Test
    fun `零宽字符被清掉`() {
        assertEquals("修改", sanitizeText("修\u200B改"))
    }

    // ───────────────────────────── 空值 ─────────────────────────────

    @Test
    fun `null 与空串返回空串且不抛异常`() {
        val out = NotificationSanitizer.sanitize(null, null)
        assertEquals("", out.title)
        assertEquals("", out.text)
        val blank = NotificationSanitizer.sanitize("", "   \n  ")
        assertEquals("", blank.title)
        assertEquals("", blank.text)
    }
}
