package cn.usage.pocket

import org.json.JSONObject
import java.time.LocalDate

internal enum class Kind(val label:String,val note:String) {
    SUMMARY("综合看板","剩余额度、Token 与连续使用"),
    RINGS("圆环仪表","多周期并排，单周期居中"),
    FOCUS("大字刻度","突出最关心的周期"),
    BARS("双行进度","紧凑查看各周期与重置时间"),
    HEAT("使用足迹","按天查看用量热力图"),
    TREND("用量趋势","近 7 天或 30 天"),
    TOKENS("Token 用量","今日、累计与单日峰值"),
    STREAK("连续使用","当前与最长连续天数"),
    RESET("重置倒计时","按当前时间计算"),
    CREDITS("积分与重置","可用余额与重置次数"),
    RECORDS("使用成就","峰值、最长任务和连续纪录"),
    HEALTH("服务状态","Codex、ChatGPT 与 API"),
    MODELS("模型列表","可选模型与推理等级");

    val quota get()=this in listOf(SUMMARY,RINGS,FOCUS,BARS,RESET)
    val usage get()=this in listOf(SUMMARY,HEAT,TREND,TOKENS,STREAK,RECORDS)
}

internal enum class Size(val label:String,val width:Int,val height:Int) {
    MINI("2×2",148,148), WIDE("4×2",296,152), STRIP("5×2",354,160), LARGE("5×3",354,222)
}

internal enum class Mode(val title:String) { AUTO("跟随系统"), LIGHT("浅色"), DARK("深色") }
internal enum class ClockStyle(val title:String) { BOTH("时间和倒计时"), AT("具体时间"), LEFT("倒计时"), NONE("隐藏") }

internal data class WidgetSpec(
    val kind:Kind=Kind.SUMMARY, val size:Size=Size.LARGE,
    val mode:Mode=Mode.AUTO, val palette:Int=0, val opacity:Int=100,
    val custom:Int=0x007B6A, val background:Int?=null,
    val group:String?=null, val slot:String?=null, val used:Boolean=false,
    val both:Boolean=true, val clock:ClockStyle=ClockStyle.BOTH, val updated:Boolean=true,
    val showTokens:Boolean=true, val showStreak:Boolean=true, val showChart:Boolean=true,
    val days:Int=7, val weeks:Int=16, val firstModel:String?=null
) {
    fun encode():String = JSONObject().apply {
        put("kind",kind.name);put("size",size.name);put("mode",mode.name)
        put("palette",palette);put("opacity",opacity);put("custom",custom)
        put("bg",background);put("group",group);put("slot",slot)
        put("used",used);put("both",both);put("clock",clock.name)
        put("updated",updated);put("tokens",showTokens);put("streak",showStreak)
        put("chart",showChart);put("days",days);put("weeks",weeks);put("model",firstModel)
    }.toString()

    fun windows(g:Group?):List<Window> {
        val original=g?.windows.orEmpty()
        val visible=original.filter { it.remaining!=null || it.resetMs!=null }
        val options=visible.ifEmpty { original }
        val first=options.find {it.slot==slot} ?: options.firstOrNull() ?: return emptyList()
        return if(both && kind!=Kind.RESET) listOf(first)+options.filterNot {it===first} else listOf(first)
    }
    companion object {
        fun from(raw:String?,fallback:WidgetSpec=WidgetSpec()):WidgetSpec {
            val j=json(raw) ?: return fallback
            return WidgetSpec(
                Kind.entries.find { it.name==j.optString("kind") } ?: fallback.kind,
                Size.entries.find { it.name==j.optString("size") } ?: fallback.size,
                Mode.entries.find { it.name==j.optString("mode") } ?: Mode.AUTO,
                j.optInt("palette").coerceIn(0,6),j.optInt("opacity",100).coerceIn(0,100),
                j.optInt("custom",0x007B6A) and 0xffffff,(j.opt("bg") as? Int)?.and(0xffffff),
                j.opt("group") as? String,j.opt("slot") as? String,j.optBoolean("used"),
                j.optBoolean("both",true),
                ClockStyle.entries.find { it.name==j.optString("clock") } ?: ClockStyle.BOTH,
                j.optBoolean("updated",true),j.optBoolean("tokens",true),
                j.optBoolean("streak",true),j.optBoolean("chart",true),
                if(j.optInt("days")==30)30 else 7, j.optInt("weeks",16).takeIf {it in setOf(8,12,16)}?:16,
                j.opt("model") as? String
            )
        }
        fun defaults(size:Size) = when(size) {
            Size.MINI -> WidgetSpec(Kind.RINGS,size,both=false)
            Size.WIDE -> WidgetSpec(Kind.RINGS,size)
            Size.STRIP -> WidgetSpec(Kind.BARS,size,clock=ClockStyle.AT,updated=false)
            Size.LARGE -> WidgetSpec()
        }
        fun preset(k:Kind) = when(k) {
            Kind.FOCUS->WidgetSpec(k,mode=Mode.DARK,palette=2)
            Kind.BARS->defaults(Size.STRIP).copy(palette=1)
            Kind.STREAK,Kind.RESET,Kind.TOKENS->WidgetSpec(k,Size.MINI)
            Kind.CREDITS,Kind.HEALTH->WidgetSpec(k,Size.STRIP)
            else->WidgetSpec(k)
        }
    }
}

