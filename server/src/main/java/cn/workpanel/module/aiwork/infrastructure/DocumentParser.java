package cn.workpanel.module.aiwork.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.shared.application.AiFilePolicy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.xwpf.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;

/** 独立受限 JVM 入口；不启动 Spring，不读取服务器配置和凭据，不执行公式、宏或链接。 */
public final class DocumentParser {
    private DocumentParser(){}
    public static void main(String[] args){
        try{
            if(args.length<2||args.length>3)System.exit(2);
            var result=parse(Files.readAllBytes(Path.of(args[0])),Path.of(args[1]).getParent(),args.length==3?args[2]:"");
            Files.writeString(Path.of(args[1]),new ObjectMapper().writeValueAsString(result));
        }catch(Throwable error){
            // 仅持久白名单错误码，不输出文件内容、路径或第三方异常。
            String code=error instanceof ApiError api?api.code:error instanceof InvalidPasswordException?"FILE_ENCRYPTED":"FILE_UNREADABLE";
            try{Files.writeString(Path.of(args[1]),new ObjectMapper().writeValueAsString(Map.of("errorCode",code)));}catch(Exception ignored){}
            System.exit(3);
        }
    }
    static Map<String,Object> parse(byte[] bytes,Path folder)throws Exception{
        return parse(bytes,folder,"");
    }
    static Map<String,Object> parse(byte[] bytes,Path folder,String mode)throws Exception{
        boolean contract=!mode.isEmpty(),check=mode.equals("check");
        AiFilePolicy.size(bytes.length);var parts=new ArrayList<Map<String,Object>>();var scanned=new ArrayList<String>();boolean uncertain=false;String type;
        String signature=AiFilePolicy.signature(bytes);
        if(signature.equals("PDF")){
            type="PDF";try(var pdf=Loader.loadPDF(bytes)){if(pdf.isEncrypted())throw AiFilePolicy.error("FILE_ENCRYPTED");if(pdf.getNumberOfPages()>AiFilePolicy.PDF_PAGES)throw AiFilePolicy.error("FILE_LIMIT");safePdf(pdf.getDocumentCatalog().getCOSObject(),Collections.newSetFromMap(new IdentityHashMap<>()));for(int i=1;i<=pdf.getNumberOfPages();i++){
                if(check)break;
                var stripper=new PDFTextStripper();stripper.setSortByPosition(contract);stripper.setStartPage(i);stripper.setEndPage(i);String text=stripper.getText(pdf).trim();
                if(contract&&pdf.getNumberOfPages()>15&&i>6&&i<=pdf.getNumberOfPages()-3
                    &&!java.util.regex.Pattern.compile("乙方|期限|签字|岗位|报酬|身份证|住址|电话|职责|工作内容").matcher(text).find())continue;
                if(text.isBlank()||contract&&needsOcr(text)){
                    // 渲染尺寸有界，扫描页再交给相同 OCR 适配器，保留页码。
                    var page=pdf.getPage(i-1).getCropBox();if(page.getWidth()<=0||page.getHeight()<=0)throw new IOException();float dpi=Math.min(contract?200f:144f,(float)Math.sqrt(AiFilePolicy.RENDER_PIXELS/(double)(page.getWidth()*page.getHeight()))*72f);
                    var image=new PDFRenderer(pdf).renderImageWithDPI(i-1,dpi);String name="page-"+i+".png";javax.imageio.ImageIO.write(image,"png",folder.resolve(name).toFile());image.flush();scanned.add(name);
                }else add(parts,part("第"+i+"页",text));
            }if(pdf.getSignatureDictionaries().size()>0){uncertain=true;parts.add(Map.of("locator","签章","text","签章真实性需要人工核对","unverifiable",true));}}
        }else if(signature.equals("OOXML")){
            var entries=zip(bytes);
            if(entries.contains("word/document.xml")&&entries.contains("xl/workbook.xml"))throw AiFilePolicy.error("FILE_TYPE_MISMATCH");
            if(!entries.contains("[Content_Types].xml")||!entries.contains("_rels/.rels"))throw new IOException();
            if(entries.contains("word/document.xml")){
                type="DOCX";
                if(!check)try(var doc=new XWPFDocument(new ByteArrayInputStream(bytes))){
                    if(contract){
                        for(var h:doc.getHeaderList())add(parts,part("页眉",body(h.getBodyElements())));
                        for(var element:doc.getBodyElements())add(parts,part("正文"+parts.size(),body(List.of(element))));
                        for(var f:doc.getFooterList())add(parts,part("页脚",body(f.getBodyElements())));
                    }else{
                        int i=0;for(var p:doc.getParagraphs())add(parts,part("段落"+(++i),p.getText()));for(var table:doc.getTables())for(var row:table.getRows())for(var cell:row.getTableCells())add(parts,part("表格"+(++i),cell.getText()));
                    }
                }
            }else if(entries.contains("xl/workbook.xml")){
                if(contract)throw AiFilePolicy.error("FILE_TYPE_MISMATCH");
                type="XLSX";try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))){int count=0;var format=new DataFormatter(Locale.CHINA);for(var sheet:book)for(var row:sheet)for(var cell:row){if(++count>AiFilePolicy.CELLS)throw AiFilePolicy.error("FILE_LIMIT");boolean formula=cell.getCellType()==CellType.FORMULA;uncertain|=formula;add(parts,Map.of("locator",sheet.getSheetName()+"!"+cell.getAddress(),"text",formula?"公式需要人工核对":format.formatCellValue(cell),"unverifiable",formula));}}
            }else throw new IOException("format");
        }else throw AiFilePolicy.error("UNSUPPORTED_FILE");
        if(parts.size()>AiFilePolicy.PARTS||parts.stream().mapToLong(p->Db.str(p,"text").length()).sum()>AiFilePolicy.TEXT_CHARS)throw AiFilePolicy.error("FILE_LIMIT");
        return Map.of("type",type,"parts",parts,"scanned",scanned,"unverifiable",uncertain);
    }
    static boolean needsOcr(String text){
        long valid=text.codePoints().filter(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN
            ||c>='A'&&c<='Z'||c>='a'&&c<='z').count();
        long bad=text.codePoints().filter(c->c==0xfffd||Character.getType(c)==Character.PRIVATE_USE).count();
        return valid<40||bad>text.codePointCount(0,text.length())*.15;
    }
    private static String body(List<IBodyElement> elements){
        var text=new StringJoiner("\n");
        for(var element:elements){
            if(element instanceof XWPFParagraph p)text.add(p.getText());
            if(element instanceof XWPFTable table){
                boolean first=true;
                for(var row:table.getRows()){
                    var cells=new ArrayList<String>();
                    for(var cell:row.getTableCells()){
                        cells.add(body(cell.getBodyElements()).replace("|","\\|").replace("\n"," / "));
                        var properties=cell.getCTTc().getTcPr();
                        if(properties!=null&&properties.isSetGridSpan()){
                            int span=properties.getGridSpan().getVal().intValueExact();
                            if(span<1||span>256)throw AiFilePolicy.error("FILE_LIMIT");
                            cells.addAll(Collections.nCopies(span-1,""));
                        }
                    }
                    text.add("| "+String.join(" | ",cells)+" |");
                    if(first)text.add("|"+" --- |".repeat(cells.size()));
                    first=false;
                }
            }
        }
        return text.toString();
    }
    private static Map<String,Object> part(String where,String text){return Map.of("locator",where,"text",text,"unverifiable",false);}
    private static void add(List<Map<String,Object>> parts,Map<String,Object> part){if(parts.size()>=AiFilePolicy.PARTS||Db.str(part,"text").length()>AiFilePolicy.TEXT_CHARS)throw AiFilePolicy.error("FILE_LIMIT");parts.add(part);}
    private static void safePdf(COSBase object,Set<COSBase> seen){
        if(object==null||!seen.add(object))return;if(seen.size()>200000)throw AiFilePolicy.error("FILE_LIMIT");
        if(object instanceof COSObject ref)safePdf(ref.getObject(),seen);
        else if(object instanceof COSArray array)for(var item:array)safePdf(item,seen);
        else if(object instanceof COSDictionary dictionary){
            for(var key:dictionary.keySet()){
                if(Set.of("JS","JavaScript","AA","EmbeddedFiles","RichMedia","XFA").contains(key.getName())
                    ||key.getName().equals("OpenAction")&&!initialPageView(dictionary.getDictionaryObject(key)))throw AiFilePolicy.error("FILE_UNSAFE");
                safePdf(dictionary.getItem(key),seen);
            }
            if(Set.of("JavaScript","Launch","SubmitForm","ImportData","GoToR","URI").contains(dictionary.getNameAsString(COSName.S,"")))throw AiFilePolicy.error("FILE_UNSAFE");
        }
    }
    /** LibreOffice writes a page destination, not executable code, as the initial view. */
    private static boolean initialPageView(COSBase value){
        if(!(value instanceof COSArray destination)||destination.size()<2||destination.size()>6
            ||!(destination.getObject(0) instanceof COSDictionary page)
            ||!"Page".equals(page.getNameAsString(COSName.TYPE))
            ||!(destination.getObject(1) instanceof COSName mode))return false;
        int size=switch(mode.getName()){
            case "XYZ"->5;case "Fit","FitB"->2;case "FitH","FitV","FitBH","FitBV"->3;case "FitR"->6;default->-1;
        };
        if(destination.size()!=size)return false;
        for(int i=2;i<size;i++){
            COSBase coordinate=destination.getObject(i);
            if(coordinate!=null&&!(coordinate instanceof COSNumber)&&coordinate!=COSNull.NULL)return false;
        }
        return true;
    }
    private static Set<String> zip(byte[] bytes)throws IOException{
        var names=new HashSet<String>();long total=0;try(var in=new ZipInputStream(new ByteArrayInputStream(bytes))){ZipEntry e;byte[] buffer=new byte[8192];while((e=in.getNextEntry())!=null){String name=e.getName(),lower=name.toLowerCase(Locale.ROOT);
            if(names.size()>=AiFilePolicy.ZIP_ENTRIES)throw AiFilePolicy.error("FILE_LIMIT");
            if(!names.add(name)||name.contains("..")||name.contains("\\")||name.startsWith("/")||name.contains(":"))throw AiFilePolicy.error("FILE_UNSAFE");
            if(lower.matches(".*(vbaproject|/embeddings/|/activex/|/externallinks/|\\.exe$|\\.dll$|\\.js$|\\.vbs$|\\.ps1$|\\.bat$|\\.cmd$|\\.html?$).*"))throw AiFilePolicy.error("FILE_UNSAFE");
            ByteArrayOutputStream xml=lower.endsWith(".rels")||lower.endsWith(".xml")?new ByteArrayOutputStream():null;
            int n;while((n=in.read(buffer))!=-1){total+=n;if(total>AiFilePolicy.EXPANDED_BYTES)throw AiFilePolicy.error("FILE_LIMIT");if(xml!=null){if(xml.size()+n>32*1024*1024)throw AiFilePolicy.error("FILE_LIMIT");xml.write(buffer,0,n);}}
            if(xml!=null)safeXml(xml.toByteArray());
        }}return names;
    }
    private static void safeXml(byte[] bytes)throws IOException{
        var factory=XMLInputFactory.newFactory();factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);factory.setProperty("javax.xml.stream.isSupportingExternalEntities",false);factory.setXMLResolver((publicId,systemId,base,namespace)->{throw new XMLStreamException();});
        try{var xml=factory.createXMLStreamReader(new ByteArrayInputStream(bytes));try{while(xml.hasNext()){int event=xml.next();if(event==XMLStreamConstants.DTD||event==XMLStreamConstants.ENTITY_REFERENCE)throw AiFilePolicy.error("FILE_UNSAFE");if(event==XMLStreamConstants.START_ELEMENT)for(int i=0;i<xml.getAttributeCount();i++){String value=xml.getAttributeValue(i);if("TargetMode".equals(xml.getAttributeLocalName(i))&&"External".equalsIgnoreCase(value)||value.toLowerCase(Locale.ROOT).contains("macroenabled")||value.toLowerCase(Locale.ROOT).contains("vbaproject"))throw AiFilePolicy.error("FILE_UNSAFE");}}}finally{xml.close();}}catch(XMLStreamException e){throw new IOException();}
    }
}
