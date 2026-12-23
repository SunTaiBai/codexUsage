package cn.usage.pocket

import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import kotlin.math.*

private val categories=listOf("推荐","额度","统计","更多")
private val galleryKinds=listOf(
    listOf(Kind.SUMMARY,Kind.HEAT,Kind.TREND,Kind.FOCUS),
    listOf(Kind.RINGS,Kind.FOCUS,Kind.BARS,Kind.RESET,Kind.CREDITS),
    listOf(Kind.TOKENS,Kind.TREND,Kind.HEAT,Kind.STREAK,Kind.RECORDS),
    listOf(Kind.HEALTH,Kind.MODELS)
)

private fun MainActivity.startEditor(spec:WidgetSpec,id:Int=-1) {
    widgetId=id
    editor=spec
    render(true)
}

internal fun MainActivity.gallery() {
    title("组件")
    val signedIds=if(example)emptyMap() else WidgetRegistry.ids(this)
    page.apply {
        if(signedIds.isNotEmpty()) {
            add(card().apply {
                signedIds.entries.forEachIndexed {i,(id,size)->
                    val v=WidgetRegistry.read(this@gallery,id,size)
                    if(i>0)divider()
                    item(R.drawable.ios_albums_outline,"桌面 ${i+1} · "+v.kind.label,size.label){
                        startEditor(v,id)
                    }
                }
            })
            gap(13)
        }
        add(segmented(categories,galleryCategory) {galleryCategory=it;render(true)})
        if(example)hint("正在体验示例。登录后可以把组件添加到桌面。")
        else hint("点预览编辑样式和内容。桌面可同时放置多个组件。")
        val templates=galleryKinds[galleryCategory]
        templates.forEach { k->
            val spec=WidgetSpec.preset(k)
            gap(17)
            add(horizontal().apply {
                pad(2,0)
                add(txt(k.label,18,ink,true),0,-2,1f)
                add(txt(spec.size.label,14,muted,true),-2);space(8)
                add(icon(R.drawable.ios_chevron_forward,muted),16,16)
                press {startEditor(spec)}
            })
            gap(9)
            val display=WidgetPreview(this@gallery,data,spec)
            add(previewBlock(spec,display,true).apply {
                contentDescription=k.label+"，"+k.note+"，点按编辑"
                press(24){startEditor(spec)}
            })
        }
    }
}

private fun MainActivity.previewBlock(v:WidgetSpec,card:WidgetPreview,inGallery:Boolean):FrameLayout {
    val mini=v.size==Size.MINI
    val side=if(inGallery)12 else 16
    val available=screenDp-(if(inGallery) (if(compactUi)28 else 36) else 0)-side*2
    val actual=if(!inGallery && widgetId>=0)WidgetRegistry.dimensions(this,
        AppWidgetManager.getInstance(this).getAppWidgetOptions(widgetId),v.size) else null
    card.hostSize=actual
    val scale=actual?.let {min(1f,min(available.toFloat()/it.first,
        max(218f,resources.configuration.screenHeightDp*.35f)/it.second))} ?: 1f
    val target=if(actual!=null)(actual.first*scale).roundToInt() else if(mini)min(available,154) else min(available,410)
    val h=if(actual!=null)(actual.second*scale).roundToInt() else (target*v.size.height.toFloat()/v.size.width).roundToInt()
    return FrameLayout(this).apply {
        val bg=ImageView(context).apply {
            scaleType=ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.preview_wallpaper)
            if(v.mode==Mode.DARK || v.mode==Mode.AUTO && applicationContext.night)setColorFilter(0x9c061229.toInt(),android.graphics.PorterDuff.Mode.SRC_ATOP)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if(inGallery) {
            background=shape(tint,26);clipToOutline=true
        }
        addView(bg,FrameLayout.LayoutParams(-1,(h+side*2).dp))
        addView(card,FrameLayout.LayoutParams(target.dp,h.dp,Gravity.CENTER))
    }
}

