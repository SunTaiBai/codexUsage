package cn.usage.pocket

import android.app.*
import android.content.*
import android.net.*
import androidx.work.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.net.URL
import java.time.ZoneId
import javax.net.ssl.HttpsURLConnection

internal val Context.prefs get() = applicationContext.getSharedPreferences("pocket.v1", Context.MODE_PRIVATE)
internal val Context.interval get() = prefs.getInt("interval",30)
internal val Context.signed get() = prefs.getBoolean("signed",false)
internal val Context.shared get() = prefs.getBoolean("shared",false)
internal val Context.groups get() = Quota.parse(prefs.getString("snapshot",null))
internal fun Context.last() = prefs.getLong("last",0)
internal fun Context.stale(now: Long) = interval > 0 && now-last() > interval*120_000L
internal fun Context.selected(all: List<Group>) = Quota.select(all,prefs.getString("selected","codex"))
internal fun Context.board(now:Long=System.currentTimeMillis()):Board {
    val p=prefs
    val login=when {
        !signed -> "点按登录"
        Store.needsLogin(this) -> "重新登录"
        else -> null
    }
    if(login!=null)return Board(now,emptyList(),login=login,error=p.getString("error","").orEmpty())
    val raw=p.getString("snapshot",null)
    return Board(now,Quota.parse(raw),p.getString("selected","codex"),shared,Plan.parse(raw),
        ActivityStats.parse(p.getString("usage",null)),CatalogModel.parse(p.getString("models",null)),
        if(p.getBoolean("statusEnabled",true)) Services.parse(p.getString("health",null)) else emptyMap(),
        last(),p.getLong("usageAt",0L),p.getLong("modelsAt",0L),
        p.getLong("healthAt",0L),p.getString("error","").orEmpty(),stale(now),Store.refreshing.get(),
        setOf("usage","health","models").filter {p.getBoolean(it+"Failed",false)}.toSet())
}
internal fun Context.notifyChange() {
    sendBroadcast(Intent(CHANGE).setPackage(packageName))
    QuotaWidget.updateAll(this)
}
internal const val CHANGE="cn.usage.pocket.STATE"
internal const val REFRESH="cn.usage.pocket.MANUAL"
internal const val LOGIN_CHANNEL="account"
internal const val LOW_CHANNEL="low-usage"

internal fun Context.openIntent() = PendingIntent.getActivity(this,10,Intent(this,MainActivity::class.java),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
internal fun Context.channel(id:String) {
    val isLogin=id==LOGIN_CHANNEL
    getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(
        id, if(isLogin) "登录进度" else "低额度提醒", if(isLogin) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT))
}

