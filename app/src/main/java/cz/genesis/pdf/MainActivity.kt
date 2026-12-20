package cz.genesis.pdf

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.*
import android.widget.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.*
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlin.math.*

class MainActivity : Activity() {
    private val purple=Color.rgb(125,82,220)
    private val dark=Color.rgb(22,20,30)
    private var doc:PDDocument?=null
    private var page=0
    private var mode="view"
    private var bmp:Bitmap?=null
    private var pw=1f
    private var ph=1f
    private var entries=listOf<Entry>()
    private var region:RectF?=null
    private var baseline=0f
    private var detected=false
    private var signature:List<List<PointF>>?=null
    private var signRatio=2.8f
    private var signSize=100
    private var offset=4f
    private var ink=Color.rgb(29,48,105)
    private var signDialog:AlertDialog?=null
    private lateinit var canvasView:PageView
    private lateinit var info:TextView
    private lateinit var panel:LinearLayout
    private lateinit var toolsBar:LinearLayout
    private val undo=mutableListOf<File>()
    private val redo=mutableListOf<File>()
    private data class Entry(val text:String,val x:Float,val y:Float,val w:Float,val h:Float,val size:Float)

    private fun dp(v:Int)=(v*resources.displayMetrics.density).roundToInt()
    private fun toast(t:String)=Toast.makeText(this,t,Toast.LENGTH_LONG).show()
    private fun button(t:String, action:()->Unit)=Button(this).apply{
        text=t;isAllCaps=false;textSize=14f;setTextColor(Color.WHITE)
        minHeight=dp(44);minimumHeight=dp(44);setPadding(dp(10),0,dp(10),0)
        background=GradientDrawable().apply{setColor(Color.rgb(53,45,73));cornerRadius=dp(10).toFloat()}
        setOnClickListener{action()}
    }
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun col()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun label(t:String)=TextView(this).apply{text=t;setTextColor(Color.WHITE);textSize=14f}
    private fun add(r:LinearLayout,t:String,action:()->Unit){r.addView(button(t,action),LinearLayout.LayoutParams(-2,dp(46)).apply{setMargins(dp(3),dp(3),dp(3),dp(3))})}
    private fun strip(parent:LinearLayout,r:LinearLayout){parent.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(r)})}
    override fun onCreate(state:Bundle?){
        super.onCreate(state);PDFBoxResourceLoader.init(applicationContext)
        window.statusBarColor=dark;window.navigationBarColor=dark
        val root=col().apply{setBackgroundColor(dark);setPadding(dp(8),dp(5),dp(8),dp(5))}
        val bar=row();bar.addView(label("Genesis PDF").apply{textSize=19f;setTypeface(null,Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
        add(bar,"Otevřít"){pick()};add(bar,"Uložit"){if(doc!=null)saveAs()};root.addView(bar)
        toolsBar=row();add(toolsBar,"Prohlížet"){selectMode("view")};add(toolsBar,"✎ Podpis"){selectMode("sign")};add(toolsBar,"T +"){selectMode("add")};add(toolsBar,"Upravit"){selectMode("edit")};add(toolsBar,"Guma"){selectMode("erase")};add(toolsBar,"↶"){history(undo,redo)};add(toolsBar,"↷"){history(redo,undo)};add(toolsBar,"Otočit"){rotateScreen()};strip(root,toolsBar)
        info=label("Otevřete PDF").apply{gravity=Gravity.CENTER;setPadding(dp(4),dp(6),dp(4),dp(6))};root.addView(info)
        canvasView=PageView();root.addView(canvasView,LinearLayout.LayoutParams(-1,0,1f))
        panel=col().apply{visibility=View.GONE;setPadding(dp(7),dp(5),dp(7),dp(5))};root.addView(panel)
        val nav=row();add(nav,"◀"){show(page-1)};nav.addView(label("Stránky").apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(0,-2,1f));add(nav,"▶"){show(page+1)};root.addView(nav)
        setContentView(root)
        if(android.os.Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener { v, insets -> val bars=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(dp(8)+bars.left,dp(5)+bars.top,dp(8)+bars.right,dp(5)+bars.bottom);insets }
    }
    private fun rotateScreen(){requestedOrientation=if(resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
    override fun onConfigurationChanged(c:Configuration){super.onConfigurationChanged(c);canvasView.invalidate();signDialog?.window?.setLayout((resources.displayMetrics.widthPixels*.95).toInt(),WindowManager.LayoutParams.WRAP_CONTENT)}
    private fun pick(){if(doc!=null && undo.isNotEmpty()){AlertDialog.Builder(this).setMessage("Otevřít jiný dokument? Neukládané změny mohou být ztraceny.").setNegativeButton("Zrušit",null).setPositiveButton("Otevřít"){_,_->openPicker()}.show()}else openPicker()}
    private fun openPicker(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="application/pdf";addCategory(Intent.CATEGORY_OPENABLE)},100)}
    private fun saveAs(){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="application/pdf";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"GenesisPDF-upraveno.pdf")},101)}
    override fun onActivityResult(req:Int,result:Int,data:Intent?){
        super.onActivityResult(req,result,data);if(result!=RESULT_OK)return
        val uri=data?.data?:return
        try{
            if(req==100){
                val file=File.createTempFile("source-",".pdf",cacheDir);contentResolver.openInputStream(uri)!!.use{i->file.outputStream().use{i.copyTo(it)}}
                val next=PDDocument.load(file);if(next.numberOfPages==0){next.close();error("Prázdný dokument")}
                doc?.close();doc=next;undo.forEach{it.delete()};redo.forEach{it.delete()};undo.clear();redo.clear();page=0;show(0)
            }else if(req==101){
                val pdf=doc?:return;val out=File(cacheDir,"export.pdf");pdf.save(out);contentResolver.openOutputStream(uri,"wt")!!.use{o->out.inputStream().use{it.copyTo(o)}};out.delete();toast("PDF uloženo")
            }
        }catch(e:Exception){toast("Chyba: "+e.localizedMessage)}
    }
    private fun snapshot():File{val f=File.createTempFile("state-",".pdf",cacheDir);doc!!.save(f);return f}
    private fun editTransaction(operation:()->Unit){
        val old=try{snapshot()}catch(e:Exception){toast("Nelze uložit stav");return}
        try{operation();undo.add(old);while(undo.size>8)undo.removeAt(0).delete();redo.forEach{it.delete()};redo.clear();show(page)}
        catch(e:Exception){doc?.close();doc=PDDocument.load(old);old.delete();show(page);toast(e.localizedMessage?:"Úprava selhala")}
    }
    private fun history(from:MutableList<File>,to:MutableList<File>){if(from.isEmpty()||doc==null)return;try{val current=snapshot();val prior=from.removeAt(from.lastIndex);val restored=PDDocument.load(prior);doc?.close();doc=restored;to.add(current);prior.delete();show(page.coerceAtMost(restored.numberOfPages-1))}catch(e:Exception){toast("Změnu nelze obnovit")}}
    private fun updateInfo(){info.text=if(doc==null)"Otevřete PDF" else "${page+1} / ${doc!!.numberOfPages}   •   "+when(mode){"sign"->"Klepněte na podpisovou linku";"add"->"Klepněte na místo pro text";"edit"->"Klepněte na původní text";"erase"->"Klepněte na text k odstranění";else->"Prohlížení · přiblížení dvěma prsty"}}
    private fun resetSelection(){region=null;signature=null;panel.removeAllViews();panel.visibility=View.GONE;canvasView.invalidate()}
    private fun selectMode(m:String){mode=m;resetSelection();updateInfo()}
    private fun show(index:Int){
        val pdf=doc?:return;if(index !in 0 until pdf.numberOfPages)return
        page=index;resetSelection();canvasView.resetZoom()
        try{
            val p=pdf.getPage(page);val crop=p.cropBox;val rotated=p.rotation%180!=0
            pw=if(rotated)crop.height else crop.width;ph=if(rotated)crop.width else crop.height
            val list=mutableListOf<Entry>()
            if(p.rotation%360==0){
                val stripper=object:PDFTextStripper(){
                    override fun writeString(text:String,positions:MutableList<TextPosition>){
                        if(text.isBlank()||positions.isEmpty())return
                        val f=positions.first();val l=positions.last()
                        list.add(Entry(text.trim(),f.xDirAdj,f.yDirAdj,(l.xDirAdj+l.widthDirAdj-f.xDirAdj).coerceAtLeast(1f),f.heightDir.coerceAtLeast(5f),f.fontSizeInPt))
                    }
                };stripper.startPage=index+1;stripper.endPage=index+1;stripper.getText(pdf)
            };entries=list
            val f=File(cacheDir,"preview.pdf");pdf.save(f)
            PdfRenderer(ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->r.openPage(index).use{p0->
                val scale=min(1800f/p0.width,2400f/p0.height).coerceAtMost(2.5f)
                val b=Bitmap.createBitmap(max(1,(p0.width*scale).toInt()),max(1,(p0.height*scale).toInt()),Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE);p0.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);bmp?.recycle();bmp=b
            }}
            updateInfo();canvasView.invalidate()
        }catch(e:Exception){toast("Zobrazení selhalo: "+e.localizedMessage)}
    }
    private fun pdfPoint(x:Float,y:Float):PointF{
        val p=doc!!.getPage(page);val b=p.cropBox
        return when((p.rotation%360+360)%360){90->PointF(b.lowerLeftX+y,b.lowerLeftY+x);180->PointF(b.upperRightX-x,b.lowerLeftY+y);270->PointF(b.upperRightX-y,b.upperRightY-x);else->PointF(b.lowerLeftX+x,b.upperRightY-y)}
    }
    private fun findLine(x:Float,y:Float):RectF?{
        val b=bmp?:return null;val sx=b.width/pw;val sy=b.height/ph;val cx=(x*sx).toInt();val cy=(y*sy).toInt()
        var best:RectF?=null;var bestScore=Float.NEGATIVE_INFINITY
        val radius=(22*sy).toInt().coerceAtLeast(5)
        for(yy in max(0,cy-radius)..min(b.height-1,cy+radius)){
            var left=-1;var last=-1;var count=0
            fun inspect(){
                if(left<0||last-left<40*sx)return
                val width=last-left+1
                if(count.toFloat()/width<.12f||cx<left-18*sx||cx>last+18*sx)return
                val score=width/sx*.2f-abs(yy-cy)/sy
                if(score>bestScore){bestScore=score;best=RectF(left/sx,yy/sy,last/sx,yy/sy)}
            }
            val gap=max(4,(7*sx).toInt())
            for(xx in 0 until b.width){
                val c=b.getPixel(xx,yy);val darkPixel=(Color.red(c)+Color.green(c)+Color.blue(c))/3<120
                if(darkPixel){if(last>=0&&xx-last>gap){inspect();left=-1;count=0};if(left<0)left=xx;last=xx;count++}
            };inspect()
        };return best
    }
    private fun chooseSign(x:Float,y:Float){
        val line=findLine(x,y);detected=line!=null
        val left=(line?.left?:x).coerceIn(0f,max(0f,pw-20f))
        baseline=(line?.top?:y).coerceIn(15f,ph)
        val right=(line?.right?:left+130f).coerceIn(left+min(20f,pw-left),pw)
        region=RectF(left,max(0f,baseline-45f),right,baseline);signature=null;showSelection()
    }
    private fun showSelection(){
        panel.removeAllViews();panel.visibility=View.VISIBLE;panel.addView(label(if(detected)"Rozpoznaná podpisová oblast" else "Přesuňte oblast na zvolené místo"))
        val r=row();add(r,"✎ Podepsat"){chooseOrDraw()};add(r,"Zrušit"){resetSelection()};panel.addView(r);canvasView.invalidate()
    }
    private fun chooseOrDraw(){
        val saved=try{loadSignature()}catch(_:Exception){null}
        if(saved==null){drawSignature();return}
        AlertDialog.Builder(this).setTitle("Vložit podpis").setItems(arrayOf("Nový podpis","Použít uložený podpis","Smazat uložený podpis")){_,i->when(i){0->drawSignature();1->setSignature(saved);2->{File(noBackupFilesDir,"signature.enc").delete();toast("Podpis odstraněn");drawSignature()}}}.show()
    }
    private fun drawSignature(){
        val layout=col();layout.setPadding(dp(12),dp(8),dp(12),dp(8))
        val pad=SignaturePad();layout.addView(pad,LinearLayout.LayoutParams(-1,dp(170)))
        val r=row();add(r,"Smazat"){pad.strokes.clear();pad.invalidate()};add(r,"Otočit"){rotateScreen()};layout.addView(r)
        val save=CheckBox(this).apply{text="Uložit podpis pouze v tomto telefonu";isChecked=false};layout.addView(save)
        val d=AlertDialog.Builder(this).setTitle("Vytvořit podpis").setView(layout).setNegativeButton("Zrušit",null).setPositiveButton("Potvrdit",null).create()
        signDialog=d;d.setOnDismissListener{signDialog=null;requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED}
        d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val points=pad.strokes.filter{it.size>=2}.map{it.toList()};if(points.isEmpty()){toast("Nejdříve nakreslete podpis");return@setOnClickListener}
            val norm=normalize(points);if(save.isChecked){try{saveSignature(norm)}catch(e:Exception){toast("Podpis nelze bezpečně uložit")}}
            setSignature(norm);d.dismiss()
        }
    }
    private fun normalize(strokes:List<List<PointF>>):List<List<PointF>>{
        val flat=strokes.flatten();val x=flat.minOf{it.x};val y=flat.minOf{it.y};val w=(flat.maxOf{it.x}-x).coerceAtLeast(.001f);val h=(flat.maxOf{it.y}-y).coerceAtLeast(.001f)
        // Preserve the physical aspect ratio by using the same scale on both axes.
        return strokes.map{line->line.map{PointF((it.x-x)/w,(it.y-y)/w)}}
    }
    private fun setSignature(s:List<List<PointF>>){signature=s;signRatio=(1f/s.flatten().maxOf{it.y}.coerceAtLeast(.02f)).coerceIn(.35f,25f);signSize=100;offset=4f;showAdjust()}
    private fun signRect():RectF{
        val r=region?:return RectF()
        val hmax=(baseline-offset).coerceAtLeast(0f)
        val fit=min(r.width()*.92f,min(54f,hmax)*signRatio)
        val w=min(fit*signSize/100f,min(pw-r.left,hmax*signRatio)).coerceAtLeast(0f)
        return RectF(r.left,baseline-offset-w/signRatio,r.left+w,baseline-offset)
    }
    private fun showAdjust(){
        panel.removeAllViews();panel.visibility=View.VISIBLE
        val r=row();add(r,"Vložit"){applySignature()};add(r,"Zrušit"){resetSelection()};add(r,"Černá"){ink=Color.BLACK;canvasView.invalidate()};add(r,"Modrá"){ink=Color.rgb(29,48,105);canvasView.invalidate()};panel.addView(r)
        fun seek(name:String,max:Int,progress:Int,callback:(Int)->Unit){val l=label(name);panel.addView(l);panel.addView(SeekBar(this).apply{this.max=max;this.progress=progress;setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,from:Boolean){callback(p);canvasView.invalidate()};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){} })})}
        seek("Velikost podpisu",160,80){signSize=it+20};seek("Odsazení od linky",14,offset.toInt()){offset=it.toFloat()};canvasView.invalidate()
    }
    private fun applySignature(){
        val s=signature?:return;val r=signRect();if(r.width()<1f){toast("Není dost prostoru");return}
        editTransaction{
            val pdf=doc!!;val p=pdf.getPage(page)
            PDPageContentStream(pdf,p,PDPageContentStream.AppendMode.APPEND,true,true).use{cs->
                cs.setStrokingColor(Color.red(ink),Color.green(ink),Color.blue(ink));cs.setLineWidth((r.width()/115f).coerceIn(.65f,1.8f));cs.setLineCapStyle(1);cs.setLineJoinStyle(1)
                for(stroke in s){val first=stroke.first();val a=pdfPoint(r.left+first.x*r.width(),r.top+first.y*r.width());cs.moveTo(a.x,a.y)
                    for(v in stroke.drop(1)){val pt=pdfPoint(r.left+v.x*r.width(),r.top+v.y*r.width());cs.lineTo(pt.x,pt.y)};cs.stroke()}
            }
        }
    }
    private fun textAt(x:Float,y:Float):Entry?=entries.filter{x>=it.x-8&&x<=it.x+it.w+8&&y>=it.y-it.h-8&&y<=it.y+8}.minByOrNull{abs(it.y-y)}
    private fun addText(x:Float,y:Float){
        val near=entries.filter{abs(it.y-y)<12}.minByOrNull{abs(it.y-y)}
        val targetY=near?.y?:y;val size=near?.size?.coerceIn(7f,30f)?:12f
        val input=EditText(this).apply{hint="Text";setSingleLine()}
        AlertDialog.Builder(this).setTitle("Přidat text").setView(input).setNegativeButton("Zrušit",null).setPositiveButton("Vložit"){_,_->
            val value=input.text.toString();if(value.isBlank())return@setPositiveButton
            editTransaction{
                val pdf=doc!!;val p=pdf.getPage(page);if(p.rotation%360!=0)error("Přidávání textu na otočené stránce zatím není podporované")
                val fontFile=File("/system/fonts/Roboto-Regular.ttf");val font=PDType0Font.load(pdf,fontFile)
                val pt=pdfPoint(x,targetY);PDPageContentStream(pdf,p,PDPageContentStream.AppendMode.APPEND,true,true).use{cs->
                    cs.beginText();cs.setFont(font,size);cs.setNonStrokingColor(0,0,0);cs.newLineAtOffset(pt.x,pt.y);cs.showText(value);cs.endText()
                }
            }
        }.show()
    }
    private fun decode(font:PDFont,str:COSString):String?=try{
        val input=ByteArrayInputStream(str.bytes);val result=StringBuilder();while(input.available()>0){val code=font.readCode(input);result.append(font.toUnicode(code)?:error("Neznámé kódování"))};result.toString()
    }catch(_:Exception){null}
    private fun replaceOriginal(entry:Entry,value:String){
        val pdf=doc!!;val p=pdf.getPage(page);val parser=PDFStreamParser(p);parser.parse();val tokens=parser.tokens.toMutableList()
        var font:PDFont?=null;val matches=mutableListOf<Triple<Int,COSString,PDFont>>()
        // Only direct, unambiguous single Tj runs: avoid unsafe guesses for complex text.
        for(i in tokens.indices){val op=tokens[i] as? Operator?:continue
            if(op.name=="Tf"&&i>=2){val n=tokens[i-2] as? COSName;font=if(n==null)null else p.resources.getFont(n)}
            if(op.name=="Tj"&&i>=1){val f=font?:continue;val str=tokens[i-1] as? COSString?:continue;if(decode(f,str)?.trim()==entry.text)matches.add(Triple(i,str,f))}
        }
        if(matches.size!=1)error("Tento text je složený nebo nejednoznačný. Bezpečná editace zatím není možná.")
        val (i,old,f)=matches.single();if(f.isVertical)error("Svislý text zatím není podporovaný")
        val advance=f.getStringWidth(decode(f,old)!!);val newBytes=if(value.isEmpty())byteArrayOf() else f.encode(value)
        val newAdvance=if(value.isEmpty())0f else f.getStringWidth(value)
        val arr=COSArray();if(newBytes.isNotEmpty())arr.add(COSString(newBytes));arr.add(COSFloat(newAdvance-advance));tokens[i-1]=arr;tokens[i]=Operator.getOperator("TJ")
        val stream=PDStream(pdf);stream.createOutputStream(COSName.FLATE_DECODE).use{ContentStreamWriter(it).writeTokens(tokens)};p.setContents(stream)
    }
    private fun editText(x:Float,y:Float,erase:Boolean){
        val entry=textAt(x,y)?:run{toast("Na tomto místě nebyl nalezen upravitelný text");return}
        if(erase){AlertDialog.Builder(this).setTitle("Odstranit text?").setMessage(entry.text).setNegativeButton("Zrušit",null).setPositiveButton("Odstranit"){_,_->editTransaction{replaceOriginal(entry,"")}}.show();return}
        val input=EditText(this).apply{setText(entry.text);setSelection(text.length);setSingleLine()}
        AlertDialog.Builder(this).setTitle("Upravit text").setView(input).setNegativeButton("Zrušit",null).setPositiveButton("Použít"){_,_->editTransaction{replaceOriginal(entry,input.text.toString())}}.show()
    }
    private fun key():SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey("genesis_signature",null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder("genesis_signature",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()
    }
    private fun saveSignature(s:List<List<PointF>>){
        val raw=ByteArrayOutputStream();DataOutputStream(raw).use{o->o.writeInt(s.size);for(line in s){o.writeInt(line.size);for(pt in line){o.writeFloat(pt.x);o.writeFloat(pt.y)}}}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key())
        File(noBackupFilesDir,"signature.enc").outputStream().use{o->o.write(cipher.iv);o.write(cipher.doFinal(raw.toByteArray()))}
    }
    private fun loadSignature():List<List<PointF>>?{
        val f=File(noBackupFilesDir,"signature.enc");if(!f.exists())return null;val b=f.readBytes();if(b.size<28)return null
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12)))
        return DataInputStream(ByteArrayInputStream(cipher.doFinal(b.copyOfRange(12,b.size)))).use{i->List(i.readInt()){List(i.readInt()){PointF(i.readFloat(),i.readFloat())}}}
    }
    private inner class SignaturePad:View(this@MainActivity){
        val strokes=mutableListOf<MutableList<PointF>>();private val paint=Paint(3).apply{color=Color.BLACK;strokeWidth=dp(3).toFloat();strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;style=Paint.Style.STROKE}
        private var unit=1f;override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){if(ow==0)unit=max(1,w).toFloat()}
        override fun onDraw(c:Canvas){c.drawColor(Color.WHITE);val factor=min(width/unit,height/(strokes.flatten().maxOfOrNull{it.y}?:1f).coerceAtLeast(1f)).coerceAtLeast(.1f);for(line in strokes){val path=Path();line.forEachIndexed{i,p->if(i==0)path.moveTo(p.x*factor,p.y*factor)else path.lineTo(p.x*factor,p.y*factor)};c.drawPath(path,paint)}}
        override fun onTouchEvent(e:MotionEvent):Boolean{
            val factor=min(width/unit,height/(strokes.flatten().maxOfOrNull{it.y}?:1f).coerceAtLeast(1f)).coerceAtLeast(.1f)
            when(e.actionMasked){MotionEvent.ACTION_DOWN->{strokes.add(mutableListOf(PointF(e.x/factor,e.y/factor)));requestedOrientation=if(resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE)ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT};MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->{strokes.lastOrNull()?.add(PointF(e.x/factor,e.y/factor));if(e.actionMasked==MotionEvent.ACTION_UP)requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED};MotionEvent.ACTION_CANCEL->requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED}
            invalidate();return true
        }
    }
    private inner class PageView:View(this@MainActivity){
        private val paint=Paint(3);private var zoom=1f;private var panX=0f;private var panY=0f;private var downX=0f;private var downY=0f;private var lastX=0f;private var lastY=0f;private var moved=false;private var dragging=false;private var pinched=false
        private val bounds=RectF()
        private val scaler=ScaleGestureDetector(this@MainActivity,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(d:ScaleGestureDetector):Boolean{zoom=(zoom*d.scaleFactor).coerceIn(1f,5f);if(zoom==1f){panX=0f;panY=0f};pinched=true;invalidate();return true}})
        fun resetZoom(){zoom=1f;panX=0f;panY=0f}
        private fun geometry(){val fit=min(width/pw,height/ph);val w=pw*fit*zoom;val h=ph*fit*zoom;bounds.set((width-w)/2+panX,(height-h)/2+panY,(width+w)/2+panX,(height+h)/2+panY)}
        private fun point(x:Float,y:Float)=PointF((x-bounds.left)/bounds.width()*pw,(y-bounds.top)/bounds.height()*ph)
        override fun onDraw(c:Canvas){
            val b=bmp?:return;geometry();paint.style=Paint.Style.FILL;paint.color=Color.WHITE;c.drawBitmap(b,null,bounds,paint)
            val r=region?:return;c.save();c.clipRect(bounds);c.translate(bounds.left,bounds.top);c.scale(bounds.width()/pw,bounds.height()/ph)
            val s=signature;val box=if(s==null)r else signRect()
            paint.color=Color.argb(45,125,82,220);paint.style=Paint.Style.FILL;c.drawRect(box,paint);paint.color=purple;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.1f;c.drawRect(box,paint)
            if(s==null){val w=min(64f,r.width());val bh=min(20f,r.height());val button=RectF(r.centerX()-w/2,r.centerY()-bh/2,r.centerX()+w/2,r.centerY()+bh/2);paint.style=Paint.Style.FILL;c.drawRoundRect(button,4f,4f,paint);paint.color=Color.WHITE;paint.textSize=min(9f,w/8);paint.textAlign=Paint.Align.CENTER;c.drawText("✎ Podepsat",button.centerX(),button.centerY()+paint.textSize*.35f,paint)}
            else{paint.color=ink;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.3f;paint.strokeCap=Paint.Cap.ROUND;for(stroke in s){val path=Path();stroke.forEachIndexed{i,p->val x=box.left+p.x*box.width();val y=box.top+p.y*box.width();if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};c.drawPath(path,paint)}}
            c.restore()
        }
        override fun onTouchEvent(e:MotionEvent):Boolean{
            if(bmp==null)return true;scaler.onTouchEvent(e);geometry();val p=point(e.x,e.y)
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{downX=e.x;downY=e.y;lastX=e.x;lastY=e.y;moved=false;pinched=false;dragging=mode=="sign"&&signature==null&&region?.contains(p.x,p.y)==true}
                MotionEvent.ACTION_POINTER_DOWN->{pinched=true;dragging=false}
                MotionEvent.ACTION_MOVE->{if(!scaler.isInProgress&&!pinched){if(hypot(e.x-downX,e.y-downY)>dp(6))moved=true;if(moved){if(dragging){val r=region!!;val dx=(e.x-lastX)/bounds.width()*pw;val dy=(e.y-lastY)/bounds.height()*ph;r.offset(dx.coerceIn(-r.left,pw-r.right),dy.coerceIn(-r.top,ph-r.bottom));this@MainActivity.baseline=r.bottom;detected=false}else if(zoom>1){panX+=e.x-lastX;panY+=e.y-lastY};invalidate()}};lastX=e.x;lastY=e.y}
                MotionEvent.ACTION_UP->{if(pinched)return true;if(moved&&dragging){val r=region!!;val line=findLine(r.centerX(),r.bottom);if(line!=null&&abs(line.top-r.bottom)<12){r.offset(0f,line.top-r.bottom);this@MainActivity.baseline=r.bottom;detected=true};showSelection()}else if(!moved&&bounds.contains(e.x,e.y)){when(mode){"sign"->{if(region?.contains(p.x,p.y)==true&&signature==null)chooseOrDraw() else if(signature==null)chooseSign(p.x,p.y)};"add"->addText(p.x,p.y);"edit"->editText(p.x,p.y,false);"erase"->editText(p.x,p.y,true)}}}
            };return true
        }
    }
    override fun onDestroy(){doc?.close();bmp?.recycle();undo.forEach{it.delete()};redo.forEach{it.delete()};super.onDestroy()}
}