internal data class Board(
    val now:Long,
    val groups:List<Group>,
    val chosen:String?=null,
    val shared:Boolean=false,
    val plan:Plan=Plan(),
    val stats:ActivityStats=ActivityStats(),
    val models:List<CatalogModel> = emptyList(),
    val services:Map<String,Health> = emptyMap(),
    val last:Long=0, val statsAt:Long=0, val modelsAt:Long=0, val healthAt:Long=0,
    val error:String="", val stale:Boolean=false, val loading:Boolean=false,
    val failed:Set<String> = emptySet(), val login:String?=null, val example:Boolean=false
) {
    val today:LocalDate by lazy { localDate(now) }
    fun group(spec:WidgetSpec=WidgetSpec()):Group? {
        if(spec.kind==Kind.CREDITS) {
            val available=groups.filter { it.id in plan.balances }
            return available.firstOrNull {it.id==(spec.group ?: chosen)}
                ?: available.firstOrNull {it.id=="codex"} ?: available.firstOrNull()
        }
        return Quota.select(groups,spec.group ?: chosen)
    }
    fun name(g:Group?)=when {
        g==null -> plan.title
        g.id !in listOf("default","codex") || shared || g.name!=null -> g.label(shared)
        plan.title=="Codex" -> "账户额度"
        else -> plan.title
    }
    fun balance(spec:WidgetSpec=WidgetSpec(Kind.CREDITS)):String =
        plan.balances[group(spec)?.id] ?: "未提供"
    fun timestamp(k:Kind)=when {
        k==Kind.HEALTH -> healthAt
        k==Kind.MODELS -> modelsAt
        k.usage && !k.quota -> statsAt
        k==Kind.SUMMARY && "usage" in failed && statsAt>0 -> minOf(last,statsAt)
        else -> last
    }
    fun problem(k:Kind)=when {
        k==Kind.HEALTH -> "health" in failed
        k==Kind.MODELS -> "models" in failed
        k.usage && !k.quota -> "usage" in failed
        else -> error.isNotEmpty() || k==Kind.SUMMARY && "usage" in failed && statsAt>0
    }
    fun status(k:Kind):String {
        val updated=timestamp(k)
        val time=Quota.time(updated,now)
        return when {
            login!=null -> login
            loading -> "正在刷新"
            problem(k) -> if(updated==0L)"更新失败" else "$time 缓存"
            stale && k!=Kind.MODELS && updated>0 -> "$time 延迟"
            updated==0L -> "未更新"
            else -> "$time 更新"
        }
    }
}

/** An isolated example for the in-app gallery. No path from examples to the account cache. */
internal object Examples {
    fun make(now:Long,plus:Boolean=false):Board {
        val today=localDate(now)
        val start=today.minusDays(27)
        val days=(120 downTo 0).mapNotNull { offset ->
            val d=today.minusDays(offset.toLong())
            if(offset>27 && (offset==28 || offset%9==0)) return@mapNotNull d to 0L
            val n=when {
                offset<7->listOf(128,89,48,67,98,67,42)[offset]
                offset<28-> ((offset*177+offset*offset*5)%91)+6
                else-> ((offset*177+offset*offset*5)%46)+1
            }
            d to n*100_000L
        }.toMap()
        val windows=buildList {
            if(plus)add(Window("primary",300,38,now+166*60_000L))
            add(Window(if(plus)"secondary" else "primary",10080,76,now+76*3600_000L))
        }
        return Board(now, listOf(Group("codex",null,false,windows)),
            plan=Plan(if(plus)"Codex Plus" else "Codex Pro",2,now+10*86400_000L,mapOf("codex" to "120")),
            stats=ActivityStats(days,386_000_000,22_100_000,4841,
                today.toEpochDay()-start.toEpochDay()+1,42),
            models=listOf(CatalogModel("模型 A",listOf("低","中","高"),true),CatalogModel("模型 B",listOf("中","高"),false)),
            services=Services.categories.mapValues { Health.OK },
            last=now,statsAt=now,modelsAt=now,healthAt=now,example=true)
    }
}
