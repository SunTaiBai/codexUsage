package cn.usage.pocket

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class InsightsTest {
    private val day=LocalDate.of(2026,12,23)
    private val now=day.atTime(9,41).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    @Test fun sortedBucketsMissingAndZeroRemainDifferent() {
        val s=ActivityStats.parse("""{"summary":{"lifetimeTokens":4294967296,"peakDailyTokens":0,"currentStreakDays":null,"longestStreakDays":-2,"longestRunningTurnSec":3601},"dailyUsageBuckets":[
            {"startDate":"2026-12-23","tokens":0},{"startDate":"2026-12-21","tokens":12},
            {"startDate":"2026-12-22","tokens":1.5},{"startDate":"2026-11-31","tokens":51},
            {"startDate":"2026-12-22","tokens":-1},{"startDate":"2026-12-22","tokens":"4"}
        ]}""")
        assertEquals(listOf(12L,null,0L),s.history(day,3).map{it.second})
        assertEquals(2,s.days.size)
        assertEquals(4294967296L,s.total); assertEquals(0L,s.peak)
        assertEquals(3601L,s.longestSeconds);assertNull(s.streak);assertNull(s.best)
        assertEquals("—",compact(s.days[day.minusDays(1)]))
        assertEquals("0",compact(s.days[day]))
    }
    @Test fun noHistoryIsNotTodayZero() {
        for(raw in listOf(null,"false","{}","""{"summary":{},"dailyUsageBuckets":null}""")) {
            val s=ActivityStats.parse(raw)
            assertEquals(30,s.history(day,30).size)
            assertTrue(s.history(day,7).all{ it.second==null })
            assertNull(s.total)
        }
    }
    @Test fun calendarStartsMondayAndCrossesYear() {
        val s=ActivityStats()
        assertEquals(LocalDate.of(2026,9,7),s.calendarStart(day,16))
        assertEquals(LocalDate.of(2026,12,28),s.calendarStart(LocalDate.of(2027,1,1),1))
        assertEquals(LocalDate.of(2024,2,29),s.history(LocalDate.of(2024,3,1),2)[0].first)
    }
    @Test fun proAndPlusUseActualWindowDurations() {
        val pro=Examples.make(now)
        val plus=Examples.make(now,true)
        assertEquals(listOf(10080L),WidgetSpec().windows(pro.group()).map {it.minutes})
        assertEquals(listOf(300L,10080L),WidgetSpec().windows(plus.group()).map {it.minutes})
        val spec=WidgetSpec(slot="secondary",both=false,used=true)
        val first=spec.windows(plus.group()).single()
        assertEquals(24,first.display(now,true));assertEquals(76,first.display(now,false))
        assertEquals("周六 13:41 重置",first.resetAt(now))
        assertEquals("3 天 4 小时",first.until(now))
        assertNull(first.display(first.resetMs!!,true))
        assertEquals("待更新",first.until(first.resetMs))
        assertEquals("每周",spec.windows(pro.group()).single().title)
        assertEquals("今天 12:27 重置",plus.group()!!.windows.first().resetAt(now))
        assertTrue(spec.windows(null).isEmpty())
    }
    @Test fun plusWindowAbsentDoesNotCreateFiveHours() {
        val raw="""{"plan":"plus","groups":[{"id":"codex","primary":{},"secondary":{"usedPercent":7,"windowDurationMins":10080}}]}"""
        val group=Quota.parse(raw).single()
        assertEquals("Codex Plus",Plan.parse(raw).title)
        assertEquals("每周",WidgetSpec().windows(group).single().title)
    }
    @Test fun quotaDoesNotBecomeUnlimitedWhenCreditFieldsMissing() {
        val raw="""{"plan":"pro","resetCount":0,"resetExpiresAt":1798137000,"groups":[
            {"id":"codex","credits":{"balance":"87.25","hasCredits":true}},
            {"id":"other","credits":{"unlimited":true}},{"id":"x","credits":{}},
            {"id":"abc","credits":{"hasCredits":false}}
        ]}"""
        val p=Plan.parse(raw)
        assertEquals("Codex Pro",p.title)
        assertEquals("87.25",p.balances["codex"])
        assertEquals("不限量",p.balances["other"])
        assertEquals("无可用积分",p.balances["abc"])
        assertNull(p.balances["x"]);assertEquals(0L,p.resets)
        assertEquals(1798137000000L,p.expires)
        assertNull(Plan.parse(null).resets)
        assertNull(Plan.parse("""{"resetExpiresAt":9223372036854775807}""").expires)
    }
    @Test fun componentsAreMappedByNameNotOrder() {
        val h=Services.parse("""{"components":[{"name":"Codex API","status":"operational"},
           {"name":"Codex on Web","status":"partial_outage"},
           {"name":"Responses","status":"operational"},
           {"name":"Unknown","status":"major_outage"}]}""")
        assertEquals(Health.PARTIAL,h["Codex"])
        assertEquals(Health.OK,h["API"])
        assertEquals(Health.UNKNOWN,h["ChatGPT"])
        assertTrue(Services.parse("unreachable").isEmpty())
        assertTrue(Services.parse("""{"components":[{"name":"Foo","status":"operational"}]}""").isEmpty())
    }
    @Test fun modelsExposeOnlyUsefulFields() {
        val m=CatalogModel.parse("""{"models":[{"name":"A","efforts":["low","medium","high","xhigh"]},
            {"name":"B","default":true},{"name":"B"},{"name":" "},{}]}""")
        assertEquals(listOf("B","A"),m.map {it.name})
        assertEquals(listOf("低","中","高","超高"),m.last().efforts)
        assertTrue(CatalogModel.parse(null).isEmpty())
    }
    @Test fun everyLayoutIsRoundTrippable() {
        for(k in Kind.entries) for(sz in Size.entries) {
            val v=WidgetSpec.preset(k).copy(size=sz,opacity=61,custom=0x789123,background=0x0099ff,group="extra",
                slot="secondary",used=true,both=false,clock=ClockStyle.LEFT,updated=false,showTokens=false,
                showStreak=false,days=30,weeks=8,firstModel="B",showChart=false)
            assertEquals(v,WidgetSpec.from(v.encode()))
        }
        val v=WidgetSpec.from("""{"kind":"renamed","size":"6x6","palette":200,"opacity":-2,"days":0,"weeks":-1}""")
        assertEquals(0,v.opacity);assertEquals(7,v.days);assertEquals(16,v.weeks)
        assertEquals(Kind.SUMMARY,v.kind)
    }
    @Test fun creditsCanBelongToGroupWithoutQuotaAndKeepTheirOwnSelection() {
        val source=Examples.make(now)
        val b=source.copy(groups=source.groups+Group("extra","附加",false,emptyList()),
            plan=Plan(balances=mapOf("codex" to "25","extra" to "40")))
        assertEquals("25",b.balance())
        val spec=WidgetSpec(Kind.CREDITS,group="extra")
        assertEquals("extra",b.group(spec)?.id)
        assertEquals("40",b.balance(spec))
        assertEquals("codex",b.group(spec.copy(kind=Kind.RINGS))?.id)
        assertEquals("未提供",b.copy(plan=Plan()).balance())
    }
    @Test fun staleUsageNeverGetsANewQuotaTimestamp() {
        val board=Examples.make(now).copy(failed=setOf("usage"),statsAt=now-3600000)
        assertEquals(now-3600000,board.timestamp(Kind.SUMMARY))
        assertEquals(now,board.timestamp(Kind.RINGS))
        assertTrue(board.status(Kind.SUMMARY).endsWith("缓存"))
        assertFalse(board.problem(Kind.MODELS))
    }
    @Test fun dualPeriodOrderingAndVisibilityPersistPerStyle() {
        val plus=Examples.make(now,true)
        val both=WidgetSpec(Kind.BARS,slot="secondary")
        val restored=WidgetSpec.from(both.encode())
        assertEquals(listOf("每周","5 小时"),restored.windows(plus.group()).map{it.title})
        assertEquals("每周",restored.copy(both=false).windows(plus.group()).single().title)
        assertEquals("每周",restored.copy(kind=Kind.RESET).windows(plus.group()).single().title)
        assertEquals("每周",restored.windows(Examples.make(now).group()).single().title)
    }
    @Test fun formattingAvoidsRoundingIntoWrongUnit() {
        assertEquals("—",compact(null));assertEquals("999",compact(999))
        assertEquals("1K",compact(1000));assertEquals("12.8M",compact(12_800_000))
        assertEquals("1M",compact(999999)); assertEquals("1B",compact(999999999))
        assertEquals("59 秒",duration(59))
        assertEquals("1 小时 1 分",duration(3661))
    }
}