/** The server exposes at most two windows. A checked row is visible. An unchecked one
 * can be brought back without losing its group or the rest of the widget styling. */
private fun MainActivity.periodRows(spec:WidgetSpec,first:Window,other:Window,update:(WidgetSpec)->Unit):LinearLayout {
    val ordered=listOf(first,other)
    val colors=Scheme(spec,applicationContext.night)
    val box=column()
    val rows=listOf(horizontal(),horizontal())
    val swap={update(spec.copy(slot=other.slot))}
    rows.forEachIndexed { i,row ->
        if(i>0)box.divider(36)
        val win=ordered[i]
        val selected=i==0 || spec.both
        val toggle=horizontal().apply {
            minimumHeight=51.dp
            val mark=if(selected)R.drawable.ios_checkmark_circle else R.drawable.ios_ellipse_outline
            val color=if(!selected)muted else if(i==0)colors.first else colors.second
            add(icon(mark,color),24,24);space(10)
            add(txt(win.title+"额度",16,if(selected)ink else muted),0,-2,1f)
            contentDescription=win.title+if(selected)"，已显示" else "，已隐藏"
            press {
                when {
                    !selected -> update(spec.copy(both=true))
                    spec.both -> update(spec.copy(slot=ordered[1-i].slot,both=false))
                    else -> Toast.makeText(context,"请至少保留一个周期",Toast.LENGTH_SHORT).show()
                }
            }
        }
        row.add(toggle,0,-2,1f)
        if(spec.both) {
            val grip=icon(R.drawable.ios_reorder_three_outline,muted).apply {
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription=if(i==0)"下移"+win.title else "上移"+win.title
                pad(10);press(18,swap)
            }
            var start=0f
            val direction=if(i==0)1f else -1f
            val sibling=rows[1-i]
            grip.setOnTouchListener { touch,event->
                when(event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touch.parent.requestDisallowInterceptTouchEvent(true)
                        start=event.rawY
                        row.translationZ=3.dp.toFloat()
                        row.background=shape(panel,12)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val distance=(event.rawY-start)*direction
                        val limit=row.height.toFloat()
                        row.translationY=direction*distance.coerceIn(0f,limit)
                        sibling.translationY=if(distance>limit*.5f)-direction*limit else 0f
                    }
                    MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                        val distance=(event.rawY-start)*direction
                        touch.parent.requestDisallowInterceptTouchEvent(false)
                        row.translationY=0f;sibling.translationY=0f
                        row.translationZ=0f;row.background=null
                        if(event.actionMasked==MotionEvent.ACTION_UP && (distance>row.height*.48f || abs(distance)<6.dp))
                            touch.performClick()
                    }
                }
                true
            }
            row.add(grip,46,46)
        }
        box.add(row)
    }
    return box
}

