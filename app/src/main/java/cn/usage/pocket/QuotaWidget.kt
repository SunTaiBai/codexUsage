package cn.usage.pocket

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.util.UUID
import kotlin.math.roundToInt

class MiniWidget : QuotaWidget()
class StripWidget : QuotaWidget()
class LargeWidget : QuotaWidget()

internal object WidgetRegistry {
    val providers=mapOf(Size.MINI to MiniWidget::class.java, Size.WIDE to QuotaWidget::class.java,
        Size.STRIP to StripWidget::class.java, Size.LARGE to LargeWidget::class.java)
    fun ids(c:Context):Map<Int,Size> = buildMap {
        val manager=AppWidgetManager.getInstance(c)
        providers.forEach { (size,cls)->
            manager.getAppWidgetIds(ComponentName(c,cls)).forEach {id->put(id,size)}
        }
    }

    fun read(c:Context,id:Int,size:Size):WidgetSpec {
        val p=c.prefs
        val old=WidgetSpec.defaults(size).copy(group=p.getString("group.$id",null),slot=p.getString("window.$id",null))
        val raw=p.getString("widget.$id",null) ?: return old
        return WidgetSpec.from(raw,old).copy(size=size)
    }
    fun save(c:Context,id:Int,v:WidgetSpec) {
        c.prefs.edit().putString("widget.$id",v.encode()).remove("group.$id").remove("window.$id").apply()
        render(c,AppWidgetManager.getInstance(c),id,v.size,c.board())
    }

