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
    private val purple=Color.rgb(149,112,250)
    private val accent=Color.rgb(109,79,224)
    private val surface=Color.rgb(29,27,42)
    private val subtle=Color.rgb(161,157,181)
    private val textFg=Color.rgb(241,238,250)
    private val dark=Color.rgb(17,16,25)
    private var doc:PDDocument?=null
    private var originalFile:File?=null
    private var sourcePreview=true
    private var readOnly=false
    private var annotationOnly=false
    private var annotationFile:File?=null
    private var accessPassword=""
    private var pendingUnlock:File?=null
    private var pendingExport:File?=null
    private var pendingExportName:String?=null
    private var pageError:String?=null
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
    private var signDialog:android.app.Dialog?=null
    private var signFooter:LinearLayout?=null
    private var signSave:CheckBox?=null
    private var signActions:LinearLayout?=null
    private var signHint:TextView?=null
    private var textSelection:RectF?=null
    private var draft:TextDraft?=null
    private var snapEnabled=true
    private var draftSizeLabel:TextView?=null
    private var draftSizeSeek:SeekBar?=null
    private var draftStatus:TextView?=null
    private var docName="Žádný dokument"
    private lateinit var documentTitle:TextView
    private lateinit var pageCount:TextView
    private lateinit var navigation:LinearLayout
    private lateinit var empty:LinearLayout
    private val toolTiles=mutableMapOf<String,LinearLayout>()
    private lateinit var canvasView:PageView
    private lateinit var info:TextView
    private lateinit var panel:LinearLayout
    private lateinit var toolsBar:LinearLayout
    private val undo=mutableListOf<File>()
    private val redo=mutableListOf<File>()
    private data class GlyphRef(val operator:Int,val piece:Int,val start:Int,val end:Int,val bytes:ByteArray,val advance:Float,val font:PDFont,val size:Float,val charSpacing:Float,val wordSpacing:Float,val color:Int)
    private data class Entry(val text:String,val x:Float,val y:Float,val w:Float,val h:Float,val size:Float,val fontName:String,val glyphs:List<GlyphRef> = emptyList(),val mapped:Boolean=false)
    private data class TextDraft(var rawX:Float,var rawY:Float,var x:Float,var y:Float,var size:Float=12f,var text:String="",var fontName:String="Roboto",var autoSize:Boolean=true,var snapX:Boolean=false,var snapY:Boolean=false,var lineY:Float?=null)

    private fun dp(v:Int)=(v*resources.displayMetrics.density).roundToInt()
    private fun toast(t:String)=Toast.makeText(this,t,Toast.LENGTH_LONG).show()
    private fun shape(color:Int,radius:Int=12,stroke:Int=0)=GradientDrawable().apply{
        setColor(color);cornerRadius=dp(radius).toFloat();if(stroke!=0)setStroke(dp(1),stroke)
    }
    private fun button(t:String, action:()->Unit)=Button(this).apply{
        text=t;isAllCaps=false;textSize=14f;setTextColor(textFg);setTypeface(null,Typeface.BOLD)
        minHeight=dp(44);minimumHeight=dp(44);minimumWidth=0;minWidth=0;setPadding(dp(13),0,dp(13),0)
        background=shape(surface,13);setOnClickListener{action()}
    }
    private fun primary(t:String, action:()->Unit)=button(t,action).apply{background=shape(accent,13);setTextColor(Color.WHITE)}
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun col()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun label(t:String)=TextView(this).apply{text=t;setTextColor(textFg);textSize=14f}
    private fun small(t:String)=label(t).apply{textSize=12f;setTextColor(subtle)}
    private fun add(r:LinearLayout,t:String,action:()->Unit){r.addView(button(t,action),LinearLayout.LayoutParams(-2,dp(44)).apply{setMargins(dp(3),dp(3),dp(3),dp(3))})}
    private fun weighted(r:LinearLayout,v:View){r.addView(v,LinearLayout.LayoutParams(0,dp(46),1f).apply{setMargins(dp(3),dp(4),dp(3),dp(2))})}
    private fun iconAction(name:String,description:String,action:()->Unit)=IconView(name).apply{
        contentDescription=description;tooltipText=description;isClickable=true;isFocusable=true;background=shape(surface,12);setOnClickListener{action()}
    }
    private fun putIcon(r:LinearLayout,name:String,description:String,action:()->Unit){r.addView(iconAction(name,description,action),LinearLayout.LayoutParams(dp(42),dp(42)).apply{setMargins(dp(3),0,dp(3),0)})}
    private fun tool(id:String,name:String,caption:String):LinearLayout{
        val tile=col().apply{
            gravity=Gravity.CENTER;setPadding(0,dp(5),0,dp(4));contentDescription=caption;isClickable=true;isFocusable=true
            addView(IconView(name),LinearLayout.LayoutParams(dp(25),dp(25)))
            addView(label(caption).apply{textSize=11f;gravity=Gravity.CENTER;setPadding(0,dp(3),0,0)})
            setOnClickListener{selectMode(id)}
        }
        toolTiles[id]=tile;return tile
    }
    private fun refreshTools(){
        toolTiles.forEach{(id,t)->
            val selected=id==mode
            t.background=if(selected)shape(Color.rgb(48,38,77),13) else null
            (t.getChildAt(0) as IconView).tint=if(selected)purple else subtle
            (t.getChildAt(1) as TextView).setTextColor(if(selected)textFg else subtle)
        }
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state);PDFBoxResourceLoader.init(applicationContext)
        snapEnabled=getPreferences(MODE_PRIVATE).getBoolean("text_smart_snap",true)
        window.statusBarColor=dark;window.navigationBarColor=dark
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val root=col().apply{setBackgroundColor(dark);setPadding(dp(12),dp(5),dp(12),dp(5))}
        val bar=row().apply{setPadding(0,dp(5),0,dp(9))}
        val brand=col()
        brand.addView(label("Genesis PDF").apply{textSize=19f;setTypeface(null,Typeface.BOLD)})
        documentTitle=small(docName).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        brand.addView(documentTitle);bar.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        putIcon(bar,"folder","Otevřít PDF"){pick()}
        putIcon(bar,"save","Uložit PDF"){if(doc!=null)saveAs() else toast("Nejdříve otevřete PDF")}
        putIcon(bar,"share","Sdílet PDF"){sharePdf()}
        putIcon(bar,"more","Další možnosti"){vMenu(bar.getChildAt(bar.childCount-1))}
        root.addView(bar)
        toolsBar=row().apply{background=shape(surface,17);setPadding(dp(5),dp(5),dp(5),dp(5))}
        listOf(Triple("view","hand","Číst"),Triple("sign","pen","Podpis"),Triple("add","text","Přidat"),Triple("edit","edit","Upravit"),Triple("erase","erase","Guma")).forEach{(id,n,t)->
            toolsBar.addView(tool(id,n,t),LinearLayout.LayoutParams(0,dp(57),1f).apply{setMargins(dp(2),0,dp(2),0)})
        }
        root.addView(toolsBar);refreshTools()
        info=small("Otevřete PDF").apply{gravity=Gravity.CENTER;setPadding(dp(4),dp(9),dp(4),dp(8))};root.addView(info)
        val stage=FrameLayout(this).apply{setBackgroundColor(Color.rgb(32,31,43));clipToOutline=true;background=shape(Color.rgb(32,31,43),14)}
        canvasView=PageView();stage.addView(canvasView,FrameLayout.LayoutParams(-1,-1))
        empty=col().apply{gravity=Gravity.CENTER;setPadding(dp(24),dp(20),dp(24),dp(20))
            addView(IconView("file").apply{tint=purple},LinearLayout.LayoutParams(dp(62),dp(62)))
            addView(label("Váš dokument").apply{textSize=22f;setTypeface(null,Typeface.BOLD);gravity=Gravity.CENTER;setPadding(0,dp(14),0,dp(4))})
            addView(small("Otevřete PDF a začněte upravovat.").apply{gravity=Gravity.CENTER;setPadding(0,0,0,dp(16))})
            addView(primary("Otevřít PDF"){pick()},LinearLayout.LayoutParams(dp(180),dp(48)))
        }
        stage.addView(empty,FrameLayout.LayoutParams(-1,-1));root.addView(stage,LinearLayout.LayoutParams(-1,0,1f))
        panel=col().apply{visibility=View.GONE;setPadding(dp(12),dp(12),dp(12),dp(10));background=shape(surface,18)}
        root.addView(panel,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        navigation=row().apply{gravity=Gravity.CENTER;setPadding(0,dp(7),0,0)}
        putIcon(navigation,"undo","Vrátit změnu"){history(undo,redo)}
        putIcon(navigation,"redo","Opakovat změnu"){history(redo,undo)}
        navigation.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
        putIcon(navigation,"left","Předchozí stránka"){show(page-1)}
        pageCount=small("—").apply{gravity=Gravity.CENTER;setPadding(dp(8),0,dp(8),0)}
        navigation.addView(pageCount)
        putIcon(navigation,"right","Další stránka"){show(page+1)}
        root.addView(navigation)
        setContentView(root)
        if(android.os.Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener { v, insets ->
            val bars=insets.getInsets(WindowInsets.Type.systemBars());val ime=insets.getInsets(WindowInsets.Type.ime())
            val typingDraft=ime.bottom>bars.bottom&&draft!=null
            bar.visibility=if(typingDraft)View.GONE else View.VISIBLE
            toolsBar.visibility=if(typingDraft)View.GONE else View.VISIBLE
            info.visibility=if(typingDraft)View.GONE else View.VISIBLE
            v.setPadding(dp(12)+bars.left,dp(5)+bars.top,dp(12)+bars.right,dp(5)+max(bars.bottom,ime.bottom));insets
        }
        state?.getString("pendingExportPath")?.let{path->
            val f=File(path)
            if(f.parentFile==cacheDir&&f.name.startsWith("save-stage-")&&f.isFile){
                pendingExport=f;pendingExportName=state.getString("pendingExportName")
            }
        }
        if(state==null)receivePdf(intent)
    }
    override fun onSaveInstanceState(out:Bundle){
        super.onSaveInstanceState(out)
        pendingExport?.let{out.putString("pendingExportPath",it.absolutePath);out.putString("pendingExportName",pendingExportName)}
    }
    override fun onNewIntent(incoming:Intent){
        super.onNewIntent(incoming);setIntent(incoming);receivePdf(incoming)
    }
    private fun receivePdf(incoming:Intent){
        val uri=when(incoming.action){
            Intent.ACTION_VIEW->incoming.data
            Intent.ACTION_SEND->{
                @Suppress("DEPRECATION")
                (incoming.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: incoming.clipData?.getItemAt(0)?.uri)
            }
            else->null
        }?:return
        if(doc!=null&&(undo.isNotEmpty()||panel.visibility==View.VISIBLE)){
            AlertDialog.Builder(this).setMessage("Otevřít jiný dokument? Neukládané změny mohou být ztraceny.")
                .setNegativeButton("Zrušit",null).setPositiveButton("Otevřít"){_,_->openPdf(uri)}.show()
        }else openPdf(uri)
    }
    private fun vMenu(anchor:View){
        PopupMenu(this,anchor).apply{
            menu.add("Přizpůsobit stránce");menu.add("Otočit obrazovku");menu.add("Otevřít PDF");menu.add("Uložit jako");menu.add("Sdílet PDF");if(doc?.isEncrypted==true&&readOnly)menu.add("Odemknout pro úpravy")
            setOnMenuItemClickListener{item->when(item.title.toString()){
                "Přizpůsobit stránce"->{canvasView.resetZoom();canvasView.invalidate()}
                "Otočit obrazovku"->rotateScreen()
                "Otevřít PDF"->pick()
                "Uložit jako"->saveAs()
                "Sdílet PDF"->sharePdf()
                "Odemknout pro úpravy"->unlockForEditing()
            };true};show()
        }
    }
    private inner class IconView(private val name:String):View(this@MainActivity){
        var tint:Int=textFg;set(v){field=v;invalidate()}
        private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=1.65f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        override fun onDraw(c:Canvas){
            val side=min(width,height)*.58f;c.save();c.translate((width-side)/2,(height-side)/2);c.scale(side/24,side/24)
            pen.color=tint;pen.style=Paint.Style.STROKE
            fun path(vararg xy:Float){val p=Path();p.moveTo(xy[0],xy[1]);for(i in 2 until xy.size step 2)p.lineTo(xy[i],xy[i+1]);c.drawPath(p,pen)}
            fun box(l:Float,t:Float,r:Float,b:Float){c.drawRoundRect(l,t,r,b,2f,2f,pen)}
            when(name){
                "folder"->{path(2f,20f,2f,5f,9f,5f,12f,8f,22f,8f,22f,20f,2f,20f)}
                "save"->{path(4f,3f,17f,3f,21f,7f,21f,21f,3f,21f,3f,3f,4f,3f);box(7f,13f,17f,21f);path(7f,3f,7f,8f,16f,8f,16f,3f)}
                "share"->{path(7f,11f,17f,5f);path(7f,13f,17f,19f);c.drawCircle(5f,12f,3f,pen);c.drawCircle(19f,4f,3f,pen);c.drawCircle(19f,20f,3f,pen)}
                "more"->{pen.style=Paint.Style.FILL;for(y in listOf(5f,12f,19f))c.drawCircle(12f,y,1.5f,pen)}
                "file"->{path(5f,2f,14f,2f,20f,8f,20f,22f,5f,22f,5f,2f);path(14f,2f,14f,8f,20f,8f);path(8f,13f,17f,13f);path(8f,17f,17f,17f)}
                "hand"->{path(8f,12f,8f,5f,10f,3f,12f,5f,12f,11f,14f,7f,16f,9f,16f,12f,18f,9f,20f,11f,20f,17f,16f,22f,9f,22f,3f,14f,5f,12f,8f,16f)}
                "pen"->{path(3f,20f,6f,12f,17f,2f,22f,7f,11f,18f,3f,20f);path(14f,5f,19f,10f);path(4f,23f,21f,23f)}
                "text"->{path(2f,5f,15f,5f);path(8.5f,5f,8.5f,20f);path(5f,20f,12f,20f);path(18f,9f,18f,17f);path(14f,13f,22f,13f)}
                "edit"->{path(13f,4f,3f,4f,3f,21f,20f,21f,20f,12f);path(7f,16f,8f,11f,18f,1f,22f,5f,12f,15f,7f,16f)}
                "erase"->{path(3f,11f,13f,2f,22f,11f,12f,21f,7f,21f,2f,16f,3f,11f);path(7f,7f,16f,16f);path(12f,21f,22f,21f)}
                "undo","redo"->{if(name=="redo"){c.translate(24f,0f);c.scale(-1f,1f)};path(8f,4f,2f,10f,8f,16f);val p=Path();p.moveTo(2f,10f);p.lineTo(15f,10f);p.cubicTo(23f,10f,23f,20f,15f,20f);c.drawPath(p,pen)}
                "left"->path(15f,5f,8f,12f,15f,19f)
                "right"->path(9f,5f,16f,12f,9f,19f)
            }
            c.restore()
        }
    }
    private fun rotateScreen(){requestedOrientation=if(resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
    override fun onConfigurationChanged(c:Configuration){
        super.onConfigurationChanged(c);canvasView.invalidate()
        canvasView.post{resizeSignatureDialog()}
    }
    private fun resizeSignatureDialog(){
        val d=signDialog?:return
        val landscape=resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE
        var availableWidth=resources.displayMetrics.widthPixels
        var availableHeight=resources.displayMetrics.heightPixels
        if(android.os.Build.VERSION.SDK_INT>=30){
            val metrics=windowManager.currentWindowMetrics
            val bars=metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            availableWidth=metrics.bounds.width()-bars.left-bars.right
            availableHeight=metrics.bounds.height()-bars.top-bars.bottom
        }
        val footer=signFooter?:return;val save=signSave?:return;val actions=signActions?:return
        footer.orientation=if(landscape)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        footer.gravity=Gravity.CENTER_VERTICAL
        save.layoutParams=if(landscape)LinearLayout.LayoutParams(0,dp(52),1.25f) else LinearLayout.LayoutParams(-1,dp(46))
        actions.layoutParams=if(landscape)LinearLayout.LayoutParams(0,dp(56),1f) else LinearLayout.LayoutParams(-1,dp(56))
        signHint?.visibility=if(landscape)View.GONE else View.VISIBLE
        val w=if(landscape)(availableWidth-dp(18)).coerceAtLeast(dp(240)) else (availableWidth-dp(24)).coerceAtLeast(dp(240))
        val h=if(landscape)(availableHeight-dp(16)).coerceAtLeast(dp(180)) else min(dp(440),availableHeight-dp(24)).coerceAtLeast(dp(240))
        d.window?.setLayout(w,h)
        footer.requestLayout()
    }
    private fun pick(){if(doc!=null && (undo.isNotEmpty()||panel.visibility==View.VISIBLE)){AlertDialog.Builder(this).setMessage("Otevřít jiný dokument? Neukládané změny mohou být ztraceny.").setNegativeButton("Zrušit",null).setPositiveButton("Otevřít"){_,_->openPicker()}.show()}else openPicker()}
    private fun openPicker(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="application/pdf";addCategory(Intent.CATEGORY_OPENABLE)},100)}
    private fun exportName():String {
        val safe=docName.substringAfterLast('/').substringAfterLast('\\').filter{it.code>=32&&it!=':'}.take(120).trim()
        val stem=if(safe.endsWith(".pdf",ignoreCase=true))safe.dropLast(4) else safe
        return (stem.ifBlank{"Dokument"})+(if(readOnly&&!annotationOnly) ".pdf" else "-upraveno.pdf")
    }
    private fun finishPendingEdit():Boolean {
        if(panel.visibility!=View.VISIBLE)return true
        toast("Nejdříve potvrďte nebo zrušte aktuální úpravu")
        return false
    }
    private fun saveAs(){
        if(doc==null){toast("Nejdříve otevřete PDF");return}
        if(pendingExport!=null){toast("Dokončete aktuální ukládání");return}
        if(panel.visibility==View.VISIBLE){
            AlertDialog.Builder(this).setTitle("Rozpracovaná úprava")
                .setMessage("Podpis nebo text ještě není potvrzený. Můžete se vrátit k úpravě, nebo uložit PDF pouze s potvrzenými změnami.")
                .setNegativeButton("Zpět k úpravě",null)
                .setPositiveButton("Uložit potvrzené"){_,_->showSaveDialog()}.show()
        }else showSaveDialog()
    }
    private fun showSaveDialog(){
        val nameInput=EditText(this).apply{
            setSingleLine(true);setText(exportName());setSelection(text.length);hint="Název souboru"
            inputType=android.text.InputType.TYPE_CLASS_TEXT
        }
        val fields=col().apply{
            setPadding(dp(20),dp(10),dp(20),dp(4));addView(nameInput,LinearLayout.LayoutParams(-1,-2))
            addView(small("Výchozí složka: Stažené soubory / GenesisPDF").apply{setPadding(0,dp(9),0,0)})
        }
        val d=AlertDialog.Builder(this).setTitle("Uložit PDF jako").setView(fields)
            .setNegativeButton("Zrušit",null).setNeutralButton("Vybrat složku",null)
            .setPositiveButton("Uložit",null).create()
        fun beginSave(direct:Boolean){
            val name=nameInput.text.toString().trim().map{ch->if(ch.code<32||ch in listOf('\\','/',':','*','?','"','<','>','|'))'_' else ch}.joinToString("").take(115)
            if(name.isBlank()||name=="."||name==".."||name.equals(".pdf",true)){nameInput.error="Zadejte název PDF";return}
            val finalName=if(name.endsWith(".pdf",true))name else "$name.pdf"
            val stage=try{stageExport()}catch(e:Exception){showSaveError(e);return}
            pendingExport=stage;pendingExportName=finalName;d.dismiss()
            if(direct&&android.os.Build.VERSION.SDK_INT>=29)saveToDownloads() else launchSavePicker()
        }
        d.show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{beginSave(true)}
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{beginSave(false)}
    }
    private fun stageExport():File{
        val pdf=doc?:error("Nejdříve otevřete PDF")
        val f=File.createTempFile("save-stage-",".pdf",cacheDir)
        try{
            if(readOnly||sourcePreview){
                val source=annotationFile?:originalFile?:error("Původní PDF není dostupné")
                source.copyTo(f,overwrite=true)
                if(f.length()!=source.length())error("Kopie není úplná")
            }else{
                pdf.save(f)
                PDDocument.load(f).use{check->if(check.numberOfPages!=pdf.numberOfPages)error("Nesouhlasí počet stran")}
            }
            if(f.length()<5)error("Výsledné PDF je prázdné")
            val header=ByteArray(min(1024L,f.length()).toInt())
            f.inputStream().use{it.read(header)}
            if(!String(header,Charsets.ISO_8859_1).contains("%PDF-"))error("Výsledný soubor není PDF")
            return f
        }catch(e:Exception){f.delete();throw e}
    }
    private fun launchSavePicker(){
        val name=pendingExportName?:return
        try{
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                type="application/pdf";addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                putExtra(Intent.EXTRA_TITLE,name)
            },101)
        }catch(e:Exception){clearPendingExport();showSaveError(e)}
    }
    private fun writeExport(uri:Uri,stage:File){
        val output=try{contentResolver.openOutputStream(uri,"wt")}
            catch(e:Exception){contentResolver.openOutputStream(uri,"w")}
            ?:error("Úložiště neumožňuje zápis")
        val expected=stage.length()
        val written=output.use{o->val n=stage.inputStream().use{i->i.copyTo(o)};o.flush();n}
        if(written!=expected)error("Zápis není úplný")
    }
    private fun saveToDownloads(){
        val stage=pendingExport?:return
        val name=pendingExportName?:return
        if(android.os.Build.VERSION.SDK_INT<29){launchSavePicker();return}
        var uri:Uri?=null
        try{
            val values=android.content.ContentValues().apply{
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"application/pdf")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS+"/GenesisPDF")
                put(android.provider.MediaStore.MediaColumns.IS_PENDING,1)
            }
            val dest=contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)
                ?:error("Nelze vytvořit soubor ve Stažených")
            uri=dest
            writeExport(dest,stage)
            val publish=android.content.ContentValues().apply{put(android.provider.MediaStore.MediaColumns.IS_PENDING,0)}
            if(contentResolver.update(dest,publish,null,null)<=0)error("Nelze dokončit uložení")
            clearPendingExport();confirmSaved(dest,name,true)
        }catch(e:Exception){
            uri?.let{try{contentResolver.delete(it,null,null)}catch(_:Exception){}}
            // Keep the staged PDF so the user can choose another provider if Downloads failed.
            AlertDialog.Builder(this).setTitle("Uložení do Stažených selhalo")
                .setMessage(e.localizedMessage?:"Neznámá chyba")
                .setNegativeButton("Zrušit"){_,_->clearPendingExport()}
                .setPositiveButton("Vybrat složku"){_,_->launchSavePicker()}
                .setOnCancelListener{clearPendingExport()}.show()
        }
    }
    private fun clearPendingExport(){pendingExport?.delete();pendingExport=null;pendingExportName=null}
    private fun showSaveError(e:Exception){
        AlertDialog.Builder(this).setTitle("PDF se nepodařilo uložit")
            .setMessage(e.localizedMessage?:"Neznámá chyba").setPositiveButton("OK",null).show()
    }
    private fun confirmSaved(uri:Uri,fallbackName:String,downloads:Boolean){
        val actual=try{contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:fallbackName}catch(_:Exception){fallbackName}
        val location=if(downloads)"Stažené soubory / GenesisPDF" else "Vybrané umístění"
        AlertDialog.Builder(this).setTitle("PDF uloženo").setMessage("$actual\n$location")
            .setNegativeButton("Hotovo",null)
            .setPositiveButton("Otevřít"){_,_->
                try{startActivity(Intent(Intent.ACTION_VIEW).apply{setDataAndType(uri,"application/pdf");addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)})}
                catch(_:Exception){toast("PDF najdete ve zvoleném umístění")}
            }.show()
    }
    private fun sharePdf(){
        val pdf=doc?:run{toast("Nejdříve otevřete PDF");return}
        if(!finishPendingEdit())return
        try{
            val root=File(cacheDir,"shared-pdf")
            if(!root.isDirectory&&!root.mkdirs())error("Nelze připravit dokument")
            // Keep recent shared copies available to receiving apps; prune only old copies.
            val expiry=System.currentTimeMillis()-7L*24L*60L*60L*1000L
            root.listFiles()?.filter{it.isDirectory&&it.lastModified()<expiry}?.forEach{it.deleteRecursively()}
            val dir=File(root,java.util.UUID.randomUUID().toString());if(!dir.mkdir())error("Nelze připravit dokument")
            val file=File(dir,exportName())
            try{
                if(readOnly) (annotationFile?:originalFile!!).copyTo(file,overwrite=true) else pdf.save(file)
                val uri=androidx.core.content.FileProvider.getUriForFile(this,packageName+".share",file)
                val send=Intent(Intent.ACTION_SEND).apply{
                    type="application/pdf"
                    putExtra(Intent.EXTRA_STREAM,uri)
                    clipData=android.content.ClipData.newUri(contentResolver,"PDF dokument",uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send,"Sdílet PDF").apply{addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);clipData=send.clipData})
            }catch(e:Exception){dir.deleteRecursively();throw e}
        }catch(e:Exception){toast("Sdílení se nezdařilo: "+(e.localizedMessage?: "neznámá chyba"))}
    }
    private fun openPdf(uri:Uri){
        var file:File?=null
        try{
            info.text="Načítám PDF…"
            val source=File.createTempFile("source-",".pdf",cacheDir);file=source
            val input=contentResolver.openInputStream(uri)?:error("Soubor nelze číst")
            input.use{i->source.outputStream().use{i.copyTo(it)}}
            val name=try{contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?: "Dokument.pdf"}catch(_:Exception){"Dokument.pdf"}
            try{loadSource(source,name,"");file=null}
            catch(e:com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException){
                file=null;pendingUnlock=source
                requestPassword("Heslo k PDF","Zadejte heslo pro otevření dokumentu.",{pass->
                    try{loadSource(source,name,pass);pendingUnlock=null;true}
                    catch(e:Exception){toast("PDF nelze otevřít: "+(e.localizedMessage?:"nesprávné heslo"));false}
                },{source.delete();pendingUnlock=null;updateInfo()})
            }
        }catch(e:Exception){file?.delete();val message="PDF nelze otevřít: "+(e.localizedMessage?: "neznámá chyba");info.text=message;toast(message)}
    }
    private fun requestPassword(title:String,message:String,action:(String)->Boolean,cancel:()->Unit){
        val input=EditText(this).apply{inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD;setSingleLine(true);hint="Heslo"}
        val wrap=col().apply{setPadding(dp(20),dp(8),dp(20),0);addView(input)}
        val d=AlertDialog.Builder(this).setTitle(title).setMessage(message).setView(wrap)
            .setNegativeButton("Zrušit"){_,_->cancel()}.setPositiveButton("Potvrdit",null).create()
        d.setOnCancelListener{cancel()}
        d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            if(action(input.text.toString())){input.text.clear();d.dismiss()}
        }
    }
    private fun loadSource(source:File,name:String,password:String){
        val opened=PDDocument.load(source,password)
        try{
            if(opened.numberOfPages==0)error("Prázdný dokument")
            val access=opened.currentAccessPermission
            val signed=opened.signatureDictionaries.isNotEmpty()
            val protectedDoc=opened.isEncrypted||!access.canModify()||signed
            val annotations=protectedDoc&&access.canModifyAnnotations()&&!signed
            doc?.close();annotationFile?.delete();annotationFile=null;originalFile?.delete()
            doc=opened;originalFile=source;accessPassword=password
            sourcePreview=true;readOnly=protectedDoc;annotationOnly=annotations;mode="view";pageError=null
            docName=name;documentTitle.text=docName;empty.visibility=View.GONE
            undo.forEach{it.delete()};redo.forEach{it.delete()};undo.clear();redo.clear()
            page=0;show(0)
        }catch(e:Exception){opened.close();throw e}
    }
    private fun unlockForEditing(){
        val source=annotationFile?:originalFile?:return
        if(doc?.signatureDictionaries?.isNotEmpty()==true){toast("Digitálně podepsané PDF nelze měnit bez porušení podpisu.");return}
        requestPassword("Odemknout pro úpravy","Zadejte heslo vlastníka. Vytvoří se nová upravitelná kopie bez původní ochrany.",{pass->
            var opened:PDDocument?=null
            try{
                if(pass.isEmpty())error("Zadejte heslo vlastníka")
                val next=PDDocument.load(source,pass);opened=next
                if(!next.currentAccessPermission.isOwnerPermission)error("Heslo neposkytuje oprávnění vlastníka")
                // Only a successfully authenticated owner can create an unlocked editing copy.
                next.setAllSecurityToBeRemoved(true)
                doc?.close();doc=next;opened=null
                readOnly=false;annotationOnly=false;sourcePreview=false;mode="view";accessPassword=""
                undo.forEach{it.delete()};redo.forEach{it.delete()};undo.clear();redo.clear()
                show(page);true
            }catch(e:Exception){opened?.close();toast("Odemknutí selhalo: "+(e.localizedMessage?:"nesprávné heslo"));false}
        },{})
    }
    override fun onActivityResult(req:Int,result:Int,data:Intent?){
        super.onActivityResult(req,result,data)
        if(req==101){
            val stage=pendingExport
            val uri=data?.data
            if(result!=RESULT_OK||uri==null){clearPendingExport();return}
            if(stage==null||!stage.isFile){showSaveError(IOException("Připravená kopie už není dostupná. Otevřete PDF a zkuste uložit znovu."));return}
            val name=pendingExportName?:stage.name
            try{writeExport(uri,stage);clearPendingExport();confirmSaved(uri,name,false)}
            catch(e:Exception){clearPendingExport();showSaveError(e)}
            return
        }
        if(req==100&&result==RESULT_OK)data?.data?.let{openPdf(it)}
    }
    private fun snapshot():File{
        val f=File.createTempFile("state-",".pdf",cacheDir)
        try{if(annotationOnly)(annotationFile?:originalFile!!).copyTo(f,overwrite=true) else doc!!.save(f);return f}
        catch(e:Exception){f.delete();throw e}
    }
    private fun annotationTransaction(operation:()->Unit){
        val pdf=doc?:return
        if(!annotationOnly||!pdf.currentAccessPermission.canModifyAnnotations())return
        val old=try{snapshot()}catch(e:Exception){toast("Nelze uložit stav");return}
        val out=File.createTempFile("annotation-",".pdf",cacheDir)
        val index=page
        val expectedBefore=pdf.getPage(index).annotations.size
        try{
            operation()
            out.outputStream().use{o->pdf.saveIncremental(o,setOf(pdf.getPage(index).cosObject))}
            val next=PDDocument.load(out,accessPassword)
            if(next.getPage(index).annotations.size<=expectedBefore||next.isEncrypted!=pdf.isEncrypted){
                next.close();error("Anotaci nelze bezpečně uložit")
            }
            pdf.close();annotationFile?.delete();annotationFile=out;doc=next;sourcePreview=true
            undo.add(old);while(undo.size>8)undo.removeAt(0).delete()
            redo.forEach{it.delete()};redo.clear();show(index)
        }catch(e:Exception){
            out.delete();try{pdf.close()}catch(_:Exception){}
            doc=PDDocument.load(annotationFile?:originalFile!!,accessPassword);old.delete();show(index)
            toast("Anotaci nelze vložit: "+(e.localizedMessage?:"neznámá chyba"))
        }
    }
    private fun editTransaction(operation:()->Unit){
        if(readOnly){toast("Chráněné PDF – pouze čtení");return}
        sourcePreview=false
        val old=try{snapshot()}catch(e:Exception){toast("Nelze uložit stav");return}
        try{operation();undo.add(old);while(undo.size>8)undo.removeAt(0).delete();redo.forEach{it.delete()};redo.clear();show(page)}
        catch(e:Exception){doc?.close();doc=PDDocument.load(old);old.delete();show(page);toast(e.localizedMessage?:"Úprava selhala")}
    }
    private fun history(from:MutableList<File>,to:MutableList<File>){
        if(from.isEmpty()||doc==null||(readOnly&&!annotationOnly))return
        var current:File?=null
        try{
            current=snapshot();val prior=from.last()
            val restored=if(annotationOnly)PDDocument.load(prior,accessPassword)else PDDocument.load(prior)
            doc?.close();doc=restored;from.removeAt(from.lastIndex);to.add(current);current=null
            if(annotationOnly){annotationFile?.delete();annotationFile=prior;sourcePreview=true}
            else{prior.delete();sourcePreview=false}
            show(page.coerceAtMost(restored.numberOfPages-1))
        }catch(e:Exception){current?.delete();toast("Změnu nelze obnovit")}
    }
    private fun updateInfo(){
        pageCount.text=if(doc==null)"—" else "${page+1} / ${doc!!.numberOfPages}"
        info.text=pageError?:if(doc==null)"Otevřete PDF" else if(annotationOnly)when(mode){"sign"->"Vyberte místo podpisu (anotace)";"add"->"Vyberte místo poznámky";else->"Chráněné PDF • podpis a poznámky povoleny"} else if(readOnly)"Chráněné PDF • pouze čtení" else when(mode){"sign"->"Klepněte na místo podpisu";"add"->"Klepněte na místo pro text";"edit"->"Klepněte na text, který chcete upravit";"erase"->"Klepněte na text k odstranění";else->"Dvěma prsty přiblížíte dokument"}
        refreshTools()
    }
    private fun hideKeyboard(){
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(panel.windowToken,0)
    }
    private fun resetSelection(){region=null;signature=null;textSelection=null;draft=null;draftSizeLabel=null;draftSizeSeek=null;draftStatus=null;if(panel.isShown)hideKeyboard();panel.removeAllViews();panel.visibility=View.GONE;navigation.visibility=View.VISIBLE;canvasView.invalidate()}
    private fun selectMode(m:String){
        if(readOnly&&m!="view"&&!(annotationOnly&&m in listOf("sign","add"))){
            if(doc?.isEncrypted==true)unlockForEditing() else toast("Dokument nedovoluje změny obsahu")
            return
        }
        mode=m;resetSelection();updateInfo()
    }
    private fun nativeBitmap(file:File,index:Int):Bitmap{
        val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
        renderer.use{r->r.openPage(index).use{p0->
            val scale=min(1800f/p0.width,2400f/p0.height).coerceAtMost(2.5f)
            val b=Bitmap.createBitmap(max(1,(p0.width*scale).toInt()),max(1,(p0.height*scale).toInt()),Bitmap.Config.ARGB_8888)
            try{
                b.eraseColor(Color.WHITE)
                p0.render(b,null,Matrix().apply{setScale(b.width.toFloat()/p0.width,b.height.toFloat()/p0.height)},PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return b
            }catch(e:Exception){b.recycle();throw e}
        }}
    }
    private fun renderBitmap(pdf:PDDocument,index:Int):Bitmap{
        var temporary:File?=null
        try{
            val f=if(sourcePreview) (annotationFile?:originalFile!!) else File.createTempFile("preview-",".pdf",cacheDir).also{temporary=it;pdf.save(it)}
            return nativeBitmap(f,index)
        }catch(e:Exception){
            android.util.Log.w("GenesisPDF","Native preview unavailable, using PDFBox renderer",e)
            val scale=min(1800f/pw,2400f/ph).coerceIn(.05f,2.5f)
            return com.tom_roush.pdfbox.rendering.PDFRenderer(pdf).renderImage(index,scale,com.tom_roush.pdfbox.rendering.ImageType.RGB)
        }finally{temporary?.delete()}
    }
    private fun show(index:Int){
        val pdf=doc?:return;if(index !in 0 until pdf.numberOfPages)return
        page=index;pageError=null;resetSelection();canvasView.resetZoom()
        entries=emptyList();bmp?.recycle();bmp=null
        updateInfo();canvasView.invalidate()
        try{
            val p=pdf.getPage(page);val crop=p.cropBox;val rotated=p.rotation%180!=0
            pw=if(rotated)crop.height else crop.width;ph=if(rotated)crop.width else crop.height
            bmp=renderBitmap(pdf,index)
            canvasView.invalidate()
            val list=mutableListOf<Entry>()
            if(!readOnly&&p.rotation%360==0)try{
                val stripper=object:PDFTextStripper(){
                    private var depth=0
                    private var rootOrdinal=-1
                    private var rootName=""
                    private var piece=-1
                    private var glyphIndex=0
                    private var currentBytes:ByteArray?=null
                    private var ranges=emptyList<Pair<Int,Int>>()
                    private var currentRef:GlyphRef?=null
                    private val sourceMap=java.util.IdentityHashMap<TextPosition,GlyphRef>()
                    override fun processOperator(operator:Operator,operands:MutableList<COSBase>){
                        if(depth==0){rootOrdinal++;rootName=operator.name;piece=-1}
                        depth++
                        try{super.processOperator(operator,operands)}finally{depth--}
                    }
                    override fun showText(string:ByteArray){
                        val f=graphicsState.textState.font
                        if(depth!=1||rootName !in listOf("Tj","TJ")||f==null||f.isVertical){
                            super.showText(string);return
                        }
                        piece++;glyphIndex=0;currentBytes=string
                        val chunks=mutableListOf<Pair<Int,Int>>()
                        try{
                            val input=ByteArrayInputStream(string)
                            while(input.available()>0){val start=string.size-input.available();f.readCode(input);val end=string.size-input.available();if(end<=start)error("Neplatný znak");chunks.add(start to end)}
                            ranges=chunks
                            super.showText(string)
                        }finally{currentBytes=null;ranges=emptyList();currentRef=null}
                    }
                    @Suppress("DEPRECATION")
                    override fun showGlyph(matrix:com.tom_roush.pdfbox.util.Matrix,font:PDFont,code:Int,unicode:String?,displacement:com.tom_roush.pdfbox.util.Vector){
                        val bytes=currentBytes;val bounds=ranges.getOrNull(glyphIndex++)
                        val prior=currentRef
                        currentRef=null
                        if(bytes!=null&&bounds!=null&&depth==1&&!font.isVertical){
                            val state=graphicsState.textState
                            val spacing=state.characterSpacing+(if(bounds.second-bounds.first==1&&code==32)state.wordSpacing else 0f)
                            val size=state.fontSize
                            if(abs(size)>.0001f&&abs(displacement.y)<.001f){
                                val advance=displacement.x*1000f+spacing*1000f/size
                                if(advance.isFinite())currentRef=GlyphRef(rootOrdinal,piece,bounds.first,bounds.second,bytes.copyOfRange(bounds.first,bounds.second),advance,font,size,state.characterSpacing,state.wordSpacing,try{graphicsState.nonStrokingColor.toRGB()}catch(_:Exception){Color.BLACK})
                            }
                        }
                        try{super.showGlyph(matrix,font,code,unicode,displacement)}finally{currentRef=prior}
                    }
                    override fun processTextPosition(text:TextPosition){
                        currentRef?.let{sourceMap[text]=it}
                        super.processTextPosition(text)
                    }
                    override fun writeString(text:String,positions:MutableList<TextPosition>){
                        if(text.isBlank()||positions.isEmpty())return
                        val f=positions.first();val l=positions.last()
                        val refs=positions.mapNotNull{sourceMap[it]}
                        list.add(Entry(text.trim(),f.xDirAdj,f.yDirAdj,(l.xDirAdj+l.widthDirAdj-f.xDirAdj).coerceAtLeast(1f),f.heightDir.coerceAtLeast(5f),f.fontSizeInPt,try{f.font.name?:"Roboto"}catch(_:Exception){"Roboto"},refs,refs.size==positions.size))
                    }
                };stripper.startPage=index+1;stripper.endPage=index+1;stripper.getText(pdf)
            }catch(e:Exception){
                list.clear()
                android.util.Log.w("GenesisPDF","Text detection failed; page remains visible",e)
            }
            entries=list
            updateInfo();canvasView.invalidate()
        }catch(e:Exception){
            pageError="Stránku nelze zobrazit: "+(e.localizedMessage?: "neznámá chyba")
            updateInfo();canvasView.invalidate();toast(pageError!!)
        }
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
        panel.removeAllViews();panel.visibility=View.VISIBLE;navigation.visibility=View.GONE
        panel.addView(label("Umístění podpisu").apply{textSize=18f;setTypeface(null,Typeface.BOLD)})
        panel.addView(small(if(detected)"Podpisová linka nalezena." else "Přesuňte oblast na zvolené místo."))
        val r=row();weighted(r,button("Zrušit"){resetSelection()});weighted(r,primary("Podepsat"){chooseOrDraw()});panel.addView(r);canvasView.invalidate()
    }
    private fun chooseOrDraw(){
        val saved=try{loadSignature()}catch(_:Exception){null}
        if(saved==null){drawSignature();return}
        AlertDialog.Builder(this).setTitle("Vložit podpis").setItems(arrayOf("Nový podpis","Použít uložený podpis","Smazat uložený podpis")){_,i->when(i){0->drawSignature();1->setSignature(saved);2->{File(noBackupFilesDir,"signature.enc").delete();toast("Podpis odstraněn");drawSignature()}}}.show()
    }
    private fun drawSignature(){
        val originalOrientation=requestedOrientation
        val layout=col().apply{background=shape(surface,24);setPadding(dp(16),dp(10),dp(16),dp(12))}
        val title=row()
        title.addView(label("Váš podpis").apply{textSize=21f;setTypeface(null,Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
        add(title,"Otočit"){rotateScreen()};layout.addView(title,LinearLayout.LayoutParams(-1,dp(50)))
        val hint=small("Podepište se prstem do bílé plochy.").apply{setPadding(0,0,0,dp(6))};layout.addView(hint)
        // The pad is the only flexible-height child; controls cannot be compressed.
        val pad=SignaturePad().apply{background=shape(Color.WHITE,12);clipToOutline=true}
        layout.addView(pad,LinearLayout.LayoutParams(-1,0,1f).apply{topMargin=dp(4);bottomMargin=dp(5)})
        val footer=col();val save=CheckBox(this).apply{
            text="Uložit podpis do telefonu";setTextColor(textFg);textSize=13f;buttonTintList=android.content.res.ColorStateList.valueOf(purple);isChecked=false;maxLines=2
        }
        footer.addView(save,LinearLayout.LayoutParams(-1,dp(46)))
        val d=android.app.Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val r=row()
        weighted(r,button("Smazat"){pad.clearInk()})
        weighted(r,primary("Potvrdit"){
            val points=pad.strokes.filter{it.size>=2}.map{it.toList()};if(points.isEmpty()){toast("Nejdříve nakreslete podpis");return@primary}
            val norm=normalize(points);if(save.isChecked){try{saveSignature(norm)}catch(e:Exception){toast("Podpis nelze bezpečně uložit")}}
            setSignature(norm);d.dismiss()
        })
        footer.addView(r,LinearLayout.LayoutParams(-1,dp(56)));layout.addView(footer,LinearLayout.LayoutParams(-1,-2))
        d.setContentView(layout,ViewGroup.LayoutParams(-1,-1));d.window?.setBackgroundDrawableResource(android.R.color.transparent)
        signDialog=d;signFooter=footer;signSave=save;signActions=r;signHint=hint
        d.setOnDismissListener{signDialog=null;signFooter=null;signSave=null;signActions=null;signHint=null;requestedOrientation=originalOrientation}
        d.show();resizeSignatureDialog()
    }
    private fun normalize(strokes:List<List<PointF>>):List<List<PointF>>{
        val flat=strokes.flatten();val x=flat.minOf{it.x};val y=flat.minOf{it.y};val w=(flat.maxOf{it.x}-x).coerceAtLeast(.001f);val h=(flat.maxOf{it.y}-y).coerceAtLeast(.001f)
        // Preserve the physical aspect ratio by using the same scale on both axes.
        return strokes.map{line->line.map{PointF((it.x-x)/w,(it.y-y)/w)}}
    }
    private fun setSignature(s:List<List<PointF>>){signature=s;signRatio=(1f/s.flatten().maxOf{it.y}.coerceAtLeast(.02f)).coerceIn(.35f,25f);signSize=100;offset=if(detected)1.5f*72f/25.4f else 0f;showAdjust()}
    private fun signRect():RectF{
        val r=region?:return RectF()
        // Size remains independent of the vertical offset; the anchor is clamped only at page edges.
        val fit=min(r.width()*.92f,54f*signRatio)
        val w=min(fit*signSize/100f,min(pw-r.left,ph*signRatio)).coerceAtLeast(0f)
        val h=w/signRatio
        val bottom=(baseline-offset).coerceIn(h,ph)
        return RectF(r.left,bottom-h,r.left+w,bottom)
    }
    private fun showAdjust(){
        panel.removeAllViews();panel.visibility=View.VISIBLE;navigation.visibility=View.GONE
        val header=row();header.addView(label("Upravit podpis").apply{textSize=18f;setTypeface(null,Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
        listOf(Color.BLACK,Color.rgb(29,48,105)).forEach{color->
            val swatch=View(this).apply{background=shape(color,20,purple);contentDescription=if(color==Color.BLACK)"Černý podpis" else "Modrý podpis";setOnClickListener{ink=color;canvasView.invalidate()}}
            header.addView(swatch,LinearLayout.LayoutParams(dp(32),dp(32)).apply{setMargins(dp(8),0,0,0)})
        };panel.addView(header)
        fun seek(name:String,max:Int,progress:Int,display:(Int)->String,callback:(Int)->Unit){
            val r=row();r.addView(small(name),LinearLayout.LayoutParams(0,-2,1f));val value=label(display(progress));r.addView(value);panel.addView(r)
            panel.addView(SeekBar(this).apply{this.max=max;this.progress=progress;progressTintList=android.content.res.ColorStateList.valueOf(purple);thumbTintList=android.content.res.ColorStateList.valueOf(purple);setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,from:Boolean){callback(p);value.text=display(p);canvasView.invalidate()};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){} })})
        }
        seek("Velikost podpisu",160,(signSize-20).coerceIn(0,160),{ "${it+20} %" }){signSize=it+20}
        val offsetTick=(offset*25.4f/72f*2f+50f).roundToInt().coerceIn(0,100)
        seek(if(detected)"Odsazení od linky ↑ / ↓" else "Svislý posun ↑ / ↓",100,offsetTick,{
            val mm=(baseline-signRect().bottom)*25.4f/72f
            val direction=if(mm>0.05f)" ↑" else if(mm<-.05f)" ↓" else ""
            String.format(java.util.Locale.forLanguageTag("cs-CZ"),"%.1f mm",abs(mm))+direction
        }){offset=(it-50)*.5f*72f/25.4f}
        panel.addView(small("Podpis můžete také přetáhnout prstem.").apply{setPadding(0,dp(2),0,dp(4))})
        val actions=row();weighted(actions,button("Zrušit"){resetSelection()});weighted(actions,primary("Vložit"){applySignature()});panel.addView(actions);canvasView.invalidate()
    }
    private fun applySignature(){
        val s=signature?:return;val r=signRect();if(r.width()<1f){toast("Není dost prostoru");return}
        if(annotationOnly){
            annotationTransaction{
                val pdf=doc!!;val p=pdf.getPage(page)
                val lines=s.map{stroke->stroke.map{v->pdfPoint(r.left+v.x*r.width(),r.top+v.y*r.width())}}
                val points=lines.flatten()
                val left=points.minOf{it.x}-2f;val bottom=points.minOf{it.y}-2f
                val width=(points.maxOf{it.x}-left+2f).coerceAtLeast(4f)
                val height=(points.maxOf{it.y}-bottom+2f).coerceAtLeast(4f)
                val dict=COSDictionary().apply{setName(COSName.SUBTYPE,"Ink")}
                val ann=com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup(dict)
                ann.rectangle=com.tom_roush.pdfbox.pdmodel.common.PDRectangle(left,bottom,width,height)
                ann.isPrinted=true
                ann.contents="Vlastnoruční podpis (anotace)"
                ann.color=com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(floatArrayOf(Color.red(ink)/255f,Color.green(ink)/255f,Color.blue(ink)/255f),com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE)
                val inkList=COSArray()
                for(line in lines){val a=COSArray();for(pt in line){a.add(COSFloat(pt.x));a.add(COSFloat(pt.y))};inkList.add(a)}
                dict.setItem(COSName.getPDFName("InkList"),inkList)
                val appearance=com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(pdf)
                appearance.setBBox(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(width,height))
                appearance.resources=com.tom_roush.pdfbox.pdmodel.PDResources()
                PDPageContentStream(pdf,appearance).use{cs->
                    cs.setStrokingColor(Color.red(ink),Color.green(ink),Color.blue(ink));cs.setLineWidth((r.width()/115f).coerceIn(.65f,1.8f));cs.setLineCapStyle(1);cs.setLineJoinStyle(1)
                    for(line in lines){val a=line.first();cs.moveTo(a.x-left,a.y-bottom);for(pt in line.drop(1))cs.lineTo(pt.x-left,pt.y-bottom);cs.stroke()}
                }
                ann.appearance=com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary().apply{setNormalAppearance(appearance)}
                // Replace the annotations array so incremental writer sees newly appended annotation.
                p.annotations=p.annotations.toMutableList().apply{add(ann)}
            }
            return
        }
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
    private fun textSheet(title:String,initial:String,rect:RectF,confirm:String,onConfirm:(String)->Unit){
        textSelection=rect;region=null;signature=null
        panel.removeAllViews();panel.visibility=View.VISIBLE;navigation.visibility=View.GONE
        val titleRow=row();titleRow.addView(label(title).apply{textSize=19f;setTypeface(null,Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
        panel.addView(titleRow)
        val input=EditText(this).apply{
            hint="Zadejte text";setText(initial);setSelection(text.length);setTextColor(textFg);setHintTextColor(subtle);textSize=16f
            background=shape(dark,12,Color.rgb(81,69,117));setPadding(dp(12),dp(10),dp(12),dp(10));setMinLines(2);maxLines=3
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity=Gravity.TOP or Gravity.START
        }
        panel.addView(input,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(9);bottomMargin=dp(3)})
        val actions=row();weighted(actions,button("Zrušit"){resetSelection()});weighted(actions,primary(confirm){
            val value=input.text.toString().replace('\n',' ');hideKeyboard();onConfirm(value)
        });panel.addView(actions);canvasView.invalidate()
        input.requestFocus();input.post{(getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)}
    }
    private fun draftTypeface(name:String):Typeface{
        val n=name.lowercase(java.util.Locale.ROOT)
        val family=when{n.contains("courier")||n.contains("mono")->"monospace";n.contains("times")||n.contains("serif")&&!n.contains("sans")->"serif";else->"sans-serif"}
        val bold=n.contains("bold")||n.contains("black")||n.contains("demi")
        val italic=n.contains("italic")||n.contains("oblique")
        return Typeface.create(family,when{bold&&italic->Typeface.BOLD_ITALIC;bold->Typeface.BOLD;italic->Typeface.ITALIC;else->Typeface.NORMAL})
    }
    private fun embeddedFont(pdf:PDDocument,name:String,subset:Boolean=true):PDFont{
        val n=name.lowercase(java.util.Locale.ROOT)
        val bold=n.contains("bold")||n.contains("black")||n.contains("demi")
        val italic=n.contains("italic")||n.contains("oblique")
        val suffix=when{bold&&italic->"BoldItalic";bold->"Bold";italic->"Italic";else->"Regular"}
        val candidates=when{
            n.contains("courier")||n.contains("mono")->listOf("RobotoMono-$suffix.ttf","DroidSansMono.ttf")
            n.contains("times")||n.contains("serif")&&!n.contains("sans")->listOf("NotoSerif-$suffix.ttf","NotoSerif-Regular.ttf")
            else->listOf("Roboto-$suffix.ttf","Roboto-Regular.ttf")
        }+listOf("Roboto-Regular.ttf","NotoSans-Regular.ttf")
        val file=candidates.map{File("/system/fonts",it)}.firstOrNull{it.isFile}?:error("V zařízení nebylo nalezeno podporované písmo")
        return if(subset)PDType0Font.load(pdf,file) else file.inputStream().use{PDType0Font.load(pdf,it,false)}
    }
    private fun draftBounds(d:TextDraft):RectF{
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{textSize=d.size;typeface=draftTypeface(d.fontName)}
        val width=max(d.size*2,paint.measureText(d.text))
        val fm=paint.fontMetrics
        return RectF(d.x-2f,d.y+fm.ascent-2f,d.x+width+2f,d.y+fm.descent+2f)
    }
    private fun refreshDraftPreview(){
        val d=draft?:return;textSelection=draftBounds(d)
        draftSizeLabel?.text=String.format(java.util.Locale.forLanguageTag("cs-CZ"),"%.1f pt",d.size)
        val desired=((d.size-6f)*2).roundToInt().coerceIn(0,60)
        if(draftSizeSeek?.progress!=desired)draftSizeSeek?.progress=desired
        draftStatus?.text=when{
            draftBounds(d).right>pw->"Text přesahuje stránku – posuňte ho nebo zmenšete."
            d.snapX&&d.snapY->"Zarovnáno vodorovně i svisle"
            d.snapY->"Zarovnáno k řádku"
            d.snapX->"Zarovnáno ke sloupci"
            snapEnabled->"Přetáhněte text k řádku nebo sloupci"
            else->"Volné umístění textu"
        };canvasView.invalidate()
    }
    private fun adjustDraft(rawX:Float,rawY:Float){
        val d=draft?:return;d.rawX=rawX.coerceIn(2f,max(2f,pw-3f));d.rawY=rawY.coerceIn(2f,max(2f,ph-3f))
        val x=d.rawX;val y=d.rawY;d.x=x;d.y=y;d.snapX=false;d.snapY=false;d.lineY=null
        if(snapEnabled){
            val sameRow=entries.filter{abs(it.y-y)<=12f}.minByOrNull{
                abs(it.y-y)*3f+max(0f,max(it.x-x,x-it.x-it.w))*.12f
            }
            val nearest=entries.minByOrNull{abs(it.y-y)*2f+max(0f,max(it.x-x,x-it.x-it.w))*.4f}
            val reference=sameRow?:nearest?.takeIf{abs(it.y-y)<45f}
            if(reference!=null&&d.autoSize){d.size=reference.size.coerceIn(6f,36f);d.fontName=reference.fontName}
            val placeholder=entries.filter{
                it.text.trim().length>=3&&it.text.trim().all{ch->ch=='.'||ch=='_'||ch=='-'||ch=='·'||ch==' '||ch=='–'||ch=='—'}&&
                abs(it.y-y)<16f&&x>=it.x-12f&&x<=it.x+it.w+12f
            }.minByOrNull{abs(it.y-y)}
            if(placeholder!=null){
                d.y=placeholder.y-2f;d.lineY=placeholder.y;d.snapY=true
                if(abs(x-placeholder.x)<12f){d.x=placeholder.x;d.snapX=true}
            }else if(sameRow!=null){
                d.y=sameRow.y;d.snapY=true
            }else{
                val line=findLine(x,y)?.takeIf{abs(it.top-y)<=10f}
                if(line!=null){d.y=line.top-2f;d.snapY=true;d.lineY=line.top
                    if(abs(x-line.left)<10){d.x=line.left;d.snapX=true}}
            }
            if(!d.snapX){
                val after=sameRow?.let{it.x+it.w+4f}
                if(after!=null&&abs(x-after)<10f&&after<pw-6f){d.x=after;d.snapX=true}
                else{
                    val aligned=entries.filter{abs(it.y-d.y)>3f&&abs(it.y-d.y)<95f&&abs(it.x-x)<=8f}.minByOrNull{abs(it.x-x)+abs(it.y-d.y)*.035f}
                    if(aligned!=null){d.x=aligned.x;d.snapX=true}
                }
            }
        }
        d.x=d.x.coerceIn(2f,max(2f,pw-3f))
        d.y=d.y.coerceIn(d.size.coerceAtMost(ph-2f).coerceAtLeast(2f),max(2f,ph-2f))
        refreshDraftPreview()
    }
    private fun addText(x:Float,y:Float){
        if(annotationOnly){
            val q=RectF(x,y,x+18f,y+18f)
            textSheet("Přidat poznámku","",q,"Vložit"){value->
                if(value.isBlank()){toast("Zadejte poznámku");return@textSheet}
                annotationTransaction{
                    val pdf=doc!!;val p=pdf.getPage(page);val a=pdfPoint(x,y)
                    val ann=com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText()
                    ann.rectangle=com.tom_roush.pdfbox.pdmodel.common.PDRectangle(a.x,a.y-18f,18f,18f)
                    ann.contents=value;ann.isPrinted=true;ann.constructAppearances(pdf)
                    p.annotations=p.annotations.toMutableList().apply{add(ann)}
                }
            };return
        }
        val p=doc?.getPage(page)?:return
        if(p.rotation%360!=0){toast("Přidávání textu na otočené stránce zatím není podporované");return}
        region=null;signature=null;draft=TextDraft(x,y,x,y)
        panel.removeAllViews();panel.visibility=View.VISIBLE;navigation.visibility=View.GONE
        val title=row();title.addView(label("Přidat text").apply{textSize=19f;setTypeface(null,Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
        val snap=CheckBox(this).apply{text="Snap";textSize=13f;setTextColor(textFg);buttonTintList=android.content.res.ColorStateList.valueOf(purple);isChecked=snapEnabled}
        title.addView(snap);panel.addView(title)
        val input=EditText(this).apply{
            hint="Zadejte text";setTextColor(textFg);setHintTextColor(subtle);textSize=16f
            background=shape(dark,12,Color.rgb(81,69,117));setPadding(dp(12),dp(10),dp(12),dp(10));setSingleLine(true)
            inputType=android.text.InputType.TYPE_CLASS_TEXT
        }
        panel.addView(input,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(5);bottomMargin=dp(4)})
        val sizeRow=row();sizeRow.addView(small("Velikost písma"),LinearLayout.LayoutParams(0,-2,1f))
        val auto=button("Auto"){val d=draft?:return@button;d.autoSize=true;adjustDraft(d.rawX,d.rawY)}.apply{textSize=12f}
        sizeRow.addView(auto,LinearLayout.LayoutParams(dp(54),dp(35)))
        draftSizeLabel=label("12 pt");sizeRow.addView(draftSizeLabel);panel.addView(sizeRow)
        draftSizeSeek=SeekBar(this).apply{
            max=60;progress=12;progressTintList=android.content.res.ColorStateList.valueOf(purple);thumbTintList=android.content.res.ColorStateList.valueOf(purple)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(sb:SeekBar?,p:Int,from:Boolean){if(from){val d=draft?:return;d.autoSize=false;d.size=6f+p*.5f;adjustDraft(d.rawX,d.rawY)}}
                override fun onStartTrackingTouch(sb:SeekBar?){}
                override fun onStopTrackingTouch(sb:SeekBar?){}
            })
        }
        panel.addView(draftSizeSeek)
        draftStatus=small("").apply{setTextColor(Color.rgb(107,220,165));setPadding(0,dp(2),0,dp(2))};panel.addView(draftStatus)
        val actions=row();weighted(actions,button("Zrušit"){resetSelection()});weighted(actions,primary("Vložit"){commitDraft()});panel.addView(actions)
        input.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){val d=draft?:return;d.text=s?.toString()?.replace('\n',' ')?: "";refreshDraftPreview()}
            override fun afterTextChanged(e:android.text.Editable?){}
        })
        snap.setOnCheckedChangeListener{_,checked->snapEnabled=checked;getPreferences(MODE_PRIVATE).edit().putBoolean("text_smart_snap",checked).apply();draft?.let{adjustDraft(it.rawX,it.rawY)}}
        adjustDraft(x,y)
    }
    private fun commitDraft(){
        val d=draft?:return;val value=d.text.trim();if(value.isEmpty()){toast("Zadejte text");return}
        if(draftBounds(d).right>pw){toast("Text se nevejde na stránku. Zmenšete ho nebo posuňte.");return}
        hideKeyboard()
        editTransaction{
            val pdf=doc!!;val p=pdf.getPage(page)
            val font=embeddedFont(pdf,d.fontName)
            val width=font.getStringWidth(value)*d.size/1000f
            if(d.x+width>pw)error("Text přesahuje stránku. Zmenšete ho nebo posuňte.")
            val pt=pdfPoint(d.x,d.y);PDPageContentStream(pdf,p,PDPageContentStream.AppendMode.APPEND,true,true).use{cs->
                cs.beginText();cs.setFont(font,d.size);cs.setNonStrokingColor(0,0,0);cs.newLineAtOffset(pt.x,pt.y);cs.showText(value);cs.endText()
            }
        }
    }
    private fun encodedAdvance(ref:GlyphRef,font:PDFont,bytes:ByteArray):Float{
        val input=ByteArrayInputStream(bytes)
        var advance=0f
        while(input.available()>0){
            val before=input.available()
            val code=font.readCode(input)
            val count=before-input.available()
            if(count<=0)error("Neplatné kódování nového textu.")
            val displacement=font.getDisplacement(code)
            if(abs(displacement.y)>.001f)error("Svislý text zatím není podporovaný.")
            val space=if(count==1&&code==32)ref.wordSpacing else 0f
            advance+=displacement.x*1000f+(ref.charSpacing+space)*1000f/ref.size
        }
        if(!advance.isFinite())error("Neplatná šířka textu.")
        return advance
    }
    private fun removeOriginal(entry:Entry){rewriteOriginal(entry,null)}
    private fun rasterCell(entry:Entry):PdfTableLayout.Cell?{
        val b=bmp?:return null
        val sx=b.width/pw;val sy=b.height/ph
        val cx=(entry.x*sx).roundToInt().coerceIn(0,b.width-1)
        val cy=((entry.y-entry.h*.5f)*sy).roundToInt().coerceIn(0,b.height-1)
        fun gray(x:Int,y:Int):Int{
            val c=b.getPixel(x.coerceIn(0,b.width-1),y.coerceIn(0,b.height-1))
            return (Color.red(c)+Color.green(c)+Color.blue(c))/3
        }
        fun ridge(x:Int,y:Int,horizontal:Boolean):Boolean{
            val d=if(horizontal)max(3,(sy*1.8f).roundToInt()) else max(3,(sx*1.8f).roundToInt())
            val center=gray(x,y)
            val one=if(horizontal)gray(x,y-d) else gray(x-d,y)
            val two=if(horizontal)gray(x,y+d) else gray(x+d,y)
            return center+12<max(one,two)&&center<243
        }
        fun vertical(x:Int,y1:Int,y2:Int):Boolean{
            if(y2<=y1)return false
            return (0..20).count{v->ridge(x,y1+(y2-y1)*v/20,false)}>=17
        }
        val half=max(4,(max(3.2f,entry.h*.45f)*sy).roundToInt())
        val y1=max(0,cy-half);val y2=min(b.height-1,cy+half)
        val left=(cx downTo max(2,cx-(220*sx).toInt())).firstOrNull{vertical(it,y1,y2)}?:return null
        val right=(min(b.width-2,cx+(7*sx).toInt())..min(b.width-2,cx+(400*sx).toInt())).firstOrNull{vertical(it,y1,y2)}?:return null
        if(right-left<12*sx)return null
        fun horizontal(y:Int):Boolean{
            val inset=max(2,(sx*1.2f).roundToInt())
            val a=left+inset;val z=right-inset
            return z>a&&(0..28).count{ridge(a+(z-a)*it/28,y,true)}>=24
        }
        val top=(max(1,cy-2) downTo max(1,cy-(142*sy).toInt())).firstOrNull{horizontal(it)}?:return null
        val bottom=(min(b.height-2,cy+2)..min(b.height-2,cy+(142*sy).toInt())).firstOrNull{horizontal(it)}?:return null
        if(bottom-top<6*sy)return null
        if(!vertical(left,top+2,bottom-2)||!vertical(right,top+2,bottom-2))return null
        return PdfTableLayout.Cell(left/sx,top/sy,right/sx,bottom/sy)
    }
    private fun hasBottomSpace(extra:Float):Boolean{
        val b=bmp?:return false
        if(extra<=0f)return true
        if(extra+4f>=ph)return false
        val top=((ph-extra-3f)*b.height/ph).toInt().coerceIn(0,b.height-1)
        val count=b.height-top
        val pixels=IntArray(b.width*count)
        b.getPixels(pixels,0,b.width,0,top,b.width,count)
        // Do not move content outside the page; a colored or occupied footer also prevents expansion.
        return pixels.all{Color.red(it)>=244&&Color.green(it)>=244&&Color.blue(it)>=244}
    }
    private fun wrapCellText(value:String,maxWidth:Float,measure:(String)->Float):List<String>{
        val lines=mutableListOf<String>();var line=""
        fun flush(){if(line.isNotEmpty()){lines.add(line);line=""}}
        for(word in value.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}){
            val next=if(line.isEmpty())word else "$line $word"
            if(measure(next)<=maxWidth){line=next;continue}
            flush()
            if(measure(word)<=maxWidth){line=word;continue}
            // A long unbroken word can wrap between Unicode code points, without breaking surrogates.
            var i=0
            while(i<word.length){
                val cp=word.codePointAt(i);val c=String(Character.toChars(cp));i+=Character.charCount(cp)
                if(measure(c)>maxWidth)error("Písmo je příliš široké pro tuto buňku.")
                if(line.isNotEmpty()&&measure(line+c)>maxWidth)flush()
                line+=c
            }
        }
        flush()
        return lines
    }
    private fun replaceOriginal(entry:Entry,value:String){
        val pdf=doc?:return;val p=pdf.getPage(page)
        if(readOnly||!pdf.currentAccessPermission.canModify()||pdf.signatureDictionaries.isNotEmpty())
            error("Dokument nedovoluje změny obsahu.")
        if(!entry.mapped||entry.glyphs.isEmpty()||value.isBlank()||p.rotation%360!=0){rewriteOriginal(entry,value);return}
        if(value==entry.text)return
        val centerY=entry.y-entry.h*.5f
        val vector=try{PdfTableLayout(p).cellAt(entry.x,centerY)}catch(_:Exception){null}
        val cell=vector?:rasterCell(entry)
        if(cell==null){rewriteOriginal(entry,value);return}
        val right=cell.right-2.5f
        val width=right-entry.x
        if(width<5f)error("V buňce není dost místa pro text.")
        val first=entry.glyphs.first()
        val size=entry.size.coerceAtLeast(1f)
        var font=first.font
        try{font.encode(value);font.getStringWidth(value)}catch(_:Exception){font=embeddedFont(pdf,entry.fontName,false);font.encode(value)}
        fun measure(t:String)=font.getStringWidth(t)*size/1000f
        val oldWidth=try{first.font.getStringWidth(entry.text)*size/1000f}catch(_:Exception){entry.w}
        val ratio=if(oldWidth>1f)(entry.w/oldWidth).coerceIn(1f,2f) else 1f
        if(font===first.font&&measure(value)*ratio<=width){
            rewriteOriginal(entry,value);return
        }
        if(entry.x+entry.w>cell.right+3f&&entry.glyphs.map{it.operator}.distinct().size>1)
            error("Výběr zasahuje do sousední buňky. Vyberte pouze text jedné buňky.")
        val lines=wrapCellText(value,width,::measure)
        if(lines.isEmpty()){rewriteOriginal(entry,"");return}
        val leading=max(size*1.26f,entry.h+2f)
        val finalBaseline=entry.y+(lines.size-1)*leading
        val bottom=finalBaseline+size*.26f+2.5f
        val growth=ceil(max(0f,bottom-cell.bottom))
        if(entries.any{e->e!==entry&&e.x<cell.right-1f&&e.x+e.w>entry.x+1f&&
            e.x>=cell.left-1f&&e.y>cell.top&&e.y<cell.bottom+.5f&&
            e.y+e.size*.25f>=entry.y-entry.h-1f&&e.y-e.h<=bottom})
            error("V buňce je další text. Vyberte celý textový blok nebo kratší text.")
        if(growth>0f){
            if(vector==null)error("Hranice buňky jsou viditelné, ale tabulka není tvořena podporovanými čarami PDF. Zkuste kratší text.")
            if(!hasBottomSpace(growth))error("Pod tabulkou není dost místa na této stránce. Zkuste kratší text.")
        }
        // Remove the exact source glyphs, then write editable text; no image overlay or hidden original text.
        // Removal replaces each Tj/TJ by one TJ, keeping operator ordinals stable for native row movement.
        rewriteOriginal(entry,null)
        if(growth>0f){
            val spans=entries.flatMap{e->e.glyphs.map{g->PdfTableLayout.TextSpan(g.operator,e.y-e.h,e.y,e.y+e.size*.24f)}}.distinct()
            PdfTableLayout(p).grow(pdf,cell.bottom,growth,spans)
            val updated=PdfTableLayout(p).cellAt(entry.x,centerY)?:error("Hranice tabulky po změně nebylo možné ověřit.")
            if(abs(updated.bottom-(cell.bottom+growth))>2.5f||abs(updated.top-cell.top)>2f||abs(updated.right-cell.right)>2f)
                error("Zvětšení tabulky se nepodařilo ověřit.")
        }
        val color=first.color
        PDPageContentStream(pdf,p,PDPageContentStream.AppendMode.APPEND,true,true).use{cs->
            cs.beginText();cs.setFont(font,size);cs.setNonStrokingColor(Color.red(color),Color.green(color),Color.blue(color))
            val pos=pdfPoint(entry.x,entry.y)
            cs.newLineAtOffset(pos.x,pos.y)
            for((i,line) in lines.withIndex()){if(i>0)cs.newLineAtOffset(0f,-leading);cs.showText(line)}
            cs.endText()
        }
    }
    private fun rewriteOriginal(entry:Entry,replacement:String?){
        val pdf=doc!!
        if(readOnly||!pdf.currentAccessPermission.canModify()||pdf.signatureDictionaries.isNotEmpty())
            error("Dokument nedovoluje změny obsahu.")
        // The visual selection already maps each glyph to its exact source operator and byte range.
        if(!entry.mapped||entry.glyphs.isEmpty())error("Tento text je uvnitř obrázku, formuláře nebo nepodporované vrstvy.")
        val p=pdf.getPage(page)
        if(p.rotation%360!=0)error("Úprava textu na otočené stránce zatím není podporovaná.")
        val selected=entry.glyphs.distinctBy{Triple(it.operator,it.piece,it.start)}
        val first=selected.first()
        val byOperator=selected.groupBy{it.operator}
        val value=replacement.orEmpty()
        var newFont=first.font
        val newBytes=if(value.isEmpty())byteArrayOf() else try{newFont.encode(value)}
            catch(_:IllegalArgumentException){newFont=embeddedFont(pdf,entry.fontName,false);newFont.encode(value)}
            catch(_:IOException){newFont=embeddedFont(pdf,entry.fontName,false);newFont.encode(value)}
        val newAdvance=if(newBytes.isEmpty())0f else encodedAdvance(first,newFont,newBytes)
        val changeFont=newBytes.isNotEmpty()&&newFont!==first.font
        // Font switching occurs only for the inserted text, and restores the original text state.
        val replacementFontName=if(changeFont)p.resources.add(newFont) else null
        val originalFontName=if(changeFont)p.resources.add(first.font) else null
        val parser=PDFStreamParser(p);parser.parse()
        val tokens=parser.tokens
        val output=tokens.toMutableList().apply{clear()}
        var ordinal=-1;var applied=0;var inserted=false
        for(i in tokens.indices){
            val op=tokens[i] as? Operator
            if(op==null){output.add(tokens[i]);continue}
            ordinal++
            val refs=byOperator[ordinal]
            if(refs==null){output.add(op);continue}
            if(i<1||output.isEmpty()||op.name !in listOf("Tj","TJ"))error("Změnil se zdrojový text. Vyberte jej znovu.")
            val source=if(op.name=="Tj")COSArray().apply{add(tokens[i-1] as? COSString?:error("Neplatný text"))}
                else tokens[i-1] as? COSArray?:error("Neplatné textové pole")
            output.removeAt(output.lastIndex)
            var result=COSArray();var pieceIndex=-1;var used=0
            fun flush(){
                if(result.size()>0){output.add(result);output.add(Operator.getOperator("TJ"));result=COSArray()}
            }
            for(j in 0 until source.size()){
                val item=source.getObject(j)
                if(item !is COSString){result.add(item);continue}
                pieceIndex++
                val inPiece=refs.filter{it.piece==pieceIndex}.sortedBy{it.start}
                if(inPiece.isEmpty()){result.add(item);continue}
                val bytes=item.bytes;var cursor=0
                for(g in inPiece){
                    if(g.start<cursor||g.end<=g.start||g.end>bytes.size||!bytes.copyOfRange(g.start,g.end).contentEquals(g.bytes))
                        error("Text se od výběru změnil.")
                    if(g.start>cursor)result.add(COSString(bytes.copyOfRange(cursor,g.start)))
                    if(g===first&&newBytes.isNotEmpty()){
                        if(changeFont){
                            flush()
                            output.add(replacementFontName!!);output.add(COSFloat(first.size));output.add(Operator.getOperator("Tf"))
                            output.add(COSString(newBytes));output.add(Operator.getOperator("Tj"))
                            output.add(originalFontName!!);output.add(COSFloat(first.size));output.add(Operator.getOperator("Tf"))
                        }else result.add(COSString(newBytes))
                        // Keep the original cursor position so surrounding text does not shift.
                        result.add(COSFloat(newAdvance));inserted=true
                    }
                    result.add(COSFloat(-g.advance));cursor=g.end;used++
                }
                if(cursor<bytes.size)result.add(COSString(bytes.copyOfRange(cursor,bytes.size)))
            }
            if(used!=refs.size)error("Zvolený text se nepodařilo kompletně najít.")
            flush();applied++
        }
        if(applied!=byOperator.size||(newBytes.isNotEmpty()&&!inserted))
            error("Nebylo možné upravit všechny vybrané části textu.")
        val stream=PDStream(pdf)
        stream.createOutputStream(COSName.FLATE_DECODE).use{ContentStreamWriter(it).writeTokens(output)}
        p.setContents(stream)
    }
    private fun editText(x:Float,y:Float,erase:Boolean){
        val entry=textAt(x,y)?:run{toast("Na tomto místě nebyl nalezen upravitelný text");return}
        val rect=RectF(entry.x-2,entry.y-entry.h-3,entry.x+entry.w+2,entry.y+3)
        if(erase){
            textSelection=rect;panel.removeAllViews();panel.visibility=View.VISIBLE;navigation.visibility=View.GONE
            panel.addView(label("Odstranit text?").apply{textSize=19f;setTypeface(null,Typeface.BOLD)})
            panel.addView(small(entry.text).apply{maxLines=3;setPadding(0,dp(6),0,dp(6))})
            val actions=row();weighted(actions,button("Zrušit"){resetSelection()});weighted(actions,primary("Odstranit"){editTransaction{removeOriginal(entry)}});panel.addView(actions);canvasView.invalidate();return
        }
        textSheet("Upravit text",entry.text,rect,"Použít"){value->editTransaction{replaceOriginal(entry,value)}}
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
        val strokes=mutableListOf<MutableList<PointF>>()
        private val paint=Paint(3).apply{color=Color.BLACK;strokeWidth=dp(3).toFloat();strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;style=Paint.Style.STROKE}
        private var scale=1f;private var tx=0f;private var ty=0f
        private var previousOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        fun clearInk(){strokes.clear();scale=1f;tx=0f;ty=0f;invalidate()}
        override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){
            if(w<=0||h<=0)return
            val all=strokes.flatten()
            if(all.isEmpty()){scale=1f;tx=0f;ty=0f;return}
            val l=all.minOf{it.x};val r=all.maxOf{it.x};val t=all.minOf{it.y};val b=all.maxOf{it.y}
            val margin=dp(5).toFloat();val availableW=(w-2*margin).coerceAtLeast(1f);val availableH=(h-2*margin).coerceAtLeast(1f)
            scale=min(1f,min(availableW/(r-l).coerceAtLeast(1f),availableH/(b-t).coerceAtLeast(1f)))
            tx=margin-l*scale;ty=margin-t*scale
            invalidate()
        }
        override fun onDraw(c:Canvas){
            c.drawColor(Color.WHITE)
            for(line in strokes){val path=Path();line.forEachIndexed{i,p->val x=p.x*scale+tx;val y=p.y*scale+ty;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};c.drawPath(path,paint)}
        }
        override fun onTouchEvent(e:MotionEvent):Boolean{
            val p=PointF((e.x.coerceIn(0f,width.toFloat())-tx)/scale,(e.y.coerceIn(0f,height.toFloat())-ty)/scale)
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{previousOrientation=requestedOrientation;strokes.add(mutableListOf(p));requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LOCKED}
                MotionEvent.ACTION_MOVE->{strokes.lastOrNull()?.add(p)}
                MotionEvent.ACTION_UP->{strokes.lastOrNull()?.add(p);requestedOrientation=previousOrientation}
                MotionEvent.ACTION_CANCEL->{requestedOrientation=previousOrientation}
            }
            invalidate();return true
        }
    }
    private inner class PageView:View(this@MainActivity){
        private val paint=Paint(3);private var zoom=1f;private var panX=0f;private var panY=0f;private var downX=0f;private var downY=0f;private var lastX=0f;private var lastY=0f;private var moved=false;private var dragging=false;private var draftDragging=false;private var pinched=false
        private val bounds=RectF()
        private val scaler=ScaleGestureDetector(this@MainActivity,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(d:ScaleGestureDetector):Boolean{zoom=(zoom*d.scaleFactor).coerceIn(1f,5f);if(zoom==1f){panX=0f;panY=0f};pinched=true;invalidate();return true}})
        fun resetZoom(){zoom=1f;panX=0f;panY=0f}
        private fun geometry(){val fit=min((width-dp(12)).coerceAtLeast(1)/pw,(height-dp(12)).coerceAtLeast(1)/ph);val w=pw*fit*zoom;val h=ph*fit*zoom;panX=panX.coerceIn(-max(0f,(w-width)/2),max(0f,(w-width)/2));panY=panY.coerceIn(-max(0f,(h-height)/2),max(0f,(h-height)/2));bounds.set((width-w)/2+panX,(height-h)/2+panY,(width+w)/2+panX,(height+h)/2+panY)}
        private fun point(x:Float,y:Float)=PointF((x-bounds.left)/bounds.width()*pw,(y-bounds.top)/bounds.height()*ph)
        override fun onDraw(c:Canvas){
            val b=bmp?:return;geometry();paint.style=Paint.Style.FILL;paint.color=Color.WHITE;c.drawBitmap(b,null,bounds,paint)
            textSelection?.let{q->
                c.save();c.clipRect(bounds);c.translate(bounds.left,bounds.top);c.scale(bounds.width()/pw,bounds.height()/ph)
                paint.color=Color.argb(48,149,112,250);paint.style=Paint.Style.FILL;c.drawRect(q,paint);paint.color=accent;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f;c.drawRect(q,paint);c.restore()
            }
            draft?.let{d->
                c.save();c.clipRect(bounds);c.translate(bounds.left,bounds.top);c.scale(bounds.width()/pw,bounds.height()/ph)
                paint.color=Color.rgb(24,166,83);paint.style=Paint.Style.STROKE;paint.strokeWidth=1.2f;paint.pathEffect=DashPathEffect(floatArrayOf(5f,3f),0f)
                if(d.snapY)c.drawLine(0f,d.lineY?:d.y,pw,d.lineY?:d.y,paint)
                if(d.snapX)c.drawLine(d.x,0f,d.x,ph,paint)
                paint.pathEffect=null;paint.style=Paint.Style.FILL;paint.color=Color.BLACK;paint.textSize=d.size;paint.typeface=draftTypeface(d.fontName);paint.textAlign=Paint.Align.LEFT
                c.drawText(d.text.ifEmpty{"Aa"},d.x,d.y,paint);paint.typeface=Typeface.DEFAULT
                c.restore()
            }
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
                MotionEvent.ACTION_DOWN->{downX=e.x;downY=e.y;lastX=e.x;lastY=e.y;moved=false;pinched=false;dragging=mode=="sign"&&region!=null&&(if(signature==null)region!!.contains(p.x,p.y) else signRect().contains(p.x,p.y));draftDragging=mode=="add"&&draft?.let{RectF(draftBounds(it)).apply{inset(-8f,-8f)}.contains(p.x,p.y)}==true}
                MotionEvent.ACTION_POINTER_DOWN->{pinched=true;dragging=false;draftDragging=false}
                MotionEvent.ACTION_MOVE->{if(!scaler.isInProgress&&!pinched){if(hypot(e.x-downX,e.y-downY)>dp(6))moved=true;if(moved){if(draftDragging){val d=draft!!;val dx=(e.x-lastX)/bounds.width()*pw;val dy=(e.y-lastY)/bounds.height()*ph;adjustDraft(d.rawX+dx,d.rawY+dy)}else if(dragging){val r=region!!;val dx=(e.x-lastX)/bounds.width()*pw;val dy=(e.y-lastY)/bounds.height()*ph;val box=if(signature==null)RectF(r) else signRect();val mx=dx.coerceIn(-box.left,pw-box.right);val my=dy.coerceIn(-box.top,ph-box.bottom);r.offset(mx,my);this@MainActivity.baseline=if(signature==null)r.bottom else box.bottom+my+offset;detected=false}else if(zoom>1){panX+=e.x-lastX;panY+=e.y-lastY};invalidate()}};lastX=e.x;lastY=e.y}
                MotionEvent.ACTION_UP->{if(pinched)return true;if(moved&&dragging){if(signature!=null){showAdjust();return true};val r=region!!;val line=findLine(r.centerX(),r.bottom);if(line!=null&&abs(line.top-r.bottom)<12){r.offset(0f,line.top-r.bottom);this@MainActivity.baseline=r.bottom;detected=true};showSelection()}else if(!moved&&bounds.contains(e.x,e.y)){when(mode){"sign"->{if(region?.contains(p.x,p.y)==true&&signature==null)chooseOrDraw() else if(signature==null)chooseSign(p.x,p.y)};"add"->if(draft==null)addText(p.x,p.y) else adjustDraft(p.x,p.y);"edit"->editText(p.x,p.y,false);"erase"->editText(p.x,p.y,true)}}}
            };return true
        }
    }
    override fun onDestroy(){if(isFinishing)clearPendingExport();doc?.close();annotationFile?.delete();pendingUnlock?.delete();originalFile?.delete();bmp?.recycle();undo.forEach{it.delete()};redo.forEach{it.delete()};super.onDestroy()}
}