private fun MainActivity.applyEditor() {
    val value=editor ?: return
    when {
        example-> {
            info("示例预览","登录后可将自定义组件添加到桌面。当前示例不会写入账号。")
        }
        widgetId!=-1 -> {
            val size=WidgetRegistry.ids(this)[widgetId]
            if(size!=null) {
                WidgetRegistry.save(this,widgetId,value.copy(size=size))
                Toast.makeText(this,"已更新桌面组件",Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this,"该组件已从桌面移除",Toast.LENGTH_SHORT).show()
            closeEditor()
        }
        WidgetRegistry.pin(this,value)->{
            Toast.makeText(this,"请在桌面确认添加。完成后点组件可继续编辑。",Toast.LENGTH_LONG).show()
            closeEditor()
        }
        else->{
            val options=WidgetRegistry.ids(this)
            if(options.isNotEmpty()){
                choose("应用到已有组件", options.entries.mapIndexed {i,(id,size)->
                    "桌面 ${i+1} · "+WidgetRegistry.read(this,id,size).kind.label+"  "+size.label
                },-1){i->
                    val (id,size)=options.entries.elementAt(i)
                    WidgetRegistry.save(this,id,value.copy(size=size));closeEditor()
                }
            } else info("手动添加","长按桌面空白处，选择“小组件”或“插件”，搜索“额度小窗”，将 ${value.size.label} 组件拖到桌面。点它就可以选择“${value.kind.label}”和自定义配色。")
        }
    }
}

internal fun MainActivity.editorPage(v:WidgetSpec) {
    val ctx=this
    fun edit(new:WidgetSpec,reset:Boolean=false){
        editor=if(!reset)new.copy(opacity=editor?.opacity ?: v.opacity) else new
        render(reset)
    }
    val saved=widgetId!=-1
    val preview=WidgetPreview(this,data,v).apply {
        contentDescription=v.kind.label+"预览，"+v.size.label
    }
    backHeader("编辑小组件",{closeEditor()},{applyEditor()})
    // On small landscape screens the preview scrolls with the controls.
    val sticky=resources.configuration.screenHeightDp>=605
    (if(sticky)pinned else page).add(previewBlock(v,preview,false))
    val box=column().apply{pad(18,12,18,0)}
    page.add(box)
    box.apply {
        if(saved) {
            add(txt("按当前尺寸预览  ·  长按桌面组件可调整大小",13,muted).apply {gravity=Gravity.CENTER})
        } else {
            add(segmented(Size.entries.map {it.label},v.size.ordinal){edit(v.copy(size=Size.entries[it],opacity=editor?.opacity ?: v.opacity),true)})
        }
        if(example)hint("示例预览 · "+data.plan.title+"。登录后才能添加到桌面。")
        val g=data.group(v)
        val windows=g?.windows.orEmpty().filter {it.remaining!=null || it.resetMs!=null}
        val primary=v.windows(g).firstOrNull()
        val mini=(preview.hostSize?.first ?: v.size.width)<226
        val multi=v.kind.quota && !mini && v.kind!=Kind.RESET && windows.size==2
        if(multi && v.both) {
            gap(20)
            add(horizontal().apply {
                pad(4,0)
                add(txt("显示内容",18,ink,true),0,-2,1f)
                add(txt("拖动排序",13,muted),-2)
            })
            gap(10)
        } else section("显示内容")
        add(card().apply {
            item(0,"组件样式",v.kind.label){
                choose("组件样式",Kind.entries.map {it.label},v.kind.ordinal){i->
                    val next=Kind.entries[i]
                    if(next==v.kind)return@choose
                    val old=WidgetSpec.preset(v.kind)
                    val default=WidgetSpec.preset(next)
                    val fresh=v.mode==old.mode && v.palette==old.palette && v.background==null
                    edit(v.copy(kind=next,showChart=true,showStreak=true,showTokens=true,
                        opacity=editor?.opacity ?: v.opacity,
                        mode=if(fresh)default.mode else v.mode,palette=if(fresh)default.palette else v.palette,
                        clock=if(old.clock==v.clock)default.clock else v.clock),true)
                }
            }
            if(v.kind.quota || v.kind==Kind.CREDITS) {
                val groups=data.groups.filter { group->
                    if(v.kind==Kind.CREDITS) group.id in data.plan.balances
                    else group.windows.any {it.remaining!=null}
                }
                if(groups.size>1){
                    divider(0);item(0,"额度组",g?.label(data.shared).orEmpty()) {
                        choose("额度组",groups.map {it.label(data.shared)},groups.indexOf(g)){i->edit(v.copy(group=groups[i].id,slot=null))}
                    }
                }
            }
            if(v.kind.quota) {
                if(multi && primary!=null) {
                    divider(0)
                    add(periodRows(v,primary,windows.first {it.slot!=primary.slot}){edit(it)})
                } else if(windows.size>1) {
                    divider(0);item(0,"优先显示",primary?.title.orEmpty()) {
                        choose("首个周期",windows.map {it.title},windows.indexOf(primary)){i->edit(v.copy(slot=windows[i].slot))}
                    }
                } else if(primary!=null){ divider(0);item(0,"额度周期",primary.title) }
                if(!mini || v.kind!=Kind.RESET) {
                    divider(0);item(0,"显示数值",if(v.used)"已用比例" else "剩余比例") {
                        choose("显示数值",listOf("剩余比例","已用比例"),if(v.used)1 else 0){edit(v.copy(used=it==1))}
                    }
                }
                if(v.kind!=Kind.RESET) {
                    divider(0);item(0,"重置时间",v.clock.title) {
                        choose("重置时间",ClockStyle.entries.map {it.title},v.clock.ordinal){edit(v.copy(clock=ClockStyle.entries[it]))}
                    }
                }
            }
            if(v.kind==Kind.SUMMARY && !mini) {
                divider(0);toggle("今日 Token",v.showTokens){edit(v.copy(showTokens=it))}
                if(v.showTokens && v.size!=Size.WIDE) {
                    divider(0);toggle("用量迷你图",v.showChart){edit(v.copy(showChart=it))}
                }
                divider(0);toggle("连续使用天数",v.showStreak){edit(v.copy(showStreak=it))}
            }
            if(v.kind==Kind.HEAT) {
                if(!mini) {
                    divider(0);item(0,"显示范围","近 ${v.weeks} 周"){
                        val weeks=listOf(8,12,16)
                        choose("显示范围",weeks.map{"近 $it 周"},weeks.indexOf(v.weeks)){i->edit(v.copy(weeks=weeks[i]))}
                    }
                    divider(0);toggle("连续使用天数",v.showStreak){edit(v.copy(showStreak=it))}
                }
                divider(0);toggle("今日 Token",v.showTokens){edit(v.copy(showTokens=it))}
            }
            if(v.kind==Kind.TREND) {
                divider(0);item(0,"显示范围","近 ${v.days} 天"){
                    choose("显示范围",listOf("近 7 天","近 30 天"),if(v.days==7)0 else 1){edit(v.copy(days=if(it==0)7 else 30))}
                }
            }
            if(v.kind==Kind.MODELS) {
                if(data.models.size>1) {
                    divider(0);item(0,"优先显示",v.firstModel ?: "默认顺序"){
                        val list=listOf("默认顺序")+data.models.map{it.name}
                        choose("优先显示",list,list.indexOf(v.firstModel ?: "默认顺序")){i->
                            edit(v.copy(firstModel=if(i==0)null else list[i]))
                        }
                    }
                }
                divider(0);toggle("显示推理等级",v.showChart){edit(v.copy(showChart=it))}
            }
            if(!mini && !(v.kind==Kind.HEAT && v.showStreak && data.stats.streak!=null)) {
                divider(0);toggle("更新时间",v.updated){edit(v.copy(updated=it))}
            }
        })
        if(v.kind==Kind.HEALTH && !prefs.getBoolean("statusEnabled",true) && !example)hint("请先在设置中开启服务状态查询。")
        if(mini)hint("小尺寸优先显示主要数据。拖大后可显示更多内容。")
        section("外观")
        add(card().apply {
            gap(10)
            add(segmented(Mode.entries.map {it.title},v.mode.ordinal) {edit(v.copy(mode=Mode.entries[it],background=null))})
            gap(14)
            add(txt("主题色",15,ink,true))
            gap(8)
            add(colorPalette(v){edit(it)})
            gap(7);divider(0)
            item(0,"背景颜色",v.background?.let {hex(it)} ?: "默认"){
                choose("背景颜色",listOf("默认","自定义颜色"),if(v.background==null)0 else 1){ i->
                    if(i==0)edit(v.copy(background=null))
                    else colorChooser("背景颜色",v.background ?: Scheme(v,night).bg){edit(v.copy(background=it))}
                }
            }
            divider(0);gap(12)
            val alphaLabel=txt("${v.opacity}%",14,muted)
            add(horizontal().apply {
                add(txt("背景不透明度",16),0,-2,1f)
                add(alphaLabel,-2)
            })
            add(SeekBar(ctx).apply {
                max=100;progress=v.opacity;contentDescription="背景不透明度"
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar:SeekBar){}
                    override fun onStopTrackingTouch(bar:SeekBar){}
                    override fun onProgressChanged(bar:SeekBar,value:Int,user:Boolean){
                        if(user) {
                            val updated=v.copy(opacity=value)
                            editor=updated;preview.spec=updated;preview.invalidate()
                            alphaLabel.text="$value%"
                        }
                    }
                })
            },-1,42)
        })
        hint("桌面会按可用空间自动排版。透明背景下请选用与壁纸有足够对比度的文字配色。")
        gap(16)
        if(example)add(primary("返回组件图库"){closeEditor()})
        else add(primary(if(saved)"保存更改" else "添加到桌面"){applyEditor()})
        gap(9)
        add(button("恢复默认样式",panel,accent){edit(WidgetSpec.preset(v.kind).copy(size=v.size),true)})
    }
}

