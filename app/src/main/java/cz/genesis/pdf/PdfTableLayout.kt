package cz.genesis.pdf

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import kotlin.math.*

/** A conservative editor for native, axis-aligned ruled tables. Coordinates are page points, top down. */
internal class PdfTableLayout(private val page: PDPage) {
    data class Cell(val left: Float, val top: Float, val right: Float, val bottom: Float)
    data class TextSpan(val operator: Int, val top: Float, val baseline: Float, val bottom: Float)
    private data class Pt(val x: Float, val y: Float)
    private data class Tx(val a:Float=1f,val b:Float=0f,val c:Float=0f,val d:Float=1f,val e:Float=0f,val f:Float=0f) {
        val straight get()=abs(b)<.0001f&&abs(c)<.0001f&&abs(a)>.0001f&&abs(d)>.0001f
        fun mult(n:Tx)=Tx(a*n.a+c*n.b,b*n.a+d*n.b,a*n.c+c*n.d,b*n.c+d*n.d,a*n.e+c*n.f+e,b*n.e+d*n.f+f)
    }
    private data class Ins(val ordinal:Int,val operator:Operator,val args:List<Any>,val tx:Tx)
    private data class Rule(val horizontal:Boolean,val at:Float,val lo:Float,val hi:Float)
    private data class Rect(val left:Float,val top:Float,val right:Float,val bottom:Float)
    private val crop=page.cropBox
    private val ops=read()
    private fun number(args:List<Any>, i:Int)=(args.getOrNull(i) as? COSNumber)?.floatValue()?:error("Neplatná geometrie PDF.")
    private fun point(tx:Tx,x:Float,y:Float)=Pt(tx.a*x+tx.c*y+tx.e-crop.lowerLeftX,crop.upperRightY-(tx.b*x+tx.d*y+tx.f))
    private fun read():List<Ins>{
        val parser=PDFStreamParser(page);parser.parse()
        val out=mutableListOf<Ins>();val args=mutableListOf<Any>();val stack=mutableListOf<Tx>()
        var tx=Tx()
        for(token in parser.tokens){
            if(token !is Operator){args.add(token);continue}
            val a=args.toList();args.clear()
            out.add(Ins(out.size,token,a,tx))
            when(token.name){
                "q"->stack.add(tx)
                "Q"->{if(stack.isEmpty())error("Neplatný stav PDF.");tx=stack.removeAt(stack.lastIndex)}
                "cm"->tx=tx.mult(Tx(number(a,0),number(a,1),number(a,2),number(a,3),number(a,4),number(a,5)))
            }
        }
        if(args.isNotEmpty()||stack.isNotEmpty())error("Neúplný obsah stránky.")
        return out
    }
    private fun rules():List<Rule>{
        val result=mutableListOf<Rule>();val lines=mutableListOf<Rule>();val rects=mutableListOf<Rect>()
        val pathPoints=mutableListOf<Pt>();var curved=false;var start:Pt?=null;var last:Pt?=null
        fun line(p:Pt,q:Pt){
            if(abs(p.y-q.y)<.8f&&abs(p.x-q.x)>3f)lines.add(Rule(true,(p.y+q.y)/2,min(p.x,q.x),max(p.x,q.x)))
            if(abs(p.x-q.x)<.8f&&abs(p.y-q.y)>3f)lines.add(Rule(false,(p.x+q.x)/2,min(p.y,q.y),max(p.y,q.y)))
        }
        fun finish(stroke:Boolean,fill:Boolean){
            if(stroke){result.addAll(lines);for(r in rects){
                result.add(Rule(true,r.top,r.left,r.right));result.add(Rule(true,r.bottom,r.left,r.right))
                result.add(Rule(false,r.left,r.top,r.bottom));result.add(Rule(false,r.right,r.top,r.bottom))
            }}
            if(fill){
                val filled=rects.toMutableList()
                if(!curved&&pathPoints.size>=4){
                    val p=Rect(pathPoints.minOf{it.x},pathPoints.minOf{it.y},pathPoints.maxOf{it.x},pathPoints.maxOf{it.y})
                    filled.add(p)
                }
                for(r in filled){
                    if(r.bottom-r.top in .05f..2.5f&&r.right-r.left>4f)result.add(Rule(true,(r.top+r.bottom)/2,r.left,r.right))
                    if(r.right-r.left in .05f..2.5f&&r.bottom-r.top>4f)result.add(Rule(false,(r.left+r.right)/2,r.top,r.bottom))
                }
            }
            lines.clear();rects.clear();pathPoints.clear();curved=false;start=null;last=null
        }
        for(op in ops){
            val a=op.args;val t=op.tx
            when(op.operator.name){
                "m"->{val p=point(t,number(a,0),number(a,1));start=p;last=p;pathPoints.add(p)}
                "l"->{val p=point(t,number(a,0),number(a,1));last?.let{line(it,p)};last=p;pathPoints.add(p)}
                "h"->{val s=start;val p=last;if(s!=null&&p!=null)line(p,s);last=s}
                "c","v","y"->{curved=true;last=point(t,number(a,a.size-2),number(a,a.size-1))}
                "re"->{if(t.straight){
                    val x=number(a,0);val y=number(a,1);val p=point(t,x,y);val q=point(t,x+number(a,2),y+number(a,3))
                    rects.add(Rect(min(p.x,q.x),min(p.y,q.y),max(p.x,q.x),max(p.y,q.y)))
                }}
                "S"->finish(true,false)
                "s"->{val s=start;val p=last;if(s!=null&&p!=null)line(p,s);finish(true,false)}
                "B","B*","b","b*"->finish(true,true)
                "f","F","f*"->finish(false,true)
                "n"->finish(false,false)
            }
        }
        return result.filter{it.at.isFinite()&&it.lo.isFinite()&&it.hi.isFinite()&&it.hi-it.lo>3f}
    }
    private fun covered(rules:List<Rule>,at:Float,lo:Float,hi:Float):Boolean{
        var end=lo
        for(r in rules.filter{abs(it.at-at)<=1.6f}.sortedBy{it.lo}){
            if(r.hi<end-2f)continue
            if(r.lo>end+2f)return false
            end=max(end,r.hi)
            if(end>=hi-2f)return true
        }
        return false
    }
    fun cellAt(x:Float,y:Float):Cell?{
        val all=rules();val v=all.filter{!it.horizontal};val h=all.filter{it.horizontal}
        val vv=v.filter{it.lo<=y+1f&&it.hi>=y-1f}
        val left=vv.filter{it.at<=x+1.25f}.maxOfOrNull{it.at}?:return null
        val right=vv.filter{it.at>x+3f}.minOfOrNull{it.at}?:return null
        if(right-left<12f)return null
        val horizontal=h.filter{covered(h,it.at,left,right)}
        val top=horizontal.filter{it.at<y-1f}.maxOfOrNull{it.at}?:return null
        val bottom=horizontal.filter{it.at>y+1f}.minOfOrNull{it.at}?:return null
        if(bottom-top<6f||!covered(v,left,top,bottom)||!covered(v,right,top,bottom))return null
        if(left< -2f||right>crop.width+2f||top< -2f||bottom>crop.height+2f)return null
        return Cell(left,top,right,bottom)
    }
    private fun fail():Nothing=error("Tuto tabulku nelze bezpečně roztáhnout. Původní dokument zůstal beze změny.")
    private fun below(y:Float,cut:Float)=y>=cut-.65f
    private fun textData(op:Ins):Boolean=op.args.any{a->
        when(a){
            is COSString->a.bytes.isNotEmpty()
            is COSArray->(0 until a.size()).any{(a.getObject(it) as? COSString)?.bytes?.isNotEmpty()==true}
            else->false
        }
    }
    /** Extend paths crossing a horizontal row boundary and move native objects below it.
     * Reject unknown positioning, crossing curves/images and unsupported text objects rather than corrupting the page. */
    fun grow(pdf:PDDocument,cut:Float,delta:Float,spans:List<TextSpan>){
        if(delta<=.1f)return
        if(!delta.isFinite()||cut<=0f||cut+delta>=crop.height||page.annotations.isNotEmpty())fail()
        val positions=spans.groupBy{it.operator}
        val before=mutableMapOf<Int,Float>();val after=mutableMapOf<Int,Float>();val tmMoves=mutableSetOf<Int>()
        val textShows=setOf("Tj","TJ","'","\"")
        fun side(op:Ins):Int{
            if(op.operator.name !in textShows)return 0
            val runs=positions[op.ordinal].orEmpty()
            if(runs.isEmpty())return if(textData(op))fail() else 0
            if(runs.any{it.top<cut-.65f&&it.bottom>cut+.65f})fail()
            val above=runs.any{!below(it.baseline,cut)};val lower=runs.any{below(it.baseline,cut)}
            if(above&&lower)fail()
            return if(lower)2 else 1
        }
        var bt=-1
        for(i in ops.indices){
            val op=ops[i]
            when(op.operator.name){
                "BT"->{if(bt>=0)fail();bt=i}
                "ET"->{
                    if(bt<0)fail()
                    val block=ops.subList(bt+1,i)
                    val sides=block.map{side(it)}.filter{it!=0}.toSet()
                    if(2 in sides){
                        val tx=ops[bt].tx
                        if(!tx.straight||block.any{it.operator.name in setOf("cm","q","Q")})fail()
                        if(1 !in sides){before[bt]=-delta/tx.d;after[i]=delta/tx.d}
                        else{
                            var start=-1;var group=mutableSetOf<Int>()
                            fun finish(){
                                if(2 in group){if(1 in group||start<0)fail();tmMoves.add(start)}
                                group=mutableSetOf()
                            }
                            for(b in block){
                                if(b.operator.name=="Tm"){finish();start=b.ordinal}
                                val s=side(b);if(s!=0)group.add(s)
                            }
                            finish()
                        }
                    }
                    bt=-1
                }
                else->if(op.operator.name in textShows&&bt<0)fail()
            }
        }
        if(bt>=0)fail()
        // Filled hairlines crossing the cut must move as a unit, not become a thick bar.
        val bandMoves=mutableMapOf<Int,Boolean>()
        val bandOps=mutableListOf<Int>();val bandPts=mutableListOf<Pt>();var simpleBand=true
        for(op in ops){
            val a=op.args
            when(op.operator.name){
                "m","l"->{bandOps.add(op.ordinal);bandPts.add(point(op.tx,number(a,0),number(a,1)))}
                "c","v","y","re"->simpleBand=false
                "S","s","B","B*","b","b*","f","F","f*","n"->{
                    if(simpleBand&&bandPts.size>=2){
                        val top=bandPts.minOf{it.y};val bottom=bandPts.maxOf{it.y}
                        if(bottom-top<=2.5f&&bandPts.maxOf{it.x}-bandPts.minOf{it.x}>4f){
                            val shift=below((top+bottom)/2,cut);bandOps.forEach{bandMoves[it]=shift}
                        }
                    }
                    bandOps.clear();bandPts.clear();simpleBand=true
                }
            }
        }
        val output=mutableListOf<Any>()
        fun move(y:Float,tx:Tx,band:Boolean?=null)=if(band?:below(point(tx,0f,y).y,cut))y-delta/tx.d else y
        fun emitShift(y:Float){
            output.add(COSInteger.ONE);output.add(COSInteger.ZERO);output.add(COSInteger.ZERO);output.add(COSInteger.ONE);output.add(COSInteger.ZERO);output.add(COSFloat(y))
            output.add(Operator.getOperator("cm"))
        }
        var start:Pt?=null;var last:Pt?=null
        fun straightEdge(p:Pt,q:Pt){if(below(p.y,cut)!=below(q.y,cut)&&abs(p.x-q.x)>1f)fail()}
        for(op in ops){
            val name=op.operator.name;val tx=op.tx;val a=op.args.toMutableList()
            before[op.ordinal]?.let{emitShift(it)}
            when(name){
                "m","l"->{
                    if(!tx.straight)fail()
                    val p=point(tx,number(a,0),number(a,1))
                    val band=bandMoves[op.ordinal]
                    if(name=="m")start=p else if(band==null)last?.let{straightEdge(it,p)}
                    last=p;a[1]=COSFloat(move(number(a,1),tx,band))
                }
                "h"->{val s=start;val p=last;if(s!=null&&p!=null&&abs(p.y-s.y)>2.5f)straightEdge(p,s);last=s}
                "re"->{
                    if(!tx.straight)fail()
                    val y=number(a,1);val h=number(a,3)
                    val horizontal=abs(h*tx.d)<=2.5f&&abs(number(a,2)*tx.a)>4f
                    val band=if(horizontal)below(point(tx,0f,y+h/2).y,cut) else null
                    val ny=move(y,tx,band);val end=move(y+h,tx,band)
                    a[1]=COSFloat(ny);a[3]=COSFloat(end-ny)
                    start=null;last=null
                }
                "c","v","y"->{
                    if(!tx.straight)fail()
                    val pts=(a.indices step 2).map{point(tx,number(a,it),number(a,it+1))}
                    val prev=last?:fail()
                    if((pts+prev).any{below(it.y,cut)}&&(pts+prev).any{!below(it.y,cut)})fail()
                    for(j in 1 until a.size step 2)a[j]=COSFloat(move(number(a,j),tx))
                    last=pts.last()
                }
                "S","s","B","B*","b","b*","f","F","f*","n"->{start=null;last=null}
                "Tm"->if(op.ordinal in tmMoves){if(!tx.straight)fail();a[5]=COSFloat(number(a,5)-delta/tx.d)}
                "Do"->{
                    // Images and forms outside the edited row can be shifted intact.
                    val resource=a.getOrNull(0) as? COSName?:fail()
                    val obj=page.resources?.getXObject(resource)
                    if(!tx.straight)fail()
                    val points=when(obj){
                        is PDImageXObject->listOf(point(tx,0f,0f),point(tx,1f,1f))
                        is PDFormXObject->{
                            val b=obj.getBBox()?:fail();val m=obj.getMatrix()
                            val composed=tx.mult(Tx(m.getScaleX(),m.getShearY(),m.getShearX(),m.getScaleY(),m.getTranslateX(),m.getTranslateY()))
                            listOf(point(composed,b.lowerLeftX,b.lowerLeftY),point(composed,b.upperRightX,b.lowerLeftY),
                                point(composed,b.lowerLeftX,b.upperRightY),point(composed,b.upperRightX,b.upperRightY))
                        }
                        else->fail()
                    }
                    if(points.any{below(it.y,cut)}&&points.any{!below(it.y,cut)})fail()
                    if(points.all{below(it.y,cut)}){
                        emitShift(-delta/tx.d);output.addAll(a);output.add(op.operator);emitShift(delta/tx.d);continue
                    }
                }
                "BI","sh"->fail()
            }
            output.addAll(a);output.add(op.operator)
            after[op.ordinal]?.let{emitShift(it)}
        }
        val stream=PDStream(pdf)
        stream.createOutputStream(COSName.FLATE_DECODE).use{ContentStreamWriter(it).writeTokens(output)}
        page.setContents(stream)
    }
}
