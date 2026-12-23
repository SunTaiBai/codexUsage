package cn.usage.pocket

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.Bundle
import io.github.yunhyok.usagering.data.NativeCodexBridgeNative as Natives
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Framework-only emulator checks; never read account preferences or a real login directory.
 * Invoke with adb shell am instrument -w cn.usage.pocket.dev.test/cn.usage.pocket.PocketChecks.
 */
class PocketChecks:Instrumentation() {
    private var engine=false
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        engine=arguments?.getString("arm")=="true"
        start()
    }
    override fun onStart() {
        val result=Bundle()
        try {
            check(targetContext.packageName=="cn.usage.pocket.dev")
            val report=if(engine) nativeCheck() else paintCheck()
            result.putString("stream","\n$report\n")
            finish(Activity.RESULT_OK,result)
        } catch(e:Throwable) {
            result.putString("stream","\nFailure: "+e.stackTraceToString().take(2200))
            finish(Activity.RESULT_CANCELED,result)
        }
    }

    private fun nativeCheck():String {
        val ctx=targetContext
        val temp=File(ctx.cacheDir,"disconnected-"+UUID.randomUUID())
        check(temp.mkdir())
        val args=JSONObject().put("filesDir",temp.canonicalPath).put("schemaVersion",1)
        val response=JSONObject(Natives.start(ctx,args.toString(),ctx.classLoader,1,2,3,4))
        check(response.optBoolean("ok")) {response.optJSONObject("error")?.optString("code") ?: "start"}
        try {
            // An isolated, unauthenticated app server should reject account reads.
            val quota=JSONObject(Natives.readRateLimits("{}"))
            check(!quota.getBoolean("ok") && quota.getJSONObject("error").getString("code")=="RATE_LIMITS_AUTH_REQUIRED")
            val usage=JSONObject(Natives.readUsage("{}"))
            check(!usage.getBoolean("ok") && usage.getJSONObject("error").getString("code")=="RATE_LIMITS_AUTH_REQUIRED")
            val invalid=JSONObject(Natives.readModels("""{"method":"test"}"""))
            check(invalid.getJSONObject("error").getString("code")=="SECRET_FIELD_REJECTED")
            val thread=JSONObject(Natives.readUsage("""{"threadId":"test"}"""))
            check(thread.getJSONObject("error").getString("code")=="INVALID_REQUEST")
            val models=JSONObject(Natives.readModels("{}"))
            check(models.getString("method")=="readModels")
            if(models.getBoolean("ok"))check(models.getJSONObject("result").has("models"))
        } finally {
            check(JSONObject(Natives.shutdown("{}")).getBoolean("ok"))
        }
        return "Native startup, typed reads, request validation and shutdown passed without credentials."
    }
    private fun paintCheck():String {
        val ctx=targetContext
        val ref=LocalDate.of(2026,12,23).atTime(9,41).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pro=Examples.make(ref)
        val plus=Examples.make(ref,true)
        val empty=Board(ref,emptyList())
        val partial=pro.copy(stats=ActivityStats(),models=emptyList(),now=ref+8*86400000L,
            failed=setOf("usage","models"),stale=true)
        val folder=File(ctx.cacheDir,"layout-check").apply { mkdirs() }
        val sizes=listOf(112 to 94,148 to 148,226 to 98,278 to 114,301 to 144,354 to 160,354 to 222,348 to 334,420 to 370)
        var checked=0
        for(b in listOf(pro,plus,empty,partial)){
            for(kind in Kind.entries) {
                val spec=WidgetSpec.preset(kind)
                for((w,h) in sizes){
                    val bmp=WidgetPainter(ctx,b,spec,b==partial).bitmap(w,h)
                    check(bmp.allocationByteCount<=2_000_000)
                    check(bmp.getPixel(0,0)==0)
                    check(bmp.getPixel(bmp.width/2,bmp.height/2)!=0)
                    if((b===pro || b===plus) && (w==354 && h==222 || w==148 || w==348 || w==226)) {
                        write(folder,(if(b===pro)"pro" else "plus")+"-"+kind.name+"-$w",bmp)
                    }
                    bmp.recycle();checked++
                }
            }
        }
        for(size in Size.entries) {
            val spec=WidgetSpec.defaults(size)
            val b=if(size==Size.LARGE || size==Size.MINI)pro else plus
            val out=WidgetPainter(ctx,b,spec,false).bitmap(size.width,size.height)
            write(folder,"preview_"+size.name.lowercase(),out)
            out.recycle()
        }
        return "Passed $checked widget renders: Pro, Plus, empty and stale data; 13 styles and 9 host sizes."
    }
    private fun write(folder:File,name:String,image:Bitmap) {
        File(folder,"$name.png").outputStream().use {out->check(image.compress(Bitmap.CompressFormat.PNG,100,out))}
    }
}
