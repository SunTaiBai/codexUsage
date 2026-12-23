package cn.usage.pocket

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

internal fun MainActivity.overview() {
    val user=data
    val current=user.group()
    val windows=current?.windows.orEmpty().filter {it.remaining!=null || it.resetMs!=null}
    title("概览",user.today.format(DateTimeFormatter.ofPattern("M月d日 EEEE",Locale.CHINA)),true)
    page.apply {
        if(windows.isEmpty()) {
            add(card().apply {
                pad(18,20)
                add(txt(user.plan.title,19,ink,true));gap(9)
                add(txt(if(user.loading)"正在读取额度…" else "暂无可显示的额度",15,muted))
            })
        } else if(windows.size==1) {
            val win=windows.first()
            val left=win.value(user.now)
            val diameter=when {compactUi->104;screenDp>=386->136;else ->116}
            add(horizontal().apply {
                minimumHeight=170.dp
                background=GradientDrawable(GradientDrawable.Orientation.BL_TR,
                    intArrayOf(panel,panel,mix(panel,tint,if(night).85f else .92f))).apply {cornerRadius=27.dp.toFloat()}
                pad(if(compactUi)12 else 18,17)
                add(Graphic(this@overview,scheme) {
                    ring(w/2,h/2,min(w,h),left,win.caption(false),if((left ?: 100)<20)s.warning else s.first)
                }.apply {contentDescription=win.caption(false)+" "+win.percent(user.now)},diameter,diameter)
                space(if(compactUi)14 else 20)
                add(column().apply {
                    add(horizontal().apply {
                        add(logo(7),26,26);space(8)
                        add(txt(user.name(current),if(compactUi)16 else 19,ink,true).oneLine(),0,-2,1f)
                    })
                    gap(11)
                    add(txt(win.resetAt(user.now),if(compactUi)15 else 17,ink,true))
                    if(win.resetMs!=null && !win.expired(user.now)){
                        gap(5);add(txt("还剩 "+win.until(user.now),if(compactUi)14 else 16,accent,true))
                    }
                    gap(9);add(txt(user.status(Kind.RINGS),13,muted))
                },0,-2,1f)
                press(27){quotaDetails()}
                contentDescription=user.name(current)+" "+win.caption(false)+win.percent(user.now)+"，"+win.resetText(user.now)+"，点按查看所有额度"
            })
        } else {
            add(WidgetPreview(this@overview,user,WidgetSpec(kind=Kind.RINGS),embedded=true).apply {
                contentDescription=user.name(current)+"，"+windows.joinToString { it.caption(false)+it.percent(user.now)+"，"+it.resetText(user.now) }
                press(26){quotaDetails()}
            },-1,216)
        }
        if(current?.limited(user.now)==true)hint("当前额度组已触及限制。",warning)
        if(user.error.isNotEmpty() || user.stale) {
            hint((if(user.error.isNotEmpty())Quota.message(user.error) else "后台更新延迟")+
                if(user.last>0 && user.error!="RATE_LIMITS_EMPTY")"。当前是上次读数。" else "",warning)
        }
        gap(14)
        tokenChart()
        val stats=user.stats
        section("使用记录")
        add(card().apply {
            item(R.drawable.ios_flame,"连续使用",dayCount(stats.streak),orange)
            divider()
            item(R.drawable.ios_layers_outline,"累计 Token",compact(stats.total),purple)
            divider()
            add(horizontal().apply {
                pad(0,9);minimumHeight=54.dp
                add(icon(R.drawable.ios_grid,blue),21,21);space(12)
                add(txt("使用足迹",16),0,-2,1f)
                if(stats.days.isNotEmpty())add(Graphic(this@overview,scheme) {
                    val days=stats.history(user.today,21)
                    val peak=days.mapNotNull { it.second }.maxOrNull()?.coerceAtLeast(1) ?: 1
                    val side=min(w/7,h/3)
                    days.forEachIndexed {i,(_,n)->if(n!=null)rect(i%7*side,i/7*side,side-2,side-2,s.tile(n.toFloat()/peak),2f)}
                },80,33)
                space(7);add(icon(R.drawable.ios_chevron_forward,muted),15,16)
                press {detail=true;selectedHeatDay=null;render(true)}
            })
        })
        gap(20)
        add(card().apply {
            item(R.drawable.ios_trophy_outline,"使用成就",color=orange){recordsSheet()}
            divider();item(R.drawable.ios_time_outline,"周期与重置",color=accent){quotaDetails()}
            divider();item(R.drawable.ios_wallet_outline,"积分与重置次数",user.balance(),purple){creditSheet()}
            divider();item(R.drawable.ios_hardware_chip_outline,"模型列表",if(user.models.isEmpty())"—" else "${user.models.size} 个",blue){modelSheet()}
            if(example || prefs.getBoolean("statusEnabled",true)){
                val health=user.services.values.maxByOrNull {it.level}
                divider();item(R.drawable.ios_pulse_outline,"服务状态",when {
                    user.problem(Kind.HEALTH) -> "更新失败"
                    health==null -> "暂无数据"
                    health==Health.OK && Health.UNKNOWN in user.services.values->"部分未知"
                    health==Health.OK->"正常"
                    else ->"有异常"
                },accent){serviceSheet()}
            }
        })
        if(example) hint("当前为示例数据。切换顶部的套餐可预览不同周期。")
    }
}

