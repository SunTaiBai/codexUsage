package cn.usage.pocket

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

/** Shared native typography, list rows, system appearance and touch targets. */
abstract class Screen : Activity() {
    internal val ink get()=getColor(R.color.ink)
    internal val muted get()=getColor(R.color.muted)
    internal val accent get()=getColor(R.color.accent)
    internal val panel get()=getColor(R.color.panel)
    internal val tint get()=getColor(R.color.tint)
    internal val pageColor get()=getColor(R.color.page)
    internal val warning get()=getColor(R.color.warning)
    internal val dividerColor get()=getColor(R.color.divider)
    internal val blue get()=if(night)0xff69adff.toInt() else 0xff107df6.toInt()
    internal val orange get()=0xffff8e00.toInt()
    internal val purple get()=if(night)0xffb99aff.toInt() else 0xff6459e9.toInt()
    internal val Int.dp get()=(this*resources.displayMetrics.density).roundToInt()
    internal val screenDp get()=resources.configuration.screenWidthDp.coerceAtMost(600)
    internal val compactUi get()=screenDp<352 || resources.configuration.fontScale>1.18f
    internal fun View.pad(l:Int,t:Int=l,r:Int=l,b:Int=t)=setPadding(l.dp,t.dp,r.dp,b.dp)
    internal fun shape(bg:Int,r:Int)=GradientDrawable().apply {setColor(bg);cornerRadius=r.dp.toFloat()}
    internal fun column()=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
    internal fun horizontal()=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;orientation=LinearLayout.HORIZONTAL}
    internal fun LinearLayout.add(v:View,w:Int=-1,h:Int=-2,weight:Float=0f) {
        addView(v,LinearLayout.LayoutParams(if(w>0)w.dp else w,if(h>0)h.dp else h,weight))
    }
    internal fun LinearLayout.gap(h:Int)=add(Space(this@Screen),1,h)
    internal fun LinearLayout.space(w:Int)=add(Space(this@Screen),w,1)
    internal fun txt(s:String,sp:Int,color:Int=ink,bold:Boolean=false)=TextView(this).apply {
        text=s;textSize=sp.toFloat();setTextColor(color)
        typeface=if(bold)Fonts.bold else Fonts.normal
        setLineSpacing(1.dp.toFloat(),1f)
        includeFontPadding=false
    }
    internal fun TextView.oneLine()=apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END}
    internal fun icon(id:Int,color:Int=accent)=ImageView(this).apply {
        setImageResource(id);setColorFilter(color);scaleType=ImageView.ScaleType.FIT_CENTER
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    internal fun logo(radius:Int=9)=ImageView(this).apply {
        background=shape(0xff0b423a.toInt(),radius)
        setImageResource(R.drawable.ic_mark)
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    internal fun View.press(radius:Int=16,action:()->Unit) {
        isClickable=true;isFocusable=true
        foreground=RippleDrawable(ColorStateList.valueOf(0x2745B298),null,shape(Color.WHITE,radius))
        setOnClickListener {action()}
    }
    internal fun button(label:String,fill:Int,fg:Int=Color.WHITE,action:()->Unit)=txt(label,16,fg,true).apply {
        gravity=Gravity.CENTER;pad(12,13);minHeight=50.dp
        background=shape(fill,17);press(17,action)
    }
    internal fun primary(label:String,action:()->Unit)=button(label,accent,if(night)0xff082c25.toInt() else Color.WHITE,action)
    internal fun card()=column().apply {background=shape(panel,22);pad(16,2)}
    internal fun LinearLayout.divider(start:Int=35) {
        addView(View(this@Screen).apply {setBackgroundColor(dividerColor)},LinearLayout.LayoutParams(-1,1).apply{leftMargin=start.dp})
    }
    internal fun LinearLayout.item(id:Int,label:String,detail:String="",color:Int=accent,action:(()->Unit)?=null) {
        val row=horizontal().apply {
            pad(0,12);minimumHeight=52.dp
            if(id!=0){ add(icon(id,color),22,22);space(12) }
            add(txt(label,16,ink),0,-2,1f)
            if(detail.isNotEmpty()){
                space(5)
                add(txt(detail,if(action==null)17 else 15,if(action!=null)muted else ink,action==null).apply {
                    if(action==null && detail.any {it.isDigit()})typeface=Fonts.digits(this@Screen)
                    maxWidth=(screenDp*.43f).roundToInt().dp
                    gravity=Gravity.END
                },-2)
            }
            if(action!=null) {
                space(4);add(icon(R.drawable.ios_chevron_forward,muted),15,16)
                press(action=action)
            }
        }
        add(row)
    }
    internal fun LinearLayout.toggle(label:String,checked:Boolean,change:(Boolean)->Unit) {
        add(horizontal().apply {
            pad(0,8);minimumHeight=51.dp
            add(txt(label,16),0,-2,1f)
            val control=Graphic(this@Screen,Scheme(WidgetSpec(),night)) {
                val track=if(checked)0xff2bc56b.toInt() else mix(panel,muted,.32f)
                rect(0f,0f,w,h,track,h*.5f)
                val x=if(checked)w-h+2f else 2f
                rect(x,2.8f,h-4f,h-4f,0x1e000000,h*.5f)
                rect(x,2f,h-4f,h-4f,Color.WHITE,h*.5f)
            }
            add(control,49,29)
            accessibilityDelegate=object:View.AccessibilityDelegate(){
                override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    info.className=Switch::class.java.name
                    info.isCheckable=true;info.isChecked=checked
                }
            }
            contentDescription=label+if(checked)"，已开启" else "，已关闭"
            press { change(!checked) }
        })
    }
    internal fun LinearLayout.section(label:String) {
        gap(20);add(txt(label,18,ink,true).apply {pad(4,0)});gap(10)
    }
    internal fun LinearLayout.hint(body:String,color:Int=muted) {
        gap(8);add(txt(body,13,color).apply {pad(4,0);setLineSpacing(2.dp.toFloat(),1f)})
    }
    internal fun segmented(labels:List<String>,position:Int,pick:(Int)->Unit)=horizontal().apply {
        background=shape(mix(panel,muted,.14f),14);pad(3)
        labels.forEachIndexed {i,label->
            add(txt(label,14,if(i==position)ink else muted,i==position).apply {
                gravity=Gravity.CENTER;minimumHeight=37.dp;isSelected=i==position
                if(i==position){background=shape(panel,11);elevation=1.dp.toFloat()}
                press(11){if(i!=position)pick(i)}
            },0,-2,1f)
        }
    }
    internal fun choose(title:String,items:List<String>,selected:Int,onPick:(Int)->Unit) {
        AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(items.toTypedArray(),selected) {dlg,i->
            dlg.dismiss();onPick(i)
        }.setNegativeButton("取消",null).show()
    }
    internal fun info(title:String,body:String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("知道了",null).show()
    }
    internal fun sheet(title:String,body:LinearLayout.()->Unit) {
        val dialog=Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val content=column().apply {
            background=shape(panel,27);pad(20,15,20,28)
            add(horizontal().apply {
                add(txt(title,22,ink,true),0,-2,1f)
                add(icon(R.drawable.ios_close,muted).apply {
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    contentDescription="关闭";pad(10);background=shape(pageColor,22);press(22){dialog.dismiss()}
                },42,42)
            })
            gap(10);body()
        }
        dialog.setContentView(ScrollView(this).apply {
            isVerticalScrollBarEnabled=false
            addView(content,FrameLayout.LayoutParams(-1,-2))
        })
        dialog.window?.apply {
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(.28f)
        }
        dialog.show()
        dialog.window?.setLayout(screenDp.dp,-2)
    }
}
