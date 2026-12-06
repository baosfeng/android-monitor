package com.bsfeng.monitor.notification

// 通知正文的脱敏与归一：落库前必须过一遍，原文只留在系统通知栏里。
// 顺序不能换 —— 先压空白再判定验证码：短信常把「验证码」和数字拆成两行，
// 不先归一就永远同现不了。

/** 通知标题 / 正文脱敏：验证码、手机号、卡号掩码，并做空白归一与超长截断。 */
object NotificationSanitizer {

    /** 脱敏后的结果 */
    data class Sanitized(val title: String, val text: String)

    /** 验证码占位符：保留「这里原本有个码」这一事实，只把码本身抹掉 */
    const val VERIFICATION_MASK = "[验证码]"

    /** 正文上限：超过就是营销长文 / 富文本展开，通知库按行存，截断即可 */
    const val MAX_TEXT_LENGTH = 500

    /** 标题上限：系统标题栏本来就放不下，超过 100 是 App 自己把正文塞进了标题 */
    const val MAX_TITLE_LENGTH = 100

    /** 截断标记用单字符省略号，别在库里存三个点占位 */
    private const val ELLIPSIS = "…"

    /**
     * 验证码候选：**独立成词**的 4–8 位数字串（这个位宽覆盖银行 / 短信 / 邮箱验证码的全部真机形态）。
     *
     * 前后都不许贴数字、小数点或字母 —— 这条边界是防误伤的全部依据：
     * 「12345.60」的小数点让候选落空，「13812345678」因为是 11 位也落空，
     * 「A1234567」被字母挡住。候选都不成立时，上下文关键词再全也不会动手。
     */
    private val CODE_CANDIDATE = Regex("(?<![\\d.*])(?<![A-Za-z])\\d{4,8}(?![\\d.])(?![A-Za-z])")

    /** 验证码上下文关键词：三种中文说法 + 英文全称（英文全称含空格，按 contains 判定） */
    private val CODE_KEYWORDS = listOf("验证码", "校验码", "动态码", "verification code")

    /** 英文 code 必须是独立单词：「decode」「barcode」「encode」都不算验证码上下文 */
    private val CODE_WORD = Regex("(?<![a-z])code(?![a-z])", RegexOption.IGNORE_CASE)

    /** 手机号：1 开头且第二位 3–9，共 11 位；前后不能贴数字，否则会从长数字串里抠出半截 */
    private val MOBILE = Regex("(?<!\\d)(1[3-9]\\d{9})(?!\\d)")

    /**
     * 银行卡号：16–19 位；分组形态按 4 位一块切（真机常见 6222 0212 3456 7890）。
     *
     * 分组必须整块 4 位，不能写成「数字 + 可选分隔符」：那样「卡号 6222021234567890 消费 3.50 元」
     * 会把后面的金额数字并进卡号，掩出来的尾号是 8903 而不是 7890。
     */
    private val BANK_CARD = Regex("(?<![\\d-])(?:\\d{16,19}|\\d{4}(?:[ -]\\d{4}){3}(?:[ -]\\d{1,3})?)(?![\\d-])")

    /** 连续空白：换行、制表、全角空格 */
    private val BLANKS = Regex("[\\s\\u3000]+")

    /** 零宽字符：直接删掉，不能换成空格 —— 否则「修改」中间夹一个 U+200B 会变成「修 改」 */
    private val ZERO_WIDTH = Regex("[\\u200B\\u200C\\u200D\\u2060\\uFEFF]")

    /**
     * 脱敏一条通知。
     *
     * @param title 通知标题，可为 null
     * @param text 通知正文，可为 null
     * @return 归一 + 掩码 + 截断后的标题与正文；入参为 null / 空串时返回两个空串，不抛异常
     */
    fun sanitize(title: String?, text: String?): Sanitized {
        val flatTitle = flatten(title)
        val flatText = flatten(text)
        // 标题与正文互为上下文：很多 App 标题就写「验证码」，码在正文里；
        // 反过来正文才写「verification code」。只看单个字段会漏掉一半形态。
        val context = flatTitle + " " + flatText
        return Sanitized(
            title = truncate(mask(flatTitle, context), MAX_TITLE_LENGTH),
            text = truncate(mask(flatText, context), MAX_TEXT_LENGTH),
        )
    }

    /** 压空白：先删零宽字符，再把连续空白 / 换行压成一个空格，最后去首尾空白 */
    fun flatten(raw: String?): String =
        raw?.replace(ZERO_WIDTH, "")?.replace(BLANKS, " ")?.trim().orEmpty()

    /** 超长截断：先截到上限再补一个省略号，保证结果最多比上限多一个字 */
    fun truncate(raw: String, max: Int): String =
        if (raw.length <= max) raw else raw.take(max) + ELLIPSIS

    /**
     * 掩码：卡号 → 手机号 → 验证码。
     *
     * 顺序按「形状严格度」排：卡号（16–19 位、可分组）与手机号（11 位 + 号段）都是定长形状，
     * 验证码只有上下文约束、宽松得多。宽规则先跑会把「验证码 + 卡号」同时出现的那条通知里
     * 分组的卡号切成四段占位符；严规则先跑，最多少命中一个验证码。
     */
    private fun mask(value: String, context: String): String {
        val afterCard = BANK_CARD.replace(value) { m -> maskBankCard(m.value) }
        val afterMobile = MOBILE.replace(afterCard) { m -> maskMobile(m.groupValues[1]) }
        return maskVerificationCode(afterMobile, context)
    }

    /**
     * 验证码掩码：数字与上下文关键词必须**同现**，只满足其中一个一律不动。
     *
     * 这条是「宁可漏脱敏，不可误脱敏」：金额、订单号一旦被换成占位符，
     * 记账与对账就拿不到原文了，而漏掉一个验证码只是少一条隐私保护。
     */
    private fun maskVerificationCode(value: String, context: String): String =
        if (hasCodeKeyword(context)) CODE_CANDIDATE.replace(value, VERIFICATION_MASK) else value

    /** 关键词同现判定：中文直接包含，英文 code 按独立单词匹配 */
    private fun hasCodeKeyword(context: String): Boolean =
        CODE_KEYWORDS.any { context.contains(it, ignoreCase = true) } || CODE_WORD.containsMatchIn(context)

    /** 手机号掩码：保留前 3 后 2，中间固定 4 个星号（138****56） */
    private fun maskMobile(digits: String): String = digits.take(3) + "****" + digits.takeLast(2)

    /** 卡号掩码：只留后 4 位，前面固定 4 个星号 —— 位数本身也算敏感信息，不复述 */
    private fun maskBankCard(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return "****" + digits.takeLast(4)
    }
}