private fun hex(color:Int)=String.format("#%06X",color and 0xffffff)

private fun MainActivity.colorPalette(v:WidgetSpec,action:(WidgetSpec)->Unit)=horizontal().apply {
    val names=listOf("翡翠蓝","珊瑚紫","青柠绿","紫罗兰","暖橙","石墨","自定义主题色")
    for(i in names.indices) {
        val selected=v.palette==i
        val swatch=Graphic(this@colorPalette,scheme) {
            val a=min(w,h)*.78f
            val x=(w-a)/2;val y=(h-a)/2
            if(selected) {
                rect(x-3,y-3,a+6,a+6,accent,a)
                rect(x-1.4f,y-1.4f,a+2.8f,a+2.8f,panel,a)
            }
            if(i==6 && !selected) {
                icon(R.drawable.ios_color_palette_outline,x,y,a,accent)
            } else {
                val (one,two)=Accents.pair(v.copy(palette=i))
                rect(x,y,a,a,one,a/2)
                paint.color=two
                c.drawArc(x,y,x+a,y+a,315f,180f,true,paint)
            }
        }.apply {
            contentDescription=names[i];isSelected=selected
            press(22){
                if(i==6)colorChooser(names[i],v.custom){action(v.copy(palette=i,custom=it))}
                else action(v.copy(palette=i))
            }
        }
        add(swatch,0,44,1f)
    }
}
private fun MainActivity.colorChooser(title:String,color:Int,onSelect:(Int)->Unit) {
    val rgb=intArrayOf(Color.red(color),Color.green(color),Color.blue(color))
    val sample=txt("",18,ink,true).apply {gravity=Gravity.CENTER}
    fun value()=Color.rgb(rgb[0],rgb[1],rgb[2])
    fun update() {
        sample.background=shape(value(),16)
        sample.setTextColor(if(Color.luminance(value())>.185f)Color.BLACK else Color.WHITE)
        sample.text=hex(value())
    }
    update()
    val content=column().apply {
        pad(23,14)
        add(sample,-1,62)
        listOf("红","绿","蓝").forEachIndexed {i,label->
            val detail=txt(rgb[i].toString(),14,muted).apply {gravity=Gravity.END}
            add(horizontal().apply {
                add(txt(label,15),24)
                add(SeekBar(this@colorChooser).apply {
                    max=255;progress=rgb[i];contentDescription=label
                    setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                        override fun onStartTrackingTouch(bar:SeekBar){}
                        override fun onStopTrackingTouch(bar:SeekBar){}
                        override fun onProgressChanged(bar:SeekBar,v:Int,user:Boolean){
                            rgb[i]=v;detail.text=v.toString();update()
                        }
                    })
                },0,50,1f)
                add(detail,32)
            })
        }
    }
    AlertDialog.Builder(this).setTitle(title).setView(content)
        .setPositiveButton("使用"){_,_->onSelect(value() and 0xffffff)}.setNegativeButton("取消",null).show()
}