private fun MainActivity.tokenChart() {
    val b=data
    val stats=b.stats
    val history=stats.history(b.today,range)
    val focus=history.indexOfFirst {it.first==selectedDate}.takeIf {it>=0} ?: range-1
    val value=history[focus].second
    val d=history[focus].first
    page.add(column().apply {
        pad(18,14,18,11);background=shape(panel,25)
        add(horizontal().apply {
            add(icon(R.drawable.ios_stats_chart,blue),21,21);space(7)
            add(txt("Token 用量",18,ink,true),0,-2,1f)
            add(horizontal().apply {
                pad(11,7);background=shape(pageColor,13)
                add(txt("近 $range 天",13,muted,true),-2);space(4);add(icon(R.drawable.ios_chevron_down,muted),13,13)
                press(13) {
                    choose("趋势范围",listOf("近 7 天","近 30 天"),if(range==7)0 else 1) {i->
                        range=if(i==0)7 else 30;selectedDate=null
                        if(!example)prefs.edit().putInt("trendDays",range).apply()
                        render()
                    }
                }
            },-2)
        })
        if(history.none {it.second!=null}) {
            gap(16)
            add(txt(if(b.loading)"正在读取用量…" else if("usage" in b.failed)"暂时无法读取 Token 用量" else "未提供每日 Token 记录",15,muted,true))
            hint(if(b.loading)"额度与每日统计分开获取。" else "可点右上角刷新。其他可用记录仍会显示。")
            gap(10)
        } else {
            add(horizontal().apply {
                add(txt(compact(value),36,ink,true).apply {
                    typeface=Fonts.digits(context,925)
                    press { info("Token 用量",d.format(DateTimeFormatter.ofPattern("M月d日"))+
                        (value?.let {"  ·  "+full(it)+" Token"} ?: "  ·  这一天没有返回记录")) }
                },-2)
                space(9)
                add(txt(if(d==b.today)"今日" else d.format(DateTimeFormatter.ofPattern("M月d日")),15,muted,true),-2)
            })
            gap(11)
            add(Graphic(this@tokenChart,scheme){
                bars(history,0f,0f,w,h,true,true,focus)
            }.apply {
                isClickable=true
                contentDescription=history.joinToString("，"){(d,n)->d.format(DateTimeFormatter.ofPattern("M月d日"))+compact(n)}
                setOnTouchListener {view,e->
                    when(e.actionMasked){
                        MotionEvent.ACTION_DOWN ->true
                        MotionEvent.ACTION_UP ->{
                            val i=(e.x/view.width*history.size).toInt().coerceIn(0,history.lastIndex)
                            selectedDate=history[i].first
                            view.performClick();render();true
                        }
                        else->false
                    }
                }
            },-1,115)
        }
        if("usage" in b.failed && b.statsAt>0)hint("更新失败，显示 "+Quota.time(b.statsAt,b.now)+" 的统计。",warning)
    })
}

private fun MainActivity.quotaDetails() {
    val b=data
    sheet("额度周期") {
        if(b.groups.isEmpty())hint("尚无可用数据")
        b.groups.filter {it.windows.isNotEmpty()}.forEach {g->
            gap(6)
            add(txt(g.label(b.shared),15,muted,true))
            if(g.limited(b.now))hint("已触及用量限制",warning)
            g.windows.forEach {win->
                gap(13)
                add(horizontal().apply {
                    add(txt(win.caption(false),16,ink,true),0,-2,1f)
                    add(txt(win.percent(b.now),21,accent,true),-2)
                })
                gap(6);add(Graphic(this@quotaDetails,scheme){line(0f,0f,w,win.value(b.now),s.first,h)},-1,7)
                hint(win.resetText(b.now))
            }
            gap(14)
        }
        hint("周期以账户返回为准。已到重置时间的读数会在刷新后恢复显示。")
    }
}

