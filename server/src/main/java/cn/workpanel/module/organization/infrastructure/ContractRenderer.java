package cn.workpanel.module.organization.infrastructure;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;
import java.io.*;
import java.util.*;

/** Both formats render the same immutable template/version snapshot. No implied signature. */
@Component
public class ContractRenderer {
    public record Files(byte[] docx,byte[] pdf){}
    public Files render(Map<String,Object> snapshot)throws IOException {
        var lines=new ArrayList<String>();
        lines.add("劳动合同");
        lines.add("模板："+snapshot.get("template_version")+"　版本："+snapshot.get("version"));
        lines.add(switch(String.valueOf(snapshot.get("status"))){
            case "DRAFT","VOID"->"草稿：未签署，不作为已签合同";
            case "READY_TO_SIGN"->"待签文本：未签署";
            default->"合同文本副本：签署证明以归档附件为准";
        });
        var fields=(Map<?,?>)snapshot.get("fields");
        String[][] labels={{"employer","一、用人单位"},{"employee","二、劳动者"},{"term","三、合同期限与试用约定"},
            {"work","四、工作内容及地点"},{"hours","五、工作时间与休假"},{"pay","六、劳动报酬"},
            {"benefits","七、社会保险与福利"},{"protection","八、劳动保护"},{"termination","九、变更、解除与争议处理"},{"additional","十、补充约定"}};
        for(var label:labels){lines.add(label[1]);Object raw=fields.get(label[0]);String text=raw instanceof String s&&!s.isBlank()?s:"【待填写】";
            lines.addAll(Arrays.asList(text.replace('\t',' ').split("\\R",-1)));}
        if(snapshot.get("starts_on")!=null)lines.add("开始日期："+snapshot.get("starts_on"));
        if(snapshot.get("ends_on")!=null)lines.add("结束日期："+snapshot.get("ends_on"));
        lines.add("甲方签字／盖章：________________　乙方签字：________________");
        lines.add("签署日期：________________");
        byte[] docx;
        try(var document=new XWPFDocument();var output=new ByteArrayOutputStream()){
            for(String line:lines){var run=document.createParagraph().createRun();run.setFontFamily("Noto Sans SC");run.setFontSize(11);run.setText(line);}
            document.write(output);docx=output.toByteArray();
        }
        try(var document=new PDDocument();var output=new ByteArrayOutputStream();var fontStream=ContractRenderer.class.getResourceAsStream("/contract-fonts/NotoSansSC.ttf")){
            if(fontStream==null)throw new IOException("Contract font unavailable");
            var font=PDType0Font.load(document,fontStream,true);
            var wrapped=new ArrayList<String>();
            for(String line:lines){StringBuilder current=new StringBuilder();float width=0;
                for(int cp:line.codePoints().toArray()){
                    String glyph=new String(Character.toChars(cp));float next=font.getStringWidth(glyph)*11/1000;
                    if(width+next>PDRectangle.A4.getWidth()-96&&current.length()>0){wrapped.add(current.toString());current.setLength(0);width=0;}
                    current.append(glyph);width+=next;
                }wrapped.add(current.toString());}
            for(int from=0;from<wrapped.size();from+=42){var page=new PDPage(PDRectangle.A4);document.addPage(page);
                try(var stream=new PDPageContentStream(document,page)){stream.beginText();stream.setFont(font,11);stream.newLineAtOffset(48,PDRectangle.A4.getHeight()-55);
                    for(int i=from;i<Math.min(from+42,wrapped.size());i++){if(i>from)stream.newLineAtOffset(0,-17);stream.showText(wrapped.get(i));}stream.endText();}}
            document.save(output);return new Files(docx,output.toByteArray());
        }
    }
}
