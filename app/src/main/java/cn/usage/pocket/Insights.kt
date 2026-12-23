package cn.usage.pocket

import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal fun localDate(ms:Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun json(raw:String?):JSONObject? = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
private fun JSONObject.count(key:String): Long? {
    val n = opt(key)
    return (when(n) {
        is Int -> n.toLong()
        is Long -> n
        else -> null
    })?.takeIf { it >= 0 }
}
private fun JSONObject.safeName(k:String, limit:Int=64) = (opt(k) as? String)
    ?.replace(Regex("[\\p{Cc}\\p{Cf}]"),"")?.trim()?.take(limit)?.takeIf { it.isNotEmpty() }

/** Counters are never synthesized from quota percentages. Missing days remain unknown. */
internal data class ActivityStats(
    val days:Map<LocalDate,Long> = emptyMap(),
    val total:Long? = null, val peak:Long? = null, val longestSeconds:Long? = null,
    val streak:Long? = null, val best:Long? = null
) {
    fun history(end:LocalDate, length:Int):List<Pair<LocalDate,Long?>> =
        (length-1 downTo 0).map { val d=end.minusDays(it.toLong()); d to days[d] }

    fun calendarStart(end:LocalDate,weeks:Int):LocalDate =
        end.minusDays(end.dayOfWeek.value-1L).minusWeeks(weeks-1L)

    companion object {
        fun parse(raw:String?):ActivityStats {
            val o=json(raw) ?: return ActivityStats()
            val s=o.optJSONObject("summary")
            val days=sortedMapOf<LocalDate,Long>()
            val buckets=o.optJSONArray("dailyUsageBuckets")
            if(buckets!=null) for(i in 0 until buckets.length()) {
                val row=buckets.optJSONObject(i) ?: continue
                val d=runCatching { LocalDate.parse(row.optString("startDate")) }.getOrNull() ?: continue
                val t=row.count("tokens") ?: continue
                days[d]=t
            }
            return ActivityStats(days,s?.count("lifetimeTokens"),s?.count("peakDailyTokens"),
                s?.count("longestRunningTurnSec"),s?.count("currentStreakDays"),s?.count("longestStreakDays"))
        }
    }
}

internal data class CatalogModel(val name:String, val efforts:List<String>, val preferred:Boolean) {
    companion object {
        fun parse(raw:String?):List<CatalogModel> {
            val a=json(raw)?.optJSONArray("models") ?: return emptyList()
            val names=mapOf("none" to "关闭","minimal" to "极低","low" to "低","medium" to "中",
                "high" to "高","xhigh" to "超高","max" to "最高")
            return (0 until a.length()).mapNotNull { i->
                val o=a.optJSONObject(i) ?: return@mapNotNull null
                val name=o.safeName("name") ?: return@mapNotNull null
                val levels=o.optJSONArray("efforts")
                val e=if(levels==null) emptyList() else (0 until levels.length()).mapNotNull { j->
                    levels.optString(j).lowercase(Locale.ROOT).let { names[it] ?: it.takeIf { k->k.matches(Regex("[a-z_]{1,14}")) } }
                }
                CatalogModel(name,e.distinct(),o.optBoolean("default"))
            }.distinctBy {it.name}.sortedByDescending {it.preferred}
        }
    }
}

internal data class Plan(val title:String="Codex", val resets:Long?=null, val expires:Long?=null,
                         val balances:Map<String,String> = emptyMap()) {
    companion object {
        fun parse(raw:String?):Plan {
            val obj=json(raw) ?: return Plan()
            val label=when(obj.optString("plan").lowercase(Locale.ROOT)) {
                "pro"->"Codex Pro"
                "prolite","self_serve_business_prolite"->"Codex Pro Lite"
                "plus"->"Codex Plus"
                "free"->"Codex Free"
                "go"->"Codex Go"
                "team","business","self_serve_business_usage_based"->"Codex Business"
                "enterprise","ent26","enterprise_cbp_automation","enterprise_cbp_usage_based"->"Codex Enterprise"
                "edu"->"Codex Edu"
                else->"Codex"
            }
            val balances=mutableMapOf<String,String>()
            obj.optJSONArray("groups")?.let { groups->
                for(i in 0 until groups.length()) {
                    val g=groups.optJSONObject(i) ?: continue
                    val key=g.safeName("id") ?: continue
                    val c=g.optJSONObject("credits") ?: continue
                    val n=c.safeName("balance",32)
                    balances[key]=when {
                        c.optBoolean("unlimited")->"不限量"
                        n!=null && n.matches(Regex("[0-9]+(?:[.][0-9]+)?"))->n
                        c.opt("hasCredits")==false -> "无可用积分"
                        c.opt("hasCredits")==true -> "有可用积分"
                        else -> continue
                    }
                }
            }
            return Plan(label,obj.count("resetCount"),obj.count("resetExpiresAt")?.takeIf{ it in 1..253402300799L }?.times(1000L),balances)
        }
    }
}

internal enum class Health(val label:String,val level:Int) {
    OK("正常",0), MAINTENANCE("维护中",1), DEGRADED("性能下降",2),
    PARTIAL("部分中断",3), DOWN("服务中断",4), UNKNOWN("状态未知",-1);

    companion object {
        fun fromCode(code:String)=when(code) {
            "operational"->OK
            "under_maintenance"->MAINTENANCE
            "degraded_performance"->DEGRADED
            "partial_outage"->PARTIAL
            "major_outage"->DOWN
            else->UNKNOWN
        }
    }
}

internal object Services {
    // The public summary has no stable product-level group in some versions.
    // Only aggregate known components. Don't infer service outages from HTTP errors.
    val categories = linkedMapOf(
        "Codex" to setOf("Codex","Codex API","Codex on Web","CLI","VS Code extension","Codex in ChatGPT Desktop"),
        "ChatGPT" to setOf("ChatGPT","Conversations","Voice mode","ChatGPT Work","Deep Research","Search","File uploads","Image Generation"),
        "API" to setOf("API","Chat Completions","Responses","Embeddings","Realtime","Files","Batch","Moderations","Fine-tuning","Images","Audio")
    )
    fun parse(raw:String?):Map<String,Health> {
        val arr=json(raw)?.optJSONArray("components") ?: return emptyMap()
        val list=(0 until arr.length()).mapNotNull {
            val row=arr.optJSONObject(it) ?: return@mapNotNull null
            row.optString("name") to Health.fromCode(row.optString("status"))
        }
        if(list.none { row->categories.values.any {row.first in it} && row.second!=Health.UNKNOWN })return emptyMap()
        return categories.mapValues { (_,names)->
            list.filter { it.first in names }.maxByOrNull { it.second.level }?.second ?: Health.UNKNOWN
        }
    }
}

internal fun compact(n:Long?):String {
    if(n==null || n<0) return "—"
    if(n<1000) return n.toString()
    var i=when {
        n>=1_000_000_000_000L -> 4
        n>=1_000_000_000L -> 3
        n>=1_000_000L -> 2
        else -> 1
    }
    fun round()=BigDecimal(n).movePointLeft(i*3).setScale(1,RoundingMode.HALF_UP)
    if(i<4 && round()>=BigDecimal(1000))i++
    return round().stripTrailingZeros().toPlainString()+listOf("","K","M","B","T")[i]
}

internal fun full(n:Long?)=n?.let { String.format(Locale.US,"%,d",it) } ?: "—"
internal fun dayCount(n:Long?)=n?.let {"$it 天"} ?: "—"
internal fun duration(seconds:Long?):String = when {
    seconds==null || seconds<0 -> "—"
    seconds<60 -> "$seconds 秒"
    seconds<3600 -> "${seconds/60} 分 ${seconds%60} 秒"
    else -> "${seconds/3600} 小时 ${seconds%3600/60} 分"
}

internal fun Window.until(now:Long,short:Boolean=false):String {
    val end=resetMs ?: return "重置时间未知"
    if(now>=end)return "待更新"
    val m=(end-now+59_999)/60_000
    return when {
        m>=1440 -> "${m/1440} 天 ${m%1440/60} 小时"
        m>=60 -> "${m/60} 小时 ${m%60} 分"
        else -> "$m 分钟"
    }.let { if(short) it.replace(" ","") else it }
}

internal fun Window.resetAt(now:Long,short:Boolean=false):String {
    val end=resetMs ?: return "重置时间未知"
    if(now>=end)return "已到重置时间 · 待更新"
    val t=Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault())
    val date=when(ChronoUnit.DAYS.between(localDate(now),t.toLocalDate())){
        0L->"今天"
        1L->"明天"
        in 2L..6L -> "周"+"一二三四五六日"[t.dayOfWeek.value-1]
        else->t.format(DateTimeFormatter.ofPattern("M/d"))
    }
    return date+" "+t.format(DateTimeFormatter.ofPattern("HH:mm"))+if(short)"" else " 重置"
}

internal fun Window.display(now:Long,used:Boolean) = value(now)?.let { if(used)100-it else it }
internal fun Window.caption(used:Boolean)=title+if(used)"已用" else "剩余"
