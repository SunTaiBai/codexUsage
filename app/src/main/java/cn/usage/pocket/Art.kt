package cn.usage.pocket

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.View
import kotlin.math.*

internal val Context.night get() =
    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

internal fun Int.alpha(f:Float)=(this and 0xffffff) or ((f.coerceIn(0f,1f)*255).roundToInt() shl 24)
internal fun mix(a:Int,b:Int,f:Float):Int {
    fun part(c:Int,d:Int)=(c+(d-c)*f.coerceIn(0f,1f)).roundToInt()
    return Color.rgb(part(Color.red(a),Color.red(b)),part(Color.green(a),Color.green(b)),part(Color.blue(a),Color.blue(b)))
}

internal object Fonts {
    private val weights=mutableMapOf<Int,Typeface>()
    @Synchronized fun digits(c:Context,weight:Int=850)=weights.getOrPut(weight) {
        // Typeface.create(Typeface, weight, ...) may select a variable font's
        // default instance. Pin the wght axis for the large numerical readouts.
        runCatching {
            val font=android.graphics.fonts.Font.Builder(c.resources,R.font.nunito)
                .setFontVariationSettings("'wght' $weight").setWeight(weight).build()
            val family=android.graphics.fonts.FontFamily.Builder(font).build()
            Typeface.CustomFallbackBuilder(family).setStyle(font.style).build()
        }.getOrElse { heavy }
    }
    val normal:Typeface=Typeface.DEFAULT
    val medium:Typeface=Typeface.create(Typeface.DEFAULT,550,false)
    val bold:Typeface=Typeface.create(Typeface.DEFAULT,720,false)
    val heavy:Typeface=Typeface.create(Typeface.DEFAULT,870,false)
}

internal object Accents {
    // Ring and activity hues are independently legible in either appearance.
    val pairs=listOf(0x00AD80 to 0x147FFB,0xFF705D to 0x6578F9,0xB7ED48 to 0x6DDCAD,
        0x8F6CF8 to 0xEA6E9F,0xF69129 to 0xF36851,0x647388 to 0x50647B)
    fun pair(spec:WidgetSpec):Pair<Int,Int> {
        val set=pairs.getOrNull(spec.palette)
        val first=set?.first ?: spec.custom
        return (Color.BLACK or first) to (Color.BLACK or (set?.second ?: first))
    }
}

internal class Scheme(spec:WidgetSpec,systemDark:Boolean) {
    private val baseDark=spec.mode==Mode.DARK || spec.mode==Mode.AUTO && systemDark
    val bg=spec.background?.let {Color.BLACK or it} ?: when {
        !baseDark -> Color.WHITE
        spec.palette==2 -> 0xff0d1913.toInt()
        else -> 0xff191d23.toInt()
    }
    val dark=Color.luminance(bg)<0.185f
    val ink=if(dark)0xfff7fafb.toInt() else 0xff0b1013.toInt()
    val muted=mix(ink,bg,if(dark).29f else .39f)
    val divider=mix(bg,ink,.13f)
    val warning=if(dark)0xffffb07e.toInt() else 0xffb74418.toInt()
    val flame=0xffff8800.toInt()
    val first=adapt(Accents.pair(spec).first)
    val second=adapt(Accents.pair(spec).second)
    val action=label(first)
    val blueText=label(second)
    private fun adapt(color:Int):Int {
        val lum=Color.luminance(color)
        return when {
            dark && lum<.24f -> mix(color,Color.WHITE,.34f)
            dark && lum<.45f -> mix(color,Color.WHITE,.14f)
            !dark && lum>.7f -> mix(color,Color.BLACK,.14f)
            else -> color
        }
    }
    private fun label(color:Int):Int {
        var adjusted=color
        repeat(10) {
            val a=Color.luminance(bg)+.05f
            val b=Color.luminance(adjusted)+.05f
            if(max(a,b)/min(a,b)>3.6f)return adjusted
            adjusted=mix(adjusted,ink,.10f)
        }
        return adjusted
    }
    fun tile(level:Float):Int=if(level==0f)mix(bg,ink,.105f) else
        mix(mix(bg,second,.18f),if(dark)mix(second,Color.WHITE,.37f) else mix(second,0xff0027bb.toInt(),.31f),level)
}

