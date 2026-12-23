package cn.usage.pocket

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/** The launcher and live preview render exactly the same layout at the host's actual size. */
internal class WidgetPainter(private val ctx:Context, private val data:Board, private val spec:WidgetSpec,
                              private val dark:Boolean=ctx.applicationContext.night) {
    fun bitmap(width:Int,height:Int):Bitmap {
        val density=ctx.resources.displayMetrics.density
        // Bound pixel memory even on high density devices and when users stretch the widget.
        val scale=min(density,sqrt(480000f/(width*height).coerceAtLeast(1)))
        val image=Bitmap.createBitmap((width*scale).roundToInt().coerceAtLeast(1),
            (height*scale).roundToInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        canvas.scale(scale,scale)
        draw(canvas,width.toFloat(),height.toFloat())
        return image
    }
    fun draw(canvas:Canvas,width:Float,height:Float,embedded:Boolean=false) {
        val w=width.coerceAtLeast(112f)
        val h=height.coerceAtLeast(98f)
        canvas.save();canvas.scale(width/w,height/h)
        WidgetLayout(ctx,canvas,w,h,Scheme(spec,if(embedded)ctx.night else dark),data,spec,embedded).draw()
        canvas.restore()
    }
}

internal class WidgetPreview(c:Context, var data:Board, var spec:WidgetSpec,private val embedded:Boolean=false):View(c) {
    var hostSize:Pair<Int,Int>?=null
    override fun onDraw(canvas:Canvas) {
        val density=resources.displayMetrics.density
        val size=hostSize
        val w=size?.first?.toFloat() ?: (width/density)
        val h=size?.second?.toFloat() ?: (height/density)
        if(w<=0f || h<=0f)return
        canvas.save();canvas.scale(width/w,height/h)
        WidgetPainter(context,data,spec).draw(canvas,w,h,embedded)
        canvas.restore()
    }
}

private class WidgetLayout(ctx:Context,c:Canvas,w:Float,h:Float,s:Scheme,val b:Board,val v:WidgetSpec,val embedded:Boolean):
    Plot(ctx,c,w,h,s) {
    val small=w<226
    val tiny=h<132
    val wide=w>=295
    val roomy=wide && h>=182
    val margin=when {w<140->10f;small->13f;wide->18f;else->14f}
    val inner=w-margin*2
    val now=b.now
    val g=b.group(v)
    val windows=v.windows(g)
    val first=windows.firstOrNull()
    val headerY=when {tiny->17f;small->20f;roomy->25f;else->21f}
    val top=headerY+if(tiny)13f else 18f
    val bottom=h-if(tiny)10f else 14f
    val stat=b.stats
    val summaryName=b.name(g)
    val digits=Fonts.digits(ctx,890)
    val footerY=h-if(roomy)23f else 17f
    val error=b.problem(v.kind)
    val clock=if(v.kind==Kind.RESET && v.clock==ClockStyle.NONE)ClockStyle.BOTH else v.clock
    val font=if(wide)14f else 12f
    val limited=g?.limited(now)==true && (v.kind.quota || v.kind==Kind.CREDITS)
    val expired=first?.expired(now)==true

    fun draw() {
        val radius=min(if(wide)29f else 24f,min(h,w)*.19f)
        paint.color=s.bg.alpha(v.opacity/100f)
        if(v.background==null && v.palette==0 && !s.dark) {
            paint.shader=LinearGradient(w*.36f,h*.2f,w,h,
                intArrayOf(paint.color,mix(s.bg,0xff74e3fa.toInt(),.19f).alpha(v.opacity/100f)),
                null,Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(0f,0f,w,h,radius,radius,paint)
        paint.shader=null
        if(b.login!=null) {
            header("额度小窗")
            center(if(b.login=="点按登录")"连接 ChatGPT" else "授权已失效",w/2,h*.53f,inner,
                if(small)15f else 21f,s.action,Fonts.bold)
            center(b.login,w/2,h-18,inner,12f,s.muted)
            return
        }
        val title=when(v.kind){
            Kind.SUMMARY,Kind.RINGS->summaryName
            Kind.BARS->summaryName
            Kind.FOCUS->first?.caption(v.used) ?: "剩余额度"
            Kind.RESET->(first?.title ?: "额度")+"重置"
            Kind.HEAT->"使用足迹"
            Kind.TREND->"今日 Token"
            else ->v.kind.label
        }
        header(title)
        if(v.kind.quota && first==null) {
            message(if(b.loading)"正在获取额度" else if(b.error.isNotEmpty())"暂无额度读数" else "未提供周期")
            return
        }
        if(small && v.kind.quota) {
            compactQuota(first!!)
            return
        }
        when(v.kind) {
            Kind.SUMMARY->summary(first!!)
            Kind.RINGS->rings()
            Kind.FOCUS->focus(first!!)
            Kind.BARS->progress()
            Kind.RESET->countdown(first!!)
            Kind.HEAT->calendar()
            Kind.TREND->trend()
            Kind.TOKENS->metrics(listOf("今日" to compact(stat.days[b.today]),"累计" to compact(stat.total),"单日峰值" to compact(stat.peak)))
            Kind.STREAK->metrics(listOf("当前连续" to dayCount(stat.streak),"最长连续" to dayCount(stat.best)))
            Kind.CREDITS->metrics(buildList {
                add("可用积分" to b.balance(v))
                add("重置次数" to (b.plan.resets?.let {"$it 次"} ?: "未提供"))
                if(b.plan.expires!=null && b.plan.expires>now)add("最早到期" to
                    localDate(b.plan.expires).format(java.time.format.DateTimeFormatter.ofPattern("M月d日")))
            })
            Kind.RECORDS->metrics(listOf("单日峰值" to compact(stat.peak),"最长任务" to duration(stat.longestSeconds),"连续纪录" to dayCount(stat.best)))
            Kind.HEALTH->health()
            Kind.MODELS->models()
        }
    }

    private fun header(title:String) {
        // The app has its own refresh button. Only launcher widgets have a 48dp refresh target.
        val iconSize=if(embedded)0f else if(small || tiny)16f else 20f
        val iconX=w-margin-iconSize
        if(!embedded)icon(R.drawable.ios_refresh_outline,iconX,headerY-iconSize/2,iconSize,
            if(error || limited)s.warning else s.action)
        val logoSize=if(small || tiny)0f else if(roomy)22f else 18f
        var x=margin
        if(logoSize>0) {
            val glyph=when(v.kind) {
                Kind.FOCUS,Kind.BARS->0
                Kind.TOKENS,Kind.TREND -> R.drawable.ios_stats_chart
                Kind.CREDITS -> R.drawable.ios_wallet_outline
                Kind.RESET -> R.drawable.ios_time_outline
                Kind.STREAK -> R.drawable.ios_flame
                Kind.RECORDS -> R.drawable.ios_trophy_outline
                Kind.MODELS -> R.drawable.ios_hardware_chip_outline
                Kind.HEALTH -> R.drawable.ios_pulse_outline
                else -> -1
            }
            if(glyph!=0) {
                if(glyph==-1)logo(x,headerY-logoSize/2,logoSize)
                else icon(glyph,x,headerY-logoSize/2,logoSize,when(v.kind){
                    Kind.TOKENS,Kind.TREND ->s.second
                    Kind.RECORDS,Kind.STREAK->s.flame
                    else->s.action
                })
                x+=logoSize+7f
            }
        }
        val showStreak=v.kind==Kind.HEAT && v.showStreak && stat.streak!=null && !error
        val note=when {
            b.login!=null->""
            limited->"已达限制"
            error || b.loading || (b.stale && v.kind!=Kind.MODELS) ->b.status(v.kind)
            showStreak && !small ->"连续 ${stat.streak} 天"
            v.updated && !small->b.status(v.kind)
            else ->""
        }
        val iconGap=if(showStreak && !small && !b.loading && !b.stale)16f else 0f
        val noteWidth=if(note.isEmpty())0f else min(if(small)inner*.42f else (inner*.39f),
            if(iconGap>0f)font*(if((stat.streak ?: 0L)>99L)6.8f else 6.2f) else if(roomy)103f else 92f)
        if(noteWidth>0) {
            val end=if(embedded)iconX else iconX-7f
            val color=if(error || limited)s.warning else if(iconGap>0)s.ink else s.muted
            val size=if(small)9f else if(iconGap>0)font else font-1
            if(iconGap>0)icon(R.drawable.ios_flame,end-noteWidth-2f,headerY-8f,16f,s.flame)
            right(note,end,headerY,noteWidth-iconGap,size,color,if(iconGap>0)Fonts.bold else Fonts.medium)
        }
        text(title,x,headerY,iconX-x-6f-if(noteWidth>0)noteWidth+6f else 0f,
            if(small)14f else if(roomy)18f else 15f,if(v.kind==Kind.FOCUS && s.dark)s.muted else s.ink,Fonts.bold)
    }

    private fun message(body:String) {
        center(body,w/2,(top+bottom)/2,inner,if(small)13f else 16f,s.muted,Fonts.medium)
    }
    private fun desc(win:Window,relative:Boolean=false):String=when {
        win.expired(now)->"待更新"
        win.resetMs==null->"重置时间未知"
        relative || clock==ClockStyle.LEFT->"还剩 "+win.until(now)
        else->win.resetAt(now)
    }
    private fun color(win:Window,i:Int=0):Int = when {
        (win.value(now) ?: 100)<20 -> s.warning
        i==0 -> s.first
        else -> s.second
    }
    private fun footer(win:Window) {
        if(clock==ClockStyle.NONE)return
        val py=footerY
        rect(margin,py-if(roomy)22f else 15f,inner,.7f,s.divider)
        val showBoth=clock==ClockStyle.BOTH && win.resetMs!=null && !win.expired(now)
        val sz=if(roomy)14f else 12f
        icon(R.drawable.ios_time_outline,margin,py-8,16f,s.action)
        text(desc(win),margin+21,py,(if(showBoth)inner*.54f else inner)-21,sz,s.ink,Fonts.medium)
        if(showBoth)right(desc(win,true),w-margin,py,inner*.44f,sz,s.action,Fonts.bold)
    }

    private fun compactQuota(win:Window) {
        val height=bottom-top
        val value=win.display(now,v.used)
        val n=value?.let {"$it%"} ?: "—"
        val show=clock!=ClockStyle.NONE
        val row=if(show)18f else 0f
        val free=height-row
        when {
            v.kind==Kind.RESET->{
                center(if(expired)"待更新" else win.until(now,true),w/2,top+free*.42f,inner,
                    23f,s.action,Fonts.heavy)
            }
            v.kind==Kind.BARS || v.kind==Kind.FOCUS || free<61 -> {
                val main=v.kind==Kind.FOCUS
                if(!main)center(win.caption(v.used),w/2,top+free*.1f,inner,12f,s.muted,Fonts.medium)
                center(n,w/2,top+free*(if(main).4f else .51f),inner,min(free*.62f,43f),
                    if(main)s.first else s.ink,digits)
                line(margin,top+free*.86f,inner,value,color(win),4.5f)
            }
            else->ring(w/2,top+free*.47f,min(inner,free),value,win.caption(v.used),color(win))
        }
        if(show)center(if(expired)"待更新" else if(clock==ClockStyle.LEFT && v.kind!=Kind.RESET)
            win.until(now,true)+"后重置" else win.resetAt(now),w/2,bottom-2,inner,11.5f,s.muted,Fonts.medium)
    }

    private fun summary(win:Window) {
        val second=windows.getOrNull(1)
        val token=v.showTokens
        val streak=v.showStreak
        if(!token && !streak) { rings();return }
        val withFooter=clock!=ClockStyle.NONE && !tiny
        val end=if(withFooter)footerY-(if(roomy)23 else 16) else bottom
        val history=if(token && v.showChart && end-top>=190f && w>=268)stat.history(b.today,7) else emptyList()
        val expanded=history.any {it.second!=null}
        val available=if(expanded)min((end-top)*.61f,163f) else end-top
        val cy=top+available*.5f
        val d=min(inner*.395f,available*.92f)
        val cx=margin+inner*.198f
        ring(cx,cy,d,win.display(now,v.used),win.caption(v.used),color(win))
        val x=margin+inner*.48f
        val rest=w-margin-x
        val rows=buildList {
            if(token)add(Triple("今日 Token",compact(stat.days[b.today]),R.drawable.ios_stats_chart))
            if(streak)add(Triple("连续使用",dayCount(stat.streak),R.drawable.ios_flame))
            if(second!=null)add(Triple(second.caption(v.used),second.display(now,v.used)?.let {"$it%"} ?: "—",R.drawable.ios_pie_chart_outline))
        }
        val rowH=min(available/rows.size,73f)
        rows.forEachIndexed { i,(title,n,glyph)->
            val y=cy+(i-(rows.size-1)*.5f)*rowH
            val tint=when(glyph){
                R.drawable.ios_flame->s.flame
                R.drawable.ios_stats_chart->s.second
                else->s.action
            }
            if(rowH>=41f) {
                val icon=if(rowH>54)16f else 13f
                val labelY=y-rowH*.235f
                icon(glyph,x,labelY-icon*.5f,icon,tint)
                text(title,x+icon+6,labelY,rest-icon-6,if(rowH>54)14f else 12f,s.ink,Fonts.bold)
                val spark=!expanded && glyph==R.drawable.ios_stats_chart && v.showChart && rest>135 && stat.days.isNotEmpty()
                val valueY=y+rowH*.17f
                text(n,x,valueY,if(spark)rest*.56f else rest,min(rowH*.45f,30f),
                    s.ink,if(n.contains('天')) Fonts.heavy else digits)
                if(spark)bars(stat.history(b.today,7),x+rest*.60f,valueY-rowH*.14f,rest*.40f,rowH*.31f,false,false)
            } else {
                text(title,x,y,rest*.55f,11.5f,s.muted,Fonts.medium)
                right(n,w-margin,y,rest*.43f,15f,s.ink,Fonts.bold)
            }
        }
        if(expanded) {
            val y=top+available
            val label=end-y>93f
            if(label)text("近 7 天",margin,y+10,inner,12.5f,s.muted,Fonts.medium)
            val chartTop=y+if(label)23 else 6
            bars(history,margin,chartTop,inner,end-chartTop-4,true,true)
        }
        if(withFooter)footer(win)
    }

    private fun rings() {
        val n=windows.size
        val rowH=if(clock!=ClockStyle.NONE)if(clock==ClockStyle.BOTH && roomy)41f else 21f else 0f
        val end=bottom-rowH
        val area=inner/n
        if(n==1 && !tiny && (!roomy || v.kind!=Kind.RINGS)) {
            val win=windows.first()
            val cy=(top+bottom)*.5f
            val d=min(inner*.43f,bottom-top)
            ring(margin+d*.53f,cy,d,win.display(now,v.used),win.caption(v.used),color(win))
            val xx=margin+inner*.49f
            val rest=w-margin-xx
            val rows=when(clock) {
                ClockStyle.AT->listOf(desc(win))
                ClockStyle.LEFT->listOf(desc(win,true))
                ClockStyle.BOTH->listOf(desc(win),desc(win,true)).distinct()
                ClockStyle.NONE->listOf(win.caption(v.used))
            }
            rows.forEachIndexed { index,label->
                text(label,xx,cy+(index-(rows.size-1)*.5f)*25f,rest,if(index==0)16f else 14f,
                    if(index==0)s.ink else s.action,Fonts.bold)
            }
            return
        }
        windows.forEachIndexed { i,win->
            val x=margin+area*(i+.5f)
            val centerY=(end+top)/2
            val d=min(end-top-2,area-10)
            val label=if(v.used)win.title+"已用" else win.title+"剩余"
            val value=win.display(now,v.used)
            if(d<66) {
                center(label,x,centerY-11,area-6,11f,s.muted)
                center(value?.let {"$it%"} ?: "—",x,centerY+8,area-6,24f,s.ink,digits)
                line(x-area*.38f,end-2,area*.76f,value,color(win,i),3f)
            } else ring(x,centerY,d,value,label,color(win,i))
            if(rowH>0) {
                center(desc(win),x,end+14,area-5,font-1,s.ink,Fonts.medium)
                if(rowH>25 && win.resetMs!=null && !win.expired(now))
                    center(desc(win,true),x,end+33,area-5,font-2,s.muted)
            }
        }
    }

    private fun focus(win:Window) {
        val second=windows.getOrNull(1)
        val end=if(second!=null)footerY-(if(roomy)27 else 18) else bottom
        val available=end-top
        val cy=top+available*.4f
        val n=win.display(now,v.used)
        val print=n?.let {"$it%"} ?: "—"
        val space=if(clock==ClockStyle.NONE)inner else inner*.49f
        text(print,margin,cy,space,min(72f,available*.82f),color(win),digits)
        if(clock!=ClockStyle.NONE) {
            val x=w/2+inner*.055f
            val showBoth=clock==ClockStyle.BOTH && win.resetMs!=null && !expired && available>=53
            if(available>50)rect(w/2,cy-available*.21f,1f,available*.42f,s.divider)
            text(desc(win),x,cy-if(showBoth)12 else 0,w-margin-x,font+1,s.ink,Fonts.medium)
            if(showBoth)text(desc(win,true),x,cy+12f,w-margin-x,font,s.muted,Fonts.medium)
        }
        val count=40
        val step=inner/count
        val bh=min(16f,available*.16f)
        for(i in 0 until count) {
            rect(margin+i*step,end-bh-2,step*.60f,bh,if(i<(n ?: 0)*count/100f)color(win) else s.divider,step*.30f)
        }
        if(second!=null) {
            val max=if(clock==ClockStyle.NONE)inner else inner*.56f
            text(second.caption(v.used)+"  "+(second.display(now,v.used)?.let {"$it%"} ?: "—"),
                margin,footerY,max,font+1,s.ink,Fonts.bold)
            if(clock!=ClockStyle.NONE)right(desc(second),w-margin,footerY,inner*.43f,font-1,s.muted)
        }
    }
    private fun progress() {
        val rowH=(bottom-top+5)/windows.size
        windows.forEachIndexed { i,win->
            val cy=top+rowH*(i+.5f)-3
            val spacing=min(rowH,110f)
            val valY=cy-spacing*.14f
            val n=win.display(now,v.used)
            val show=clock!=ClockStyle.NONE
            val titleWidth=if(show)inner*.284f else inner*.58f
            text(win.caption(v.used),margin,valY,titleWidth,font+1,s.ink,Fonts.bold)
            if(show)text(desc(win),margin+titleWidth+5,valY,inner*.42f,font-1,s.muted)
            right(n?.let {"$it%"} ?: "—",w-margin,valY,inner*.25f,min(31f,rowH*.54f),color(win,i),digits)
            line(margin,cy+spacing*.13f,inner,n,color(win,i),min(8f,rowH*.14f))
            if(clock==ClockStyle.BOTH && rowH>=74 && win.resetMs!=null && !win.expired(now)) {
                text(desc(win,true),margin,cy+spacing*.365f,inner,11.5f,s.muted)
            }
        }
    }
    private fun countdown(win:Window) {
        val cy=(top+bottom)/2
        val size=min((bottom-top)*.48f,47f)
        center(if(expired)"待更新" else win.until(now),w/2,cy-11,inner,size,s.ink,Fonts.heavy)
        val n=win.display(now,v.used)?.let { if(v.used)"已用 $it%" else "剩余 $it%" }
        val sub=if(clock==ClockStyle.LEFT) n ?: "距离重置" else listOfNotNull(win.resetAt(now),n).joinToString("  ·  ")
        center(sub,w/2,cy+size*.54f,inner,font,s.action,Fonts.medium)
    }
    private fun trend() {
        val history=stat.history(b.today,v.days)
        if(history.none {it.second!=null}){ message("暂无用量记录");return }
        val labels=!small && !tiny
        val chartTop=top+if(tiny)18 else if(small)26 else 34
        val count=compact(stat.days[b.today])
        text(count,margin,(top+chartTop)*.5f-2,inner*.62f,if(tiny)18f else if(small)22f else 30f,s.ink,digits)
        right("近 ${v.days} 天",w-margin,(top+chartTop)*.5f,inner*.36f,font-1,s.muted,Fonts.medium)
        bars(history,margin,chartTop,inner,h-chartTop-10,labels,!tiny)
    }
    private fun calendar() {
        if(stat.days.isEmpty()) { message("暂无使用记录");return }
        val nWeeks=if(small)min(8,v.weeks) else v.weeks
        val showFooter=!tiny && v.showTokens
        val end=if(showFooter)footerY-if(roomy)18 else 14 else bottom
        val showLabels=!small && end-top>=77
        val space=end-top
        val extra=space>208 && !small
        val calendarH=if(extra)min(space-53,max(142f,inner*.52f)) else space
        heat(b,nWeeks,margin,top,inner,calendarH,showLabels)
        if(extra) {
            val y=top+calendarH+(space-calendarH)/2
            text("最长连续",margin,y-12,inner*.49f,12f,s.muted)
            text(dayCount(stat.best),margin,y+10,inner*.48f,19f,s.ink,Fonts.bold)
            text("单日峰值",w/2+5,y-12,inner*.49f,12f,s.muted)
            text(compact(stat.peak),w/2+5,y+10,inner*.48f,20f,s.ink,digits)
        }
        if(showFooter) {
            if(roomy)rect(margin,end+6,inner,.7f,s.divider)
            val y=footerY+if(roomy)3 else 0
            val value=compact(stat.days[b.today])
            if(small) {
                text("今日 $value",margin,y,inner,font,s.blueText,Fonts.bold)
                return
            }
            text("今日",margin,y,32f,font,s.ink,Fonts.bold)
            val valueX=margin+font*2+4
            val valueSize=font+4
            paint.typeface=digits;paint.textSize=valueSize
            val run=paint.measureText(value)
            text(value,valueX,y,inner*.30f,valueSize,s.blueText,digits)
            if(wide && valueX+run+55 < w-margin-114)text("Token",valueX+run+4,y,48f,font,s.ink,Fonts.bold)
            val size=if(wide)12f else 9f
            val legendW=(size+3)*5
            val x=w-margin-legendW-17
            text("少",x-17,y,15f,12f,s.muted)
            repeat(5){ i-> rect(x+i*(size+3),y-size/2,size,size,s.tile(i/4f),size*.25f) }
            right("多",w-margin,y,15f,12f,s.muted)
        }
    }
    private fun metrics(values:List<Pair<String,String>>) {
        val cy=(top+bottom)/2
        if(small) {
            val main=values.first()
            val rows=if(tiny)0 else if(h<148)1 else 2
            val sub=values.drop(1).take(rows)
            val mid=(top+bottom-sub.size*19)/2
            text(main.first,margin,mid-14,inner,11.5f,s.muted)
            text(main.second,margin,mid+6,inner,if(main.second.endsWith("天"))25f else 28f,s.ink,digits)
            sub.forEachIndexed {i,(title,value)->
                val y=bottom-2-(sub.size-i-1)*18
                text(title,margin,y,inner*.5f,11f,s.muted)
                right(value,w-margin,y,inner*.49f,12f,s.action,Fonts.bold)
            }
            return
        }
        if(h>=191 && values.size>1) {
            val history=stat.history(b.today,7)
            val plot=v.kind==Kind.TOKENS && history.any {it.second!=null}
            val end=if(plot)(top+min((bottom-top)*.48f,112f)) else bottom
            when(v.kind) {
                Kind.TOKENS, Kind.STREAK -> {
                    val a=values.first()
                    val y=(top+end)*.5f
                    val leftWidth=if(values.size==3)inner*.40f else inner*.5f
                    val big=min((end-top)*.57f,49f)
                    text(a.first,margin,y-big*.58f,leftWidth-6,font,s.muted,Fonts.medium)
                    text(a.second,margin,y+big*.23f,leftWidth-8,big,s.action,digits)
                    rect(margin+leftWidth,y-(end-top)*.28f,1f,(end-top)*.56f,s.divider)
                    val rightX=margin+leftWidth+13
                    val free=w-margin-rightX
                    if(values.size==2){
                        text(values[1].first,rightX,y-big*.58f,free,font,s.muted,Fonts.medium)
                        text(values[1].second,rightX,y+big*.23f,free,big,s.ink,digits)
                    }else values.drop(1).forEachIndexed {i,(label,n)->
                        val mid=y+(i-.5f)*min(39f,(end-top)*.46f)
                        text(label,rightX,mid,free*.49f,font,s.muted)
                        right(n,w-margin,mid,free*.50f,20f,s.ink,digits)
                    }
                    if(plot)bars(history,margin,end+5,inner,bottom-end-3,true,true)
                }
                else -> {
                    val height=(bottom-top)/values.size
                    values.forEachIndexed {i,(label,n)->
                        val y=top+height*(i+.5f)
                        text(label,margin,y,inner*.4f,font+1,s.muted,Fonts.medium)
                        right(n,w-margin,y,inner*.60f,min(25f,height*.5f),if(i==0)s.action else s.ink,digits)
                        if(i>0)rect(margin,top+height*i,inner,.65f,s.divider)
                    }
                }
            }
            return
        }
        val unit=inner/values.size
        values.forEachIndexed { i,(name,n)->
            val x=margin+(i+.5f)*unit
            if(i>0) rect(x-unit/2,cy-18,.7f,36f,s.divider)
            center(name,x,cy-14,unit-5,font,s.muted,Fonts.medium)
            center(n,x,cy+12,unit-5,min(30f,unit*.29f),if(i==0)s.action else s.ink,
                if(n.any { it.code>255 })Fonts.heavy else digits)
        }
    }
    private fun health() {
        if(b.services.isEmpty()){message(if(error)"暂时无法查询" else "暂无状态数据");return}
        val rowH=(bottom-top)/b.services.size
        b.services.entries.forEachIndexed { i,(name,state)->
            val y=top+rowH*(i+.5f)
            val color=when(state) {
                Health.OK->if(s.dark)0xff53dfa0.toInt() else 0xff008e66.toInt()
                Health.UNKNOWN->s.muted
                else ->s.warning
            }
            rect(margin,y-4,8f,8f,color,4f)
            text(name,margin+14,y,inner*.56f-14,font+1,s.ink,Fonts.bold)
            right(state.label,w-margin,y,inner*.43f,font,color,Fonts.medium)
        }
    }
    private fun models() {
        val list=b.models.sortedByDescending { it.name==v.firstModel }
        if(list.isEmpty()){ message("未提供模型列表");return }
        val count=min(list.size,if(small)2 else if(roomy)4 else if(tiny)2 else 3)
        val rowH=(bottom-top)/count
        list.take(count).forEachIndexed {i,m->
            val y=top+rowH*(i+.5f)
            val show=m.efforts.isNotEmpty() && v.showChart
            val stacked=small && rowH>30 && show
            text(m.name,margin,y-if(stacked)8 else 0,if(show && !small)inner*.55f else inner,font,
                if(m.preferred)s.action else s.ink,Fonts.bold)
            if(stacked)text(m.efforts.joinToString(" · "),margin,y+8,inner,10f,s.muted)
            else if(show && !small)right(m.efforts.joinToString(" · "),w-margin,y,inner*.43f,font-2,s.muted)
        }
    }
}