private fun MainActivity.recordsSheet() {
    val s=data.stats
    sheet("使用成就") {
        item(R.drawable.ios_flame,"当前连续",dayCount(s.streak),orange);divider()
        item(R.drawable.ios_trophy_outline,"最长连续",dayCount(s.best),orange);divider()
        item(R.drawable.ios_time_outline,"最长单次任务",duration(s.longestSeconds));divider()
        item(R.drawable.ios_stats_chart,"单日最高 Token",full(s.peak),blue);divider()
        item(R.drawable.ios_layers_outline,"累计 Token",full(s.total),purple)
        hint("由账户返回的统计，未提供的项目显示为横线。")
    }
}
private fun MainActivity.creditSheet() {
    val b=data
    sheet("积分与重置次数") {
        val balances=b.groups.filter {it.id in b.plan.balances}
        if(balances.size>1)balances.forEach {g->
            item(R.drawable.ios_wallet_outline,g.label(b.shared)+"积分",b.plan.balances.getValue(g.id),purple)
            divider()
        } else {
            item(R.drawable.ios_wallet_outline,"可用积分",b.balance(),purple);divider()
        }
        item(R.drawable.ios_refresh_outline,"可用重置",b.plan.resets?.let {"$it 次"} ?: "未提供")
        if(b.plan.expires!=null && b.plan.expires>b.now){
            val expires=java.time.Instant.ofEpochMilli(b.plan.expires).atZone(java.time.ZoneId.systemDefault())
            divider();item(R.drawable.ios_time_outline,"已知最早到期",expires.format(DateTimeFormatter.ofPattern("M/d HH:mm")))
        }
        hint("这里显示额外积分与可用的额度重置次数。仅供查看，不会使用积分。")
    }
}
private fun MainActivity.modelSheet() {
    val b=data
    sheet("模型列表") {
        if(b.models.isEmpty())hint(if(b.problem(Kind.MODELS))"读取失败，请稍后刷新。" else "暂未收到模型列表。")
        b.models.forEachIndexed {i,m->
            if(i>0)divider(0)
            add(column().apply {
                pad(0,11)
                add(txt(m.name+if(m.preferred)"  ·  默认" else "",16,if(m.preferred)accent else ink,true))
                if(m.efforts.isNotEmpty())hint("推理等级  "+m.efforts.joinToString("、"))
            })
        }
        hint(b.status(Kind.MODELS)+"。列表来自手机端 Codex 引擎，实际可用性以账户为准。")
    }
}
private fun MainActivity.serviceSheet() {
    val b=data
    sheet("服务状态") {
        Services.categories.keys.forEachIndexed {i,name->
            if(i>0)divider()
            val status=b.services[name] ?: Health.UNKNOWN
            item(R.drawable.ios_pulse_outline,name,status.label,when(status) {
                Health.UNKNOWN->muted
                Health.OK->accent
                else->warning
            })
        }
        hint(b.status(Kind.HEALTH)+"。汇总 OpenAI 状态页的相关服务，不能代表个人网络或账号情况。")
        gap(13);add(button("查看官方状态页",tint,accent){ open("https://status.openai.com/") })
    }
}

internal fun MainActivity.backHeader(label:String,back:()->Unit,done:(()->Unit)?=null) {
    (if(editor!=null)pinned else page).add(horizontal().apply {
        pad(3,0)
        add(icon(R.drawable.ios_chevron_back,ink).apply {
            pad(12);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription="返回";press(24,back)
        },48,48)
        add(txt(label,18,ink,true).apply { gravity=Gravity.CENTER },0,-2,1f)
        if(done!=null)add(txt("完成",16,blue,true).apply {gravity=Gravity.CENTER;press(20,done)},48,48)
        else space(48)
    })
}

internal fun MainActivity.heatPage() {
    val b=data
    val day=selectedHeatDay ?: b.today
    backHeader("使用足迹",{detail=false;render(true)})
    page.apply {
        gap(12)
        add(card().apply {
            pad(15,18);add(txt("近 16 周",18,ink,true));gap(14)
            val weeks=16
            add(Graphic(this@heatPage,scheme){heat(b,weeks,0f,0f,w,h,true,day)}.apply {
                contentDescription="16 周 Token 用量热力图，下面可查看每日用量"
                setOnTouchListener {view,e->
                    when(e.actionMasked) {
                        MotionEvent.ACTION_DOWN->true
                        MotionEvent.ACTION_UP->{
                            val col=((e.x-21.dp)/(view.width-21.dp)*weeks).toInt().coerceIn(0,weeks-1)
                            val row=((e.y-17.dp)/(view.height-17.dp)*7).toInt().coerceIn(0,6)
                            val selected=b.stats.calendarStart(b.today,weeks).plusDays((col*7+row).toLong())
                            if(selected<=b.today) {selectedHeatDay=selected;view.performClick();render()}
                            true
                        }
                        else->false
                    }
                }
            },-1,152)
            gap(13)
            add(horizontal().apply {
                add(txt(day.format(DateTimeFormatter.ofPattern("M月d日")),14,muted,true),0,-2,1f)
                val value=b.stats.days[day]
                add(txt(value?.let {full(it)+" Token"} ?: "暂无记录",17,blue,true),-2)
            })
            hint("点击方格查看当天数据。蓝色越深用量越高，灰色为 0，留白为暂无记录。")
        })
        gap(14)
        add(card().apply {
            item(R.drawable.ios_flame,"连续使用",dayCount(b.stats.streak),orange);divider()
            item(R.drawable.ios_trophy_outline,"最长连续",dayCount(b.stats.best),orange)
        })
        section("最近 30 天")
        val rows=b.stats.history(b.today,30).asReversed().filter {it.second!=null}
        if(rows.isEmpty())hint("账户尚未提供每日记录。")
        else add(card().apply {
            rows.forEachIndexed {i,(d,t)->
                if(i>0)divider(0)
                item(0,d.format(DateTimeFormatter.ofPattern("M月d日 EEE",Locale.CHINA)),full(t)+" Token")
            }
        })
    }
}