/** Shared drawing primitives. Coordinates are in dp. Text is centred vertically on y. */
internal open class Plot(val ctx:Context,val c:Canvas,val w:Float,val h:Float,val s:Scheme) {
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    fun rect(x:Float,y:Float,width:Float,height:Float,color:Int,r:Float=0f){
        if(width<=0f || height<=0f)return
        paint.style=Paint.Style.FILL;paint.color=color
        c.drawRoundRect(x,y,x+width,y+height,r,r,paint)
    }
    fun text(str:String,x:Float,y:Float,space:Float,sz:Float,color:Int=s.ink,
             face:Typeface=Fonts.normal,align:Paint.Align=Paint.Align.LEFT,minSize:Float=9f) {
        if(space<2 || str.isBlank())return
        paint.style=Paint.Style.FILL;paint.color=color;paint.textAlign=align
        paint.typeface=face;paint.textSize=sz
        val width=paint.measureText(str)
        if(width>space)paint.textSize=(sz*(space-1.5f)/width).coerceIn(min(minSize,sz),sz)
        if(paint.measureText(str)>space && paint.textSize>minSize)
            paint.textSize=max(minSize,paint.textSize-1)
        val out=if(paint.measureText(str)>space+.3f) {
            val count=paint.breakText(str,true,(space-paint.measureText("…")).coerceAtLeast(0f),null)
            str.take(count)+"…"
        } else str
        c.drawText(out,x,y-(paint.descent()+paint.ascent())*.5f,paint)
    }
    fun right(str:String,x:Float,y:Float,space:Float,size:Float,color:Int=s.ink,face:Typeface=Fonts.normal)=
        text(str,x,y,space,size,color,face,Paint.Align.RIGHT)
    fun center(str:String,x:Float,y:Float,space:Float,size:Float,color:Int=s.ink,face:Typeface=Fonts.normal)=
        text(str,x,y,space,size,color,face,Paint.Align.CENTER)
    fun icon(id:Int,x:Float,y:Float,side:Float,color:Int?=null) {
        val glyph=ctx.getDrawable(id)?.mutate() ?: return
        if(color!=null)glyph.setTint(color)
        c.save();c.translate(x,y);c.scale(side/96f,side/96f)
        glyph.setBounds(0,0,96,96);glyph.draw(c);c.restore()
    }
    fun logo(x:Float,y:Float,side:Float) {
        rect(x,y,side,side,0xff0b423a.toInt(),side*.32f)
        icon(R.drawable.ic_mark,x-side*.064f,y-side*.064f,side*1.128f)
    }
    fun line(x:Float,y:Float,width:Float,level:Int?,color:Int,height:Float=6f) {
        rect(x,y,width,height,mix(s.bg,color,.15f),height/2)
        if(level!=null && level>0)rect(x,y,width*level/100f,height,color,height/2)
    }
    fun ring(cx:Float,cy:Float,diameter:Float,n:Int?,caption:String,color:Int=s.first) {
        val thick=diameter*.083f
        val radius=(diameter-thick)/2
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=thick
        paint.strokeCap=Paint.Cap.ROUND
        paint.color=mix(s.bg,color,if(s.dark).21f else .16f)
        c.drawCircle(cx,cy,radius,paint)
        if(n!=null && n>0) {
            c.save()
            c.rotate(-90f,cx,cy)
            paint.color=color
            val start=mix(color,Color.BLACK,.09f)
            paint.shader=SweepGradient(cx,cy,intArrayOf(start,color,mix(color,Color.WHITE,.27f),start,start),
                floatArrayOf(0f,.51f,.80f,.98f,1f))
            c.drawArc(cx-radius,cy-radius,cx+radius,cy+radius,0f,3.6f*n,false,paint)
            paint.shader=null
            c.restore()
        }
        val single=caption.isEmpty()
        center(n?.let {"$it%"} ?: "—",cx,cy-if(single)0f else diameter*.074f,diameter*.755f,
            diameter*.295f,s.ink,Fonts.digits(ctx,930))
        if(!single) {
            val label=if(diameter<70)caption.replace(" ","").removeSuffix("剩余") else caption
            center(label,cx,cy+diameter*.144f,diameter*.70f,(diameter*.125f).coerceIn(8f,15f),mix(s.ink,s.bg,.23f),Fonts.bold)
        }
    }
    fun bars(data:List<Pair<java.time.LocalDate,Long?>>,x:Float,y:Float,width:Float,height:Float,
             labels:Boolean=true,guides:Boolean=true,selected:Int?=null) {
        val count=data.size
        if(count==0 || height<=0 || width<=0)return
        val chartH=height-if(labels)21 else 0
        val unit=width/count
        val bar=unit*(if(guides && count<10).63f else .74f)
        if(guides) {
            paint.style=Paint.Style.STROKE;paint.strokeWidth=.65f
            paint.pathEffect=DashPathEffect(floatArrayOf(2.7f,2.7f),0f)
            paint.color=s.divider
            for(i in 0..4) c.drawLine(x,y+chartH*i/4f,x+width,y+chartH*i/4f,paint)
            paint.pathEffect=null
        }
        val max=data.mapNotNull {it.second}.maxOrNull()?.coerceAtLeast(1) ?: 1
        data.forEachIndexed { i,(d,n)->
            val a=x+unit*(i+.5f)
            val chosen=i==(selected ?: data.lastIndex)
            val accent=if(chosen)s.second else mix(s.bg,s.second,if(s.dark).58f else .47f)
            if(n!=null) {
                val len=if(n==0L)1.2f else max(2f,chartH*(n.toDouble()/max).toFloat())
                rect(a-bar/2,y+chartH-len,bar,len,accent,min(bar*.28f,6f))
            } else if(guides) rect(a-1.5f,y+chartH-3,3f,3f,s.divider,1.5f)
            if(labels && (count<=8 || i==data.lastIndex || (i%7==0 && i<count-4))) {
                val str=if(i==data.lastIndex)"今天" else d.dayOfMonth.toString()
                val xx=if(count>8)a.coerceIn(x+9,x+width-13) else a
                center(str,xx,y+chartH+13f,if(count>8)30f else unit,12f,if(chosen)s.blueText else s.muted,
                    if(chosen)Fonts.bold else Fonts.normal)
            }
        }
    }

