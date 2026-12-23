package cn.usage.pocket

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import java.util.concurrent.Executors

internal object Login {
    val executor=Executors.newSingleThreadExecutor()
    @Volatile var challenge: Pair<String,String>?=null
    @Volatile var active=false
    @Volatile var cancel=false
    @Volatile var clearing=false
    @Volatile var error=""
    fun start(c:Context) {
        if(active || clearing || c.signed)return
        if(c.prefs.getBoolean("erasePending",false)) { logout(c); return }
        active=true; cancel=false; challenge=null; error=""
        try { c.startForegroundService(Intent(c, LoginService::class.java)) }
        catch(_:Exception){active=false;error="无法启动登录，请返回应用重试。"}
    }
    fun logout(c: Context) {
        val app=c.applicationContext
        if(clearing || active)return
        clearing=true
        error=""
        Store.forget(app)
        executor.execute {
            try {
                Account.clear(app,true)
                if (!Vault.hasSession(app)) app.prefs.edit().remove("erasePending").commit()
                else error="未能清除本机授权，请重试或清除应用数据。"
            } catch(_:Exception){ error="清除本机授权失败，请重试或清除应用数据。" }
            finally { clearing=false; app.notifyChange() }
        }
    }
}

class LoginService: Service() {
    override fun onBind(i:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val app=applicationContext
        channel(LOGIN_CHANNEL)
        startForeground(20, Notification.Builder(this,LOGIN_CHANNEL)
            .setSmallIcon(R.drawable.ic_meter).setContentTitle("等待 ChatGPT 授权")
            .setContentText("点此返回额度小窗").setContentIntent(openIntent()).setOngoing(true).build())
        Login.executor.execute {
            var success=false
            try {
                val data=Account.begin(app)
                val url=data.getString("verification_url")
                val uri=Uri.parse(url)
                if (uri.scheme!="https" || uri.host!="auth.openai.com" || uri.userInfo!=null ||
                    uri.port != -1 || uri.path!="/codex/device") throw AccountException("UNTRUSTED_URL")
                Login.challenge=Pair(url,data.getString("user_code"))
                app.notifyChange()
                val until=SystemClock.elapsedRealtime()+900_000L
                while (!Login.cancel) {
                    if (SystemClock.elapsedRealtime()>until) throw AccountException("LOGIN_TIMEOUT")
                    if (Account.poll()) {
                        if(!Login.cancel) {
                            if(!Vault.hasSession(app)) throw AccountException("VAULT")
                            success=true
                            Store.connected(app)
                        }
                        break
                    }
                    Thread.sleep(350)
                }
            } catch(e:Exception) {
                val code=(e as? AccountException)?.reason ?: "RUNTIME_UNAVAILABLE"
                if (!Login.cancel) Login.error=Quota.message(code)+"  ("+code+")"
            } finally {
                if(!success)runCatching { Account.clear(app,false) }
                Login.challenge=null
                Login.active=false
                app.notifyChange()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int) {
        Login.cancel=true
        stopSelf(startId)
    }
}
