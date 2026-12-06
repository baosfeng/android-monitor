package com.bsfeng.monitor.testing

import android.content.Context
import com.bsfeng.monitor.transfer.service.TransferEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * 传送引擎用例的共用造数器：8 个用例各抄了一份 offerBody，字段与默认值取并集。
 *
 * 分片身份（sha256）默认只取发送方，与 `StreamCopier.partFile` 的手写路径同源；
 * 需要「按文件区分分片」的续传用例显式传 `sha256 = "sha-\$senderDeviceId-\$fileId"`，
 * 不让默认值悄悄改变分片落盘位置。
 */
fun offerBody(
    senderDeviceId: String = "mac",
    fileId: String = "f1",
    size: Long = 10L,
    sha256: String = "sha-$senderDeviceId",
    pin: String? = null,
    sessionId: String? = null,
    senderAlias: String? = "Mac",
    name: String = "a.bin",
    mime: String = "application/octet-stream",
): JSONObject = JSONObject().apply {
    put("senderDeviceId", senderDeviceId)
    if (senderAlias != null) put("senderAlias", senderAlias)
    if (sessionId != null) put("sessionId", sessionId)
    put(
        "files",
        JSONArray().put(
            JSONObject().apply {
                put("fileId", fileId)
                put("name", name)
                put("size", size)
                put("sha256", sha256)
                put("mime", mime)
            },
        ),
    )
    if (pin != null) put("pin", pin)
}

/**
 * 自建可测引擎：超时档位与 tick 是用例差异最大的部分，调用方按需显式传。
 *
 * 默认 10s / 200ms / 20ms 沿用超时用例的档位；其它用例要生产档位时显式传，
 * 避免「默认值一改，等待时长跟着漂」。
 */
fun newEngine(
    context: Context,
    confirmTimeoutMs: Long = 10_000L,
    noProgressTimeoutMs: Long = 200L,
    tickMs: Long = 20L,
): TransferEngine = TransferEngine.createForTesting(
    context = context,
    confirmTimeoutMs = confirmTimeoutMs,
    noProgressTimeoutMs = noProgressTimeoutMs,
    tickMs = tickMs,
)