    /** Monday-first calendar, one column per week. Blank = unavailable or future. */
    fun heat(b:Board,weeks:Int,x:Float,y:Float,width:Float,height:Float,labels:Boolean=true,selected:java.time.LocalDate?=null) {
        val start=b.stats.calendarStart(b.today,weeks)
        val left=if(labels)21f else 0f
        val top=if(labels)17f else 0f
        val dx=(width-left)/weeks
        val dy=(height-top)/7
        if(dx<1 || dy<1)return
        val gap=min(dx,dy)*.13f
        val radius=min(dx,dy)*.20f
        val peak=b.stats.days.asSequence().filter { (d,_)->d>=start && d<=b.today }
            .maxOfOrNull {it.value}?.coerceAtLeast(1L) ?: 1
        if(labels)for(i in listOf(0,2,6))center("一二三四五六日"[i].toString(),x+7f,y+top+dy*(i+.5f),15f,11.5f,s.muted,Fonts.medium)
        var month=-1
        for(j in 0 until weeks) {
            val monday=start.plusWeeks(j.toLong())
            val cx=x+left+j*dx+gap/2
            val m=minOf(monday.plusDays(3),b.today).monthValue
            if(labels && month!=m && (j==0 || j<weeks-1)){
                text("${m}月",cx,y+6f,32f,11.5f,s.muted,Fonts.medium)
            }
            month=m
            for(i in 0 until 7) {
                val date=monday.plusDays(i.toLong())
                val cy=y+top+i*dy+gap/2
                val v=b.stats.days[date]
                if(date>b.today || v==null) {
                    if(labels)rect(cx,cy,dx-gap,dy-gap,s.divider.alpha(.23f),radius)
                    continue
                }
                val color=s.tile(if(v==0L)0f else max(.03f,(v.toDouble()/peak).toFloat()))
                val focus=date==(selected ?: b.today) && labels
                if(focus) {
                    rect(cx,cy,dx-gap,dy-gap,s.blueText,radius)
                    rect(cx+1,cy+1,dx-gap-2,dy-gap-2,s.bg,radius*.8f)
                }
                val inset=if(focus)min(2f,dy/6) else 0f
                rect(cx+inset,cy+inset,dx-gap-inset*2,dy-gap-inset*2,color,radius*.82f)
            }
        }
    }
}

internal class Graphic(c:Context,private val scheme:Scheme,
                       private val render:Plot.()->Unit):View(c) {
    override fun onDraw(canvas:Canvas) {
        val scale=resources.displayMetrics.density
        canvas.save();canvas.scale(scale,scale)
        Plot(context,canvas,width/scale,height/scale,scheme).render()
        canvas.restore()
    }
}