    fun pin(c:Context,spec:WidgetSpec):Boolean {
        val manager=AppWidgetManager.getInstance(c)
        val provider=ComponentName(c,providers.getValue(spec.size))
        val intent=Intent(c,WidgetPinned::class.java)
            .setAction("cn.usage.pocket.PIN."+UUID.randomUUID())
            .putExtra("template",spec.encode())
            .putExtra("generation",c.prefs.getLong("generation",0))
        // The Android launcher fills in EXTRA_APPWIDGET_ID. Keep this pending intent
        // explicit, one-shot, and restricted to our non-exported receiver.
        val flags=PendingIntent.FLAG_ONE_SHOT or if(Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0
        val success=PendingIntent.getBroadcast(c,0,intent,flags)
        val accepted=runCatching {
            if(!manager.isRequestPinAppWidgetSupported)return@runCatching false
            // Confirmation sheets can be much taller than the requested cells.
            // Preserve the ring's aspect ratio until the real host size is available.
            val sample=RemoteViews(c.packageName,R.layout.widget_pin).apply {
                setImageViewBitmap(R.id.widget_image,WidgetPainter(c,c.board(),spec).bitmap(spec.size.width,spec.size.height))
            }
            val extras=Bundle().apply {putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,sample)}
            manager.requestPinAppWidget(provider,extras,success)
        }.getOrDefault(false)
        if(!accepted)success.cancel()
        return accepted
    }
    fun render(c:Context,m:AppWidgetManager,id:Int,size:Size,b:Board) {
        val spec=read(c,id,size)
        val options=m.getAppWidgetOptions(id)
        val painter=WidgetPainter(c,b,spec)
        val enter=PendingIntent.getActivity(c,id+1000,Intent(c,MainActivity::class.java)
            .putExtra("widget_id",id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val refresh=if(b.login!=null)c.openIntent() else PendingIntent.getBroadcast(c,id,
            Intent(c,RefreshReceiver::class.java).setAction(REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val label=buildString {
            append(spec.kind.label+"，")
            if(spec.kind.quota)spec.windows(b.group(spec)).forEach {
                append(it.caption(spec.used)+(it.display(b.now,spec.used)?.let {n->"$n%"} ?: "待更新")+"，")
                if(spec.clock!=ClockStyle.NONE)append(it.resetAt(b.now)+"，")
            }
            if(spec.kind.usage) {
                if(spec.showTokens)append("今日 Token "+full(b.stats.days[b.today])+"，")
                if(spec.showStreak)append("连续使用 "+dayCount(b.stats.streak)+"，")
            }
            if(spec.kind==Kind.HEALTH)b.services.forEach { (name,h)->append(name+" "+h.label+"，") }
            if(spec.kind==Kind.MODELS)append(b.models.joinToString {it.name})
            if(spec.kind==Kind.CREDITS)append("积分 "+b.balance(spec)+"，")
            append(b.status(spec.kind))
        }
        fun layout(w:Int,h:Int)=RemoteViews(c.packageName,R.layout.widget).apply {
            setViewVisibility(R.id.widget_wait,View.GONE)
            setImageViewBitmap(R.id.widget_image,painter.bitmap(w.coerceIn(94,620),h.coerceIn(74,420)))
            setContentDescription(R.id.widget_image,label)
            setOnClickPendingIntent(R.id.widget_root,enter)
            setOnClickPendingIntent(R.id.widget_refresh,refresh)
        }
        if(Build.VERSION.SDK_INT>=31) {
            @Suppress("DEPRECATION")
            val sizes=options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width>0 && it.height>0 }.distinct()
            if(sizes.size in 1..3 && runCatching {
                val views=sizes.associateWith { layout(it.width.roundToInt(),it.height.roundToInt()) }
                m.updateAppWidget(id,if(views.size==1)views.values.first() else RemoteViews(views))
            }.isSuccess)return
        }
        val (width,height)=dimensions(c,options,size)
        runCatching {m.updateAppWidget(id,layout(width,height))}.onFailure {
            // Some launchers impose a lower bitmap allowance.
            runCatching { m.updateAppWidget(id,layout(width/2,height/2)) }
        }
    }
    fun dimensions(c:Context,options:Bundle,size:Size):Pair<Int,Int> {
        val portrait=c.resources.configuration.orientation!=Configuration.ORIENTATION_LANDSCAPE
        val w=options.getInt(if(portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val h=options.getInt(if(portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        return (w.takeIf {it>0} ?: size.width).coerceIn(94,620) to (h.takeIf {it>0} ?: size.height).coerceIn(74,420)
    }
}

class WidgetPinned:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action?.startsWith("cn.usage.pocket.PIN.")!=true ||
            intent.getLongExtra("generation",-1)!=context.prefs.getLong("generation",0)) return
        val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID)
        val spec=WidgetSpec.from(intent.getStringExtra("template") ?: return)
        if(WidgetRegistry.ids(context)[id]!=spec.size)return
        WidgetRegistry.save(context,id,spec)
        Store.redrawSchedule(context)
        context.sendBroadcast(Intent(CHANGE).setPackage(context.packageName))
    }
}

open class QuotaWidget : AppWidgetProvider() {
    override fun onUpdate(c:Context,manager:AppWidgetManager,ids:IntArray) {
        val board=c.board()
        val provider=WidgetRegistry.providers.entries.firstOrNull { it.value==javaClass }?.key ?: Size.WIDE
        ids.forEach { id->WidgetRegistry.render(c,manager,id,provider,board) }
        Store.redrawSchedule(c)
    }
    override fun onAppWidgetOptionsChanged(c:Context,m:AppWidgetManager,id:Int,b:Bundle) {
        val provider=WidgetRegistry.providers.entries.firstOrNull {it.value==javaClass}?.key ?: Size.WIDE
        WidgetRegistry.render(c,m,id,provider,c.board())
    }
    override fun onDeleted(context: Context, ids:IntArray) {
        val edit=context.prefs.edit()
        for(id in ids)edit.remove("group.$id").remove("window.$id").remove("widget.$id")
        edit.apply()
        context.sendBroadcast(Intent(CHANGE).setPackage(context.packageName))
    }
    override fun onDisabled(context:Context) { Store.redrawSchedule(context) }
    companion object {
        fun updateAll(c:Context) {
            val ids=WidgetRegistry.ids(c)
            if(ids.isEmpty())return
            val board=c.board()
            val m=AppWidgetManager.getInstance(c)
            ids.forEach { (id,provider)->WidgetRegistry.render(c,m,id,provider,board) }
        }
    }
}

class UpdateReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!=Intent.ACTION_MY_PACKAGE_REPLACED)return
        QuotaWidget.updateAll(context)
        Store.schedule(context)
        if(context.signed && context.interval>0)Store.manual(context)
    }
}
