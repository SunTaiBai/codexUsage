package cn.usage.pocket

import org.junit.Assert.*
import org.junit.Test
import org.json.*

class QuotaTest {
    private fun read(primary:String, secondary:String="null")=
        Quota.parse("""{"groups":[{"id":"codex","name":null,"primary":$primary,"secondary":$secondary}]}""").single()

    @Test fun weeklyCanBePrimary() {
        val g=read("""{"windowDurationMins":10080,"usedPercent":24,"resetsAt":1798137000}""")
        assertEquals("账户额度",g.label(false))
        assertEquals("ChatGPT 与 Codex 共享",g.label(true))
        val w=g.windows.single()
        assertEquals("每周",w.title)
        assertEquals(1798137000000L,w.resetMs)
        assertEquals("76%",w.percent(1798136999000L))
        assertEquals("—",w.percent(1798137000000L))
        assertTrue(w.resetText(1798137000000L).contains("待更新"))
    }
    @Test fun bothLimitsMustBeRespected() {
        val g=read("""{"windowDurationMins":10080,"usedPercent":24}""","""{"windowDurationMins":300,"usedPercent":100}""")
        assertEquals(listOf("5 小时","每周"),g.windows.map{it.title})
        assertEquals(listOf(0,76),g.windows.map { it.value(0) })
        assertTrue(g.limited(0))
    }
    @Test fun neverTurnMissingValuesIntoFreeUsage(){
        for(i in listOf("null","-1","101","1.24","true","\"24\"")) {
            val w=read("""{"usedPercent":$i,"windowDurationMins":null,"resetsAt":null}""").windows.single()
            assertNull(w.value(1))
            assertEquals("周期未知",w.title)
            assertEquals("重置时间未知",w.resetText(1))
        }
        assertNull(read("{}").windows.single().remaining)
        assertTrue(read("null").windows.isEmpty())
        assertTrue(Quota.parse("oops").isEmpty())
    }
    @Test fun preservesOtherGroupsAndPeriods(){
        val a=Quota.parse("""{"groups":[{"id":"codex","primary":{"usedPercent":62,"windowDurationMins":300}},{"id":"extra","name":"附加额度","primary":{"usedPercent":10,"windowDurationMins":60}},{"id":"codex"}]}""")
        assertEquals(2,a.size)
        assertEquals("附加额度",a.last().label(true))
        assertEquals("1 小时",a.last().windows.single().title)
        assertEquals("90%",a.last().windows.single().percent(0))
        assertEquals(38,a.first().windows.single().remaining)
    }
    @Test fun unsupportedTimeDoesNotWrap(){
        val w=read("""{"resetsAt":9223372036854775807,"windowDurationMins":-1,"usedPercent":0}""").windows.single()
        assertTrue(w.resetMs==null && w.minutes==null)
        assertEquals(100,w.remaining)
    }
    @Test fun serviceLimitOverridesPositiveBalance(){
        val a=Quota.parse("""{"groups":[{"id":"codex","blocked":true,"primary":{"usedPercent":0}}]}""")
        assertTrue(a.single().limited(0))
    }
    @Test fun skipGroupWithoutReadableWindow(){
        val groups=Quota.parse("""{"groups":[{"id":"codex","primary":null},{"id":"extra","secondary":{"usedPercent":25}}]}""")
        assertEquals("extra",Quota.select(groups,"codex")?.id)
        assertNull(Quota.select(groups.take(1),"codex"))
    }
}
