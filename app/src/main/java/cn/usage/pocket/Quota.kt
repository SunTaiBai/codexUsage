package cn.usage.pocket

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Window(val slot: String, val minutes: Long?, val remaining: Int?, val resetMs: Long?) {
    val title: String get() = when (minutes) {
        null -> "周期未知"
        10080L -> "每周"
        1440L -> "每日"
        else -> when {
            minutes % 1440L == 0L -> "${minutes / 1440} 天"
            minutes % 60L == 0L -> "${minutes / 60} 小时"
            else -> "$minutes 分钟"
        }
    }
    fun expired(now: Long) = resetMs != null && now >= resetMs
    fun value(now: Long) = remaining.takeUnless { expired(now) }
    fun percent(now: Long) = value(now)?.let { "$it%" } ?: "—"
    fun resetText(now: Long, short: Boolean = false): String {
        if (resetMs == null) return "重置时间未知"
        if (expired(now)) return "已到重置时间 · 待更新"
        val local = ZoneId.systemDefault()
        val end = Instant.ofEpochMilli(resetMs).atZone(local)
        val today = Instant.ofEpochMilli(now).atZone(local).toLocalDate()
        val date = when (end.toLocalDate()) {
            today -> "今天 "
            today.plusDays(1) -> "明天 "
            else -> end.format(DateTimeFormatter.ofPattern("M/d "))
        }
        val abs = date + end.format(DateTimeFormatter.ofPattern("HH:mm")) + " 重置"
        if (short) return abs
        val m = (resetMs - now + 59999) / 60000
        val duration = when {
            m >= 1440 -> "${m / 1440} 天 ${m % 1440 / 60} 小时"
            m >= 60 -> "${m / 60} 小时 ${m % 60} 分钟"
            else -> "$m 分钟"
        }
        return "$abs  ·  还剩 $duration"
    }
}
data class Group(val id: String, val name: String?, val blocked: Boolean, val windows: List<Window>) {
    fun label(shared: Boolean) = when {
        id == "codex" || id == "default" -> if (shared) "ChatGPT 与 Codex 共享" else name ?: "账户额度"
        else -> name ?: id
    }
    fun limited(now: Long) = blocked || windows.any { it.value(now) == 0 }
}

object Quota {
    fun select(groups:List<Group>, id:String?): Group? {
        val available = groups.filter { g -> g.windows.any { it.remaining != null } }
        return available.find { it.id==id } ?: available.firstOrNull()
    }
    fun parse(s: String?): List<Group> = runCatching {
        val groups = JSONObject(s ?: return emptyList()).getJSONArray("groups")
        (0 until groups.length()).mapNotNull { n ->
            val g = groups.optJSONObject(n) ?: return@mapNotNull null
            val id = g.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = (g.opt("name") as? String)?.replace(Regex("[\\p{Cntrl}]"), " ")?.trim()?.takeIf { it.isNotBlank() && it != "codex" }
            val windows = listOf("primary","secondary").mapNotNull slot@{ slot ->
                val w = g.optJSONObject(slot) ?: return@slot null
                fun int(key: String): Long? = when (val num = w.opt(key)) {
                    is Int -> num.toLong()
                    is Long -> num
                    else -> null
                }
                val used = int("usedPercent")?.takeIf { it in 0..100 }
                val mins = int("windowDurationMins")?.takeIf { it > 0 }
                val reset = int("resetsAt")?.takeIf { it in 1..253402300799L }?.times(1000)
                Window(slot, mins, used?.let { 100-it.toInt() }, reset)
            }.sortedBy { it.minutes ?: Long.MAX_VALUE }
            Group(id,name,g.optBoolean("blocked"),windows)
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())

    fun time(ms: Long, now: Long = System.currentTimeMillis()): String {
        if (ms == 0L) return "未更新"
        val local = ZoneId.systemDefault()
        val last = Instant.ofEpochMilli(ms).atZone(local)
        val fmt = if (last.toLocalDate()==Instant.ofEpochMilli(now).atZone(local).toLocalDate()) "HH:mm" else "M/d HH:mm"
        return last.format(DateTimeFormatter.ofPattern(fmt, Locale.CHINA))
    }

    fun message(code: String): String = when {
        code == "NOT_NATIVE" -> "本构建仅供界面预览，无法连接账户"
        code == "VAULT" -> "无法解锁本机凭据，请退出后重新登录"
        code == "RATE_LIMITS_AUTH_REQUIRED" || code.endsWith("_401") -> "授权已失效，请重新登录"
        code.endsWith("_403") -> "请检查账户或工作区访问权限"
        code.endsWith("_429") || code.endsWith("RATE_LIMITED") -> "请求过于频繁，请稍后再试"
        code.contains("TLS") -> "安全连接失败，请检查系统时间和网络"
        code.contains("NOT_SUPPORTED") -> "请在 ChatGPT 安全设置中开启设备码登录"
        code == "LOGIN_TIMEOUT" -> "本次登录已超时，请重试"
        code == "LOGIN_FAILED" -> "授权未完成，请检查设备码登录设置"
        code.contains("DESERIALIZE") -> "服务返回格式变更，请检查版本"
        code.contains("EMPTY") -> "该账户暂未提供可显示的额度"
        code == "UNTRUSTED_URL" -> "登录网址校验失败，已停止授权"
        code == "JNI_ERROR" || code.contains("RUNTIME") -> "账户服务启动失败，请重试"
        code == "OFFLINE" -> "当前无网络，恢复后再刷新"
        code.endsWith("5XX") -> "服务暂时不可用，请稍后重试"
        code.startsWith("LOGIN_START_HTTP") || code == "LOGIN_START_SERVER" -> "登录请求被拒绝，请检查设备码权限"
        else -> "暂时无法连接，请检查网络后重试"
    }
}
