package cz.genesis.pdf

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import org.junit.Assert.*
import org.junit.Test

class PdfTableLayoutTest {
    private fun page(doc:PDDocument,content:String):PDPage{
        val p=PDPage(PDRectangle(300f,300f));doc.addPage(p)
        val s=PDStream(doc)
        s.createOutputStream(COSName.FLATE_DECODE).use{it.write(content.trimIndent().toByteArray(Charsets.US_ASCII))}
        p.setContents(s);return p
    }
    private fun tokens(p:PDPage):List<Any>{
        val parser=PDFStreamParser(p);parser.parse();return parser.tokens
    }
    private fun ordinals(p:PDPage,name:String)=tokens(p).filterIsInstance<Operator>().mapIndexedNotNull{i,op->if(op.name==name)i else null}
    private fun args(p:PDPage,name:String,n:Int):List<List<Float>>{
        val t=tokens(p)
        return t.indices.filter{(t[it] as? Operator)?.name==name}.map{i->(i-n until i).map{(t[it] as COSNumber).floatValue()}}
    }
    @Test fun growRowAndMoveTextAndNextRow(){
        PDDocument().use{doc->
            val p=page(doc,"""
                q
                0.6 w
                20 180 260 40 re S
                20 140 260 40 re S
                150 140 m 150 220 l S
                20 179.5 260 1 re f
                BT 1 0 0 1 25 200 Tm (Alpha) Tj ET
                BT 1 0 0 1 25 160 Tm (Below) Tj ET
                Q
            """)
            val original=PdfTableLayout(p).cellAt(30f,98f)!!
            assertEquals(20f,original.left,.1f);assertEquals(150f,original.right,.1f)
            assertEquals(80f,original.top,.1f);assertEquals(120f,original.bottom,.1f)
            val text=ordinals(p,"Tj")
            PdfTableLayout(p).grow(doc,original.bottom,12f,listOf(
                PdfTableLayout.TextSpan(text[0],92f,100f,102f),
                PdfTableLayout.TextSpan(text[1],132f,140f,142f)
            ))
            val first=PdfTableLayout(p).cellAt(30f,98f)!!
            val second=PdfTableLayout(p).cellAt(30f,154f)!!
            assertEquals(132f,first.bottom,.1f);assertEquals(132f,second.top,.1f);assertEquals(172f,second.bottom,.1f)
            val rect=args(p,"re",4).last()
            assertEquals(167.5f,rect[1],.1f);assertEquals(1f,rect[3],.1f)
            val shifts=args(p,"cm",6)
            assertEquals(2,shifts.size);assertEquals(-12f,shifts.first()[5],.1f);assertEquals(12f,shifts.last()[5],.1f)
        }
    }
    @Test fun mixedTextObjectMovesAbsolutePositionOnly(){
        PDDocument().use{doc->
            val p=page(doc,"""
                BT
                1 0 0 1 25 200 Tm (Above) Tj
                1 0 0 1 25 160 Tm (Below) Tj
                ET
            """)
            val text=ordinals(p,"Tj")
            PdfTableLayout(p).grow(doc,120f,12f,listOf(
                PdfTableLayout.TextSpan(text[0],92f,100f,102f),
                PdfTableLayout.TextSpan(text[1],132f,140f,142f)
            ))
            val matrices=args(p,"Tm",6)
            assertEquals(200f,matrices[0][5],.1f);assertEquals(148f,matrices[1][5],.1f)
        }
    }
    @Test fun unsupportedCrossingCurveDoesNotChangePdf(){
        PDDocument().use{doc->
            val p=page(doc,"20 200 m 30 180 45 170 50 150 c S")
            val before=p.contents.use{it.readBytes()}
            try{PdfTableLayout(p).grow(doc,120f,12f,emptyList());fail("Expected refusal for crossing curved path")}
            catch(e:IllegalStateException){assertTrue(before.contentEquals(p.contents.use{it.readBytes()}))}
        }
    }
}