internal object Store {
    private const val PERIODIC = "quota.periodic.v1"
    private const val ONCE = "quota.manual.v1"
    private const val EXPIRY = "quota.local.expiry"
    private const val REDRAW = "quota.local.redraw"
    val refreshing=AtomicBoolean()
    private val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    @Synchronized fun schedule(c: Context) {
        val wm=WorkManager.getInstance(c)
        if(c.signed && c.interval>0 && !needsLogin(c)) {
            val req=PeriodicWorkRequest.Builder(QuotaWorker::class.java,c.interval.toLong(),TimeUnit.MINUTES)
                .setInitialDelay(c.interval.toLong(),TimeUnit.MINUTES).setConstraints(network).build()
            wm.enqueueUniquePeriodicWork(PERIODIC,ExistingPeriodicWorkPolicy.UPDATE,req)
        } else wm.cancelUniqueWork(PERIODIC)
        redrawSchedule(c)
    }
    fun redrawSchedule(c:Context) {
        val wm=WorkManager.getInstance(c)
        if(c.signed && !needsLogin(c) && WidgetRegistry.ids(c).isNotEmpty()) {
            // Clock redraws are local, even when account refresh is manual.
            val req=PeriodicWorkRequest.Builder(RedrawWorker::class.java,15,TimeUnit.MINUTES)
                .setInitialDelay(15,TimeUnit.MINUTES).build()
            wm.enqueueUniquePeriodicWork(REDRAW,ExistingPeriodicWorkPolicy.UPDATE,req)
        } else wm.cancelUniqueWork(REDRAW)
    }
    fun manual(c: Context) {
        if(!c.signed || needsLogin(c) || refreshing.get()) return
        WorkManager.getInstance(c).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequest.Builder(QuotaWorker::class.java)
                .setInputData(workDataOf("manual" to true)).build())
    }
    fun needsLogin(c: Context) = c.prefs.getString("error","").orEmpty().let {
        it=="RATE_LIMITS_AUTH_REQUIRED" || it.endsWith("_401") || it=="VAULT"
    }
    private fun scheduleLocalUpdates(c:Context, groups:List<Group>) {
        val wm=WorkManager.getInstance(c)
        wm.cancelAllWorkByTag(EXPIRY)
        val now=System.currentTimeMillis()
        val points=groups.flatMap { g->g.windows.mapNotNull { it.resetMs } }.toMutableSet()
        points.add(localDate(now).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
        if(c.interval>0) points.add(c.last()+c.interval*120_000L)
        points.filter {it>now}.sorted().take(12).forEach { ms->
            wm.enqueue(OneTimeWorkRequest.Builder(RedrawWorker::class.java)
                .setInitialDelay(ms-now+1000,TimeUnit.MILLISECONDS).addTag(EXPIRY).build())
        }
    }
    @Synchronized fun forget(c: Context) {
        c.prefs.edit().clear().putInt("interval",c.interval).putBoolean("erasePending",true)
            .putLong("generation", c.prefs.getLong("generation",0)+1).commit()
        WorkManager.getInstance(c).cancelUniqueWork(ONCE)
        WorkManager.getInstance(c).cancelAllWorkByTag(EXPIRY)
        schedule(c)
        c.getSystemService(NotificationManager::class.java).cancel(70)
        c.notifyChange()
    }
    @Synchronized fun connected(c:Context) {
        c.prefs.edit().putBoolean("signed",true).remove("error").commit()
        schedule(c)
        c.notifyChange()
        manual(c)
    }
    private fun health():String {
        val conn=URL("https://status.openai.com/api/v2/summary.json").openConnection() as HttpsURLConnection
        return try {
            conn.instanceFollowRedirects=false
            conn.useCaches=false
            conn.connectTimeout=5000
            conn.readTimeout=5000
            conn.setRequestProperty("Accept","application/json")
            check(conn.responseCode==200)
            val bytes=conn.inputStream.use { input ->
                val out=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(8192)
                while(true){
                    val n=input.read(buffer)
                    if(n<0)break
                    check(out.size()+n<=512*1024)
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
            bytes.toString(Charsets.UTF_8).also { check(Services.parse(it).isNotEmpty()) }
        } finally { conn.disconnect() }
    }
    private fun current(c:Context,gen:Long) = c.signed && !needsLogin(c) && gen==c.prefs.getLong("generation",0)
    private fun extra(c:Context, gen:Long, key:String, fetch:()->String) {
        if(!current(c,gen))return
        val data=try { fetch() } catch(_:Exception) {null} catch(_:LinkageError) {null}
        synchronized(this) {
            if(!current(c,gen) || key=="health" && !c.prefs.getBoolean("statusEnabled",true)) return
            val edit=c.prefs.edit().putBoolean(key+"Failed",data==null)
            if(data!=null)edit.putString(key,data).putLong(key+"At",System.currentTimeMillis())
            edit.commit()
        }
    }
    private fun extras(c:Context,gen:Long,force:Boolean) {
        extra(c,gen,"usage"){ Account.usage(c).toString() }
        c.notifyChange()
        if(force || System.currentTimeMillis()-c.prefs.getLong("modelsAt",0)>86400_000L) {
            extra(c,gen,"models"){ Account.models(c).toString() }
        }
        if(c.prefs.getBoolean("statusEnabled",true))extra(c,gen,"health"){health()}
    }
    fun refresh(c: Context,force:Boolean=false): Boolean {
        if (!c.signed || needsLogin(c) || !refreshing.compareAndSet(false,true)) return false
        val gen=c.prefs.getLong("generation",0)
        val now=System.currentTimeMillis()
        try {
            c.notifyChange()
            if(c.prefs.getLong("waitUntil",0)>now) return false
            val net=c.getSystemService(ConnectivityManager::class.java)
            if(net.activeNetwork==null) throw AccountException("OFFLINE")
            val snapshot=Account.read(c).toString()
            val items=Quota.parse(snapshot)
            val empty=items.none { g -> g.windows.any { it.remaining != null } }
            synchronized(this) {
                if (!c.signed || gen!=c.prefs.getLong("generation",0)) return false
                c.prefs.edit().putString("snapshot",snapshot).putLong("last",System.currentTimeMillis())
                    .remove("waitUntil").putString("error",if(empty)"RATE_LIMITS_EMPTY" else null).commit()
                scheduleLocalUpdates(c,items)
                alert(c,items)
            }
            c.notifyChange()
            extras(c,gen,force)
            return false
        } catch (e:Exception) {
            val code=(e as? AccountException)?.reason ?: "RUNTIME_UNAVAILABLE"
            synchronized(this) {
                if (!c.signed || gen!=c.prefs.getLong("generation",0)) return false
                val edit=c.prefs.edit().putString("error",code)
                if(code.endsWith("_429")) edit.putLong("waitUntil",now+15*60_000)
                if(code=="RATE_LIMITS_AUTH_REQUIRED" || code.endsWith("_401") || code=="VAULT"){
                    edit.remove("snapshot").remove("last").remove("shared").remove("selected")
                    for(key in listOf("usage","models","health"))edit.remove(key).remove(key+"At").remove(key+"Failed")
                    c.getSystemService(NotificationManager::class.java).cancel(70)
                }
                edit.commit()
                if(needsLogin(c)) schedule(c)
            }
            if(code !in setOf("OFFLINE","VAULT","LOGIN_IN_PROGRESS") && !code.endsWith("_429") && current(c,gen)) {
                extras(c,gen,force)
            } else if(code=="OFFLINE" && current(c,gen)) synchronized(this) {
                if(current(c,gen))c.prefs.edit().putBoolean("usageFailed",true).putBoolean("healthFailed",true)
                    .putBoolean("modelsFailed",true).commit()
            }
            return code=="OFFLINE" || code.endsWith("TRANSPORT") || code.endsWith("TIMEOUT") || code.endsWith("_5XX")
        } finally {
            refreshing.set(false)
            c.notifyChange()
        }
    }
    private fun alert(c:Context,items:List<Group>) {
        if(!c.prefs.getBoolean("alerts",false)) return
        val manager=c.getSystemService(NotificationManager::class.java)
        if(!manager.areNotificationsEnabled()) return
        val group=c.selected(items) ?: return
        val now=System.currentTimeMillis()
        val low=group.windows.filter { w ->
            val balance=w.value(now) ?: return@filter false
            val k="low:${group.id}:${w.slot}:${w.minutes}"
            val period=w.resetMs ?: -1L
            val seen=c.prefs.getLong(k,0)==period
            if(balance>=20 && w.resetMs==null)c.prefs.edit().remove(k).apply()
            if(balance<20 && !seen) {
                c.prefs.edit().putLong(k,period).apply()
                true
            } else false
        }
        if(low.isEmpty()) return
        c.channel(LOW_CHANNEL)
        val text=low.joinToString("，") { it.title+"剩余 "+it.percent(now) }
        val n=Notification.Builder(c,LOW_CHANNEL).setContentTitle("额度不足 20%")
            .setContentText(text).setSmallIcon(R.drawable.ic_meter).setContentIntent(c.openIntent())
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build()
        try { manager.notify(70,n) } catch(_:SecurityException) { }
    }
}

class QuotaWorker(c:Context,params:WorkerParameters): Worker(c,params) {
    override fun doWork() = if(Store.refresh(applicationContext,inputData.getBoolean("manual",false)) && runAttemptCount<2) Result.retry() else Result.success()
}

class RedrawWorker(c:Context,params:WorkerParameters): Worker(c,params) {
    override fun doWork(): Result {
        if(applicationContext.signed) applicationContext.notifyChange()
        return Result.success()
    }
}

class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent:Intent) {
        if (intent.action==REFRESH) Store.manual(context)
    }
}
