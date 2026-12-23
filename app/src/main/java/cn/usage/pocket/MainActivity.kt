package cn.usage.pocket

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.*
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : Screen() {
    internal lateinit var page:LinearLayout
    internal lateinit var scroll:ScrollView
    internal lateinit var pinned:LinearLayout
    private lateinit var nav:FrameLayout
    private lateinit var host:LinearLayout
    internal var tab=0
    internal var example=false
    internal var plus=false
    internal var range=7
    internal var editor:WidgetSpec?=null
    internal var widgetId=-1
    internal var galleryCategory=0
    internal var selectedDate:LocalDate?=null
    internal var selectedHeatDay:LocalDate?=null
    internal var detail=false
    internal lateinit var data:Board
    internal var demoInstant=0L
    internal val scheme get()=Scheme(WidgetSpec(),night)
    private val timer=Handler(Looper.getMainLooper())
    private val refreshClock=object:Runnable {
        override fun run() {
            if(signed && editor==null && tab==0)render()
            timer.postDelayed(this,60_000)
        }
    }
    private val receiver=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){render()}
    }
    private var ready=false
    private val backHandler by lazy { @Suppress("NewApi") android.window.OnBackInvokedCallback { goBack() } }
    private var registered=false

    override fun attachBaseContext(base:Context) {
        val mode=when(base.getSharedPreferences("pocket.v1",MODE_PRIVATE).getString("appearance","AUTO")){
            "LIGHT"->Configuration.UI_MODE_NIGHT_NO
            "DARK"->Configuration.UI_MODE_NIGHT_YES
            else->0
        }
        if(mode==0)super.attachBaseContext(base)
        else {
            val config=Configuration(base.resources.configuration)
            config.uiMode=config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or mode
            super.attachBaseContext(base.createConfigurationContext(config))
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false)
        val root=FrameLayout(this).apply {
            background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(if(night)0xff0d2322.toInt() else 0xffdff7f7.toInt(),pageColor,pageColor))
            if(Build.VERSION.SDK_INT>=30)setOnApplyWindowInsetsListener { view,ins ->
                val bars=ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                ins
            }
        }
        host=column()
        root.addView(host,FrameLayout.LayoutParams(if(screenDp==600)600.dp else -1,-1,Gravity.CENTER_HORIZONTAL))
        scroll=ScrollView(this).apply {isFillViewport=true;isVerticalScrollBarEnabled=false;overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS}
        page=column()
        scroll.addView(page,FrameLayout.LayoutParams(-1,-2))
        host.apply {
            pinned=column()
            add(pinned)
            add(scroll,-1,0,1f)
            nav=FrameLayout(this@MainActivity).apply {clipToPadding=false}
            add(nav)
        }
        setContentView(root)
        if(Build.VERSION.SDK_INT>=30) {
            val flags=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if(night)0 else flags,flags)
        }
        range=prefs.getInt("trendDays",7).takeIf {it==30} ?: 7
        if(state!=null) {
            tab=state.getInt("tab")
            example=state.getBoolean("example") && !signed
            plus=state.getBoolean("plus")
            demoInstant=state.getLong("demoInstant")
            detail=state.getBoolean("detail")
            widgetId=state.getInt("widget",-1)
            editor=state.getString("editor")?.let {WidgetSpec.from(it)}
            galleryCategory=state.getInt("category")
        } else readWidgetIntent(intent)
        if(prefs.getBoolean("erasePending",false)) Login.logout(this)
        else if(!signed && !Login.active && !Login.clearing && Vault.hasSession(this)) Store.connected(this)
        else if(signed){
            Store.schedule(this)
            if(last()==0L || (interval>0 && (!prefs.contains("usageAt") || stale(System.currentTimeMillis())))) Store.manual(this)
        }
    }
    override fun onSaveInstanceState(out:Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab",tab);out.putBoolean("example",example);out.putBoolean("plus",plus)
        out.putLong("demoInstant",demoInstant);out.putInt("widget",widgetId)
        out.putString("editor",editor?.encode());out.putBoolean("detail",detail)
        out.putInt("category",galleryCategory)
    }
    private fun readWidgetIntent(i:Intent) {
        val id=i.getIntExtra("widget_id",-1)
        if(id<0 || !signed || Store.needsLogin(this))return
        val size=WidgetRegistry.ids(this)[id] ?: return
        widgetId=id;tab=1;detail=false
        editor=WidgetRegistry.read(this,id,size)
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        setIntent(intent);readWidgetIntent(intent)
        render(true)
    }
    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(this,receiver,IntentFilter(CHANGE),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        timer.postDelayed(refreshClock,60_000)
    }
    override fun onStop() {
        timer.removeCallbacks(refreshClock);unregisterReceiver(receiver)
        super.onStop()
    }
    override fun onResume(){ super.onResume();render() }
    // Only used by API 29–32. API 33+ registers with OnBackInvokedDispatcher in render().
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Deprecated("Compatibility for Android 10 to 12")
    override fun onBackPressed(){goBack()}
    private fun goBack() {
        when {
            editor!=null -> closeEditor()
            detail -> {detail=false;selectedHeatDay=null;render(true)}
            tab!=0 -> changeTab(0)
            example -> exitDemo()
            else -> finish()
        }
    }
    internal fun closeEditor() {
        editor=null;widgetId=-1;render(true)
    }
    internal fun changeTab(index:Int) {
        tab=index;detail=false;editor=null;widgetId=-1;selectedDate=null
        render(true)
    }
    internal fun demoSwitch() {
        plus=!plus;selectedDate=null;render()
    }
    internal fun beginDemo() {
        example=true;plus=false
        demoInstant=LocalDate.now().atTime(9,41).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        changeTab(0)
    }
    internal fun exitDemo() {
        example=false;plus=false;changeTab(0)
    }
    internal fun refresh() {
        if(example){demoSwitch();return}
        if(prefs.getLong("waitUntil",0)>System.currentTimeMillis()){
            info("稍后刷新","请求过于频繁，请在 "+Quota.time(prefs.getLong("waitUntil",0))+" 后再试。")
        }else if(!Store.refreshing.get())Store.manual(this)
    }
    private fun tabs() {
        nav.pad(12,9,12,12)
        val row=horizontal().apply {background=shape(panel,34);pad(5,5);elevation=2.dp.toFloat()}
        val labels=listOf("概览","组件","设置")
        val icons=listOf(R.drawable.ios_pie_chart_outline,R.drawable.ios_albums_outline,R.drawable.ios_settings_outline)
        labels.forEachIndexed {i,label->
            val active=i==tab
            val color=if(active)accent else muted
            row.add(column().apply {
                gravity=Gravity.CENTER;pad(0,5)
                isSelected=active
                if(active)background=shape(tint,29)
                add(icon(icons[i],color),25,25);gap(2)
                add(txt(label,12,color,true),-2)
                press(29){changeTab(i)}
            },0,-2,1f)
        }
        nav.addView(row,FrameLayout.LayoutParams(-1,-2))
    }
    internal fun render(reset:Boolean=false) {
        if(isFinishing || isDestroyed)return
        if(signed)example=false
        val connected=(signed && !Store.needsLogin(this)) || example
        if(!connected) {
            editor=null;detail=false;widgetId=-1;tab=0
        }
        val y=if(reset || connected!=ready)0 else scroll.scrollY
        ready=connected
        if(Login.active && !signed)window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(Build.VERSION.SDK_INT>=33) {
            val custom=editor!=null || detail || tab!=0 || example
            if(custom!=registered){
                if(custom)onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backHandler)
                else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backHandler)
                registered=custom
            }
        }
        data=if(example)Examples.make(demoInstant,plus) else board()
        val showNav=connected && editor==null && !detail
        nav.removeAllViews();nav.visibility=if(showNav)View.VISIBLE else View.GONE
        if(showNav)tabs()
        pinned.removeAllViews();page.removeAllViews()
        if(editor!=null)page.pad(0,4,0,20)
        else if(tab==0 && connected && !detail && !compactUi)page.pad(12,21,12,14)
        else page.pad(if(compactUi)14 else 18,if(tab==0)16 else 14,if(compactUi)14 else 18,if(showNav)12 else 26)
        when {
            !connected -> landing()
            editor!=null -> editorPage(editor!!)
            detail -> heatPage()
            tab==1 -> gallery()
            tab==2 -> settings()
            else -> overview()
        }
        scroll.post { scroll.scrollTo(0,y) }
    }
    internal fun title(label:String,subtitle:String?=null,button:Boolean=false) {
        page.add(horizontal().apply {
            if(subtitle!=null && !compactUi)pad(5,0)
            add(column().apply {
                if(subtitle!=null){add(txt(subtitle,14,muted,true));gap(4)}
                add(txt(label,36,ink,true).apply {typeface=Fonts.heavy;isAccessibilityHeading=true})
            },0,-2,1f)
            if(example) {
                add(txt(if(plus)"Plus 示例" else "Pro 示例",13,accent,true).apply {
                    background=shape(panel,20);pad(11,12);press(20){demoSwitch()}
                    contentDescription=text.toString()+"，点按切换套餐示例"
                },-2);space(8)
            }
            if(button || example) {
                val action=when {
                    example -> icon(R.drawable.ios_close).apply{pad(11)}
                    data.loading -> ProgressBar(this@MainActivity).apply{pad(10)}
                    else -> icon(R.drawable.ios_refresh_outline).apply{pad(10)}
                }
                action.apply {
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    contentDescription=if(example)"退出示例" else if(data.loading)"刷新中" else "刷新"
                    background=shape(panel,24)
                    if(!data.loading)press(24){if(example)exitDemo() else refresh()}
                }
                add(action,46,46)
            }
        })
        page.gap(16)
    }
    private fun landing() {
        page.apply {
            add(horizontal().apply {
                add(logo(12),42,42);space(11)
                add(txt("额度小窗",24,ink,true),0,-2,1f)
                add(txt("使用说明",14,accent,true).apply{pad(7,13);press {help()}},-2)
            })
            gap(25)
            when {
                Login.clearing ->add(txt("正在清除本机登录信息…",15,muted))
                signed -> {
                    add(txt(Quota.message(data.error),18,warning,true));gap(16)
                    add(primary("清除失效授权"){confirmLogout()})
                }
                Login.active ->waiting()
                else -> {
                    add(horizontal().apply {
                        add(txt("桌面预览",15,muted,true),0,-2,1f)
                        add(txt("示例数据",12,accent,true).apply {background=shape(tint,10);pad(9,4)},-2)
                    });gap(9)
                    val sample=Examples.make(System.currentTimeMillis())
                    add(WidgetPreview(this@MainActivity,sample,WidgetSpec()).apply {
                        contentDescription="预览综合看板示例";press(26){beginDemo()}
                    },-1,((screenDp-36)*.63f).toInt().coerceIn(188,240))
                    gap(26);add(txt("让用量一目了然",24,ink,true))
                    gap(9);add(txt("查看剩余额度、重置时间和使用足迹。组件会根据你的账户自动调整显示周期。",15,muted))
                    gap(21)
                    add(primary("使用 ChatGPT 登录"){ Login.start(this@MainActivity);render(true) })
                    gap(10);add(button("体验 Pro 和 Plus 示例",panel,accent){beginDemo()})
                    if(Login.error.isNotEmpty())hint(Login.error,warning)
                    gap(15)
                    add(horizontal().apply {
                        gravity=Gravity.CENTER
                        add(icon(R.drawable.ios_lock_closed_outline,muted),15,15);space(5)
                        add(txt("官方网页授权，凭据仅在本机加密保存",12,muted),-2)
                    })
                    gap(12);add(txt("非官方客户端  ·  ${BuildConfig.VERSION_NAME}  测试版",12,muted).apply {
                        gravity=Gravity.CENTER;pad(0,12);press {about()}
                    })
                }
            }
        }
    }
    private fun LinearLayout.waiting() {
        val challenge=Login.challenge
        add(column().apply {
            background=shape(panel,24);pad(20)
            add(txt("连接 ChatGPT",22,ink,true))
            gap(12)
            if(challenge==null || Login.cancel){
                add(txt(if(Login.cancel)"正在取消…" else "正在获取一次性设备码…",15,muted))
                gap(18);add(ProgressBar(this@MainActivity),-1,36)
            }else {
                add(txt("在官方授权页登录并输入下方设备码。请勿把设备码发给他人。",15,muted))
                gap(18)
                add(txt(challenge.second,27,accent,true).apply {
                    typeface=Typeface.MONOSPACE;gravity=Gravity.CENTER;pad(5,18);background=shape(tint,14)
                    contentDescription="点击复制本次设备码"
                    press(14) {
                        val clip=ClipData.newPlainText("一次性设备码", challenge.second)
                        clip.description.extras=PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                        if(Build.VERSION.SDK_INT<33)Toast.makeText(this@MainActivity,"设备码已复制",Toast.LENGTH_SHORT).show()
                    }
                })
                gap(6)
                add(txt("点击上方设备码可复制到系统剪贴板",12,muted).apply{gravity=Gravity.CENTER})
                gap(14)
                add(primary("打开官方授权页"){open(challenge.first)})
                gap(15)
                add(txt("auth.openai.com  ·  正在等待授权",13,muted).apply{gravity=Gravity.CENTER})
            }
        })
        gap(15)
        add(button("取消登录",panel,accent){Login.cancel=true;render()})
        gap(15)
        add(txt("若无法登录，请先在 ChatGPT 的安全设置中允许设备码登录。完成后返回这里，应用会自动获取额度。",14,muted))
    }
    private fun settings() {
        title("设置")
        val ctx=this
        page.apply {
            if(example){
                add(card().apply {
                    item(R.drawable.ios_person_circle_outline,"当前示例",data.plan.title){demoSwitch()}
                    divider();item(R.drawable.ios_log_out_outline,"退出示例，返回登录"){exitDemo()}
                })
                hint("示例内容不会保存到账号，也不会显示在桌面。")
            } else {
                add(card().apply {
                    item(R.drawable.ios_person_circle_outline,"当前账户",data.plan.title)
                    divider();item(R.drawable.ios_link_outline,"查看官方用量"){open("https://chatgpt.com/codex/settings/usage")}
                    divider();item(R.drawable.ios_layers_outline,"共享额度标识",if(shared)"已确认" else "未确认") {
                        AlertDialog.Builder(ctx).setTitle("标记为共享额度？")
                            .setMessage("请先在 ChatGPT 的“设置 → 用量”确认。只会修改默认额度组的标题，不会合并数据。")
                            .setPositiveButton("确认共享"){_,_->prefs.edit().putBoolean("shared",true).apply();ctx.notifyChange()}
                            .setNegativeButton("使用默认标题"){_,_->prefs.edit().remove("shared").apply();ctx.notifyChange()}.show()
                    }
                    val all=data.groups.filter {g->g.windows.isNotEmpty()}
                    if(all.size>1) {
                        divider();item(R.drawable.ios_grid_outline,"默认额度组",ctx.selected(all)?.label(shared).orEmpty()){
                            choose("默认额度组",all.map{it.label(shared)},all.indexOf(ctx.selected(all))) {
                                prefs.edit().putString("selected",all[it].id).apply();ctx.notifyChange()
                            }
                        }
                    }
                })
                section("刷新与提醒")
                add(card().apply {
                    item(R.drawable.ios_time_outline,"自动刷新",if(interval==0)"仅手动" else "$interval 分钟"){
                        val periods=listOf(15,30,0)
                        choose("刷新频率",listOf("每 15 分钟","每 30 分钟","仅手动"),periods.indexOf(interval)){
                            prefs.edit().putInt("interval",periods[it]).apply();Store.schedule(ctx);ctx.notifyChange()
                        }
                    }
                    divider()
                    item(R.drawable.ios_notifications_outline,"低于 20% 时提醒",if(prefs.getBoolean("alerts",false))"已开启" else "已关闭"){
                        val enable=!prefs.getBoolean("alerts",false)
                        if(enable && Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),91)
                        else setAlerts(enable)
                    }
                    divider()
                    toggle("查询 OpenAI 服务状态",prefs.getBoolean("statusEnabled",true)){enabled->
                        val edit=prefs.edit().putBoolean("statusEnabled",enabled)
                        if(!enabled)edit.remove("health").remove("healthAt").remove("healthFailed")
                        edit.apply();ctx.notifyChange();if(enabled)refresh()
                    }
                })
                hint("ColorOS 省电策略可能推迟刷新。点组件右上角可手动更新，倒计时按最近一次重绘计算。")
            }
            section("外观与帮助")
            add(card().apply {
                val mode=Mode.entries.find {it.name==prefs.getString("appearance",null)} ?: Mode.AUTO
                item(R.drawable.ios_color_palette_outline,"应用外观",mode.title,blue){
                    choose("应用外观",Mode.entries.map{it.title},mode.ordinal){i->
                        prefs.edit().putString("appearance",Mode.entries[i].name).apply()
                        recreate()
                    }
                }
                divider();item(R.drawable.ios_help_circle_outline,"使用说明",color=purple){help()}
                divider();item(R.drawable.ios_information_circle_outline,"关于额度小窗",BuildConfig.VERSION_NAME,muted){about()}
            })
            if(!example){
                gap(22)
                add(button("退出登录并清除数据",panel,warning){confirmLogout()})
            }
        }
    }
    private fun setAlerts(enabled:Boolean){
        prefs.edit().putBoolean("alerts",enabled).apply()
        if(enabled)Store.manual(this) else getSystemService(NotificationManager::class.java).cancel(70)
        render()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,results)
        if(requestCode==91)setAlerts(results.firstOrNull()==PackageManager.PERMISSION_GRANTED)
    }
    private fun confirmLogout(){
        AlertDialog.Builder(this).setTitle("退出登录？").setMessage("本机凭据、用量缓存、组件设置和提醒将被清除，桌面组件会停止刷新。")
            .setPositiveButton("退出登录"){_,_->Login.logout(this);render(true)}
            .setNegativeButton("取消",null).show()
    }
    internal fun open(url:String) {
        try {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))}
        catch(_:ActivityNotFoundException){info("无法打开","请先安装或启用系统浏览器。")}
    }
    private fun about()=info("关于额度小窗","个人测试版 · 非 OpenAI 官方应用。\n\n基于 Usage Ring 和 OpenAI Codex App Server。图标采用 Ionicons，数字字体为 Nunito。许可及致谢随应用附带。\n\n登录凭据仅在本机加密保存，退出登录可清除。")
    private fun help()=info("使用说明","1   登录\n在 ChatGPT 安全设置中允许设备码登录，使用系统浏览器在官方网页授权。\n\n2   查看数据\n依据账户实际返回的周期显示额度。Token 是使用量，不能直接换算成剩余百分比。空白表示暂无数据。\n\n3   添加组件\n在“组件”页挑选样式，编辑内容及颜色后添加到桌面。也可长按桌面空白处，在小组件中搜索“额度小窗”。点已添加的组件可单独修改。\n\n4   刷新\n如有延迟，请检查 ColorOS 耗电管理与后台联网权限。请勿分享设备码或私密授权信息。")
}
