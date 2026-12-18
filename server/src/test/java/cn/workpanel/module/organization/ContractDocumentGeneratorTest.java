package cn.workpanel.module.organization;

import cn.workpanel.module.organization.application.PoiPdfContractDocumentGenerator;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContractDocumentGeneratorTest {
    @Test void rendersTheSameChineseSnapshotToDocxAndPdf() throws Exception {
        var fields = new LinkedHashMap<String,String>();
        fields.put("employer", "组织测试有限公司");
        fields.put("employee", "张三");
        fields.put("term", "固定期限三年，试用期三个月");
        fields.put("work", "运营与客户服务");
        fields.put("hours", "标准工时");
        fields.put("pay", "月度劳动报酬");
        fields.put("benefits", "依法缴纳社会保险");
        fields.put("protection", "提供必要劳动保护");
        fields.put("termination", "按法律规定解除");
        fields.put("additional", "保密与竞业约定");
        var draft = new LinkedHashMap<String,Object>();
        draft.put("title", "劳动合同");
        draft.put("employee_name", "张三");
        draft.put("starts_on", "2026-12-01");
        draft.put("ends_on", "2029-11-30");
        draft.put("fields", fields);
        var generated = new PoiPdfContractDocumentGenerator().generate(draft);

        try (var document = new XWPFDocument(new ByteArrayInputStream(generated.docx()))) {
            String text = document.getParagraphs().stream().map(p -> p.getText()).reduce("", (a, b) -> a + "\n" + b);
            assertTrue(text.contains("劳动合同"));
            assertTrue(text.contains("组织测试有限公司"));
            assertTrue(text.contains("保密与竞业约定"));
        }
        try (var document = Loader.loadPDF(generated.pdf())) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("劳动合同"));
            assertTrue(text.contains("张三"));
            assertTrue(text.contains("依法缴纳社会保险"));
        }
    }
    @Test void supportsCustomTemplateAndOssFontSourceWithFallback() throws Exception {
        byte[] customTemplate;
        try (var doc = new XWPFDocument(); var out = new java.io.ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("企业定制条款标题");
            doc.write(out);
            customTemplate = out.toByteArray();
        }
        var storage = new cn.workpanel.module.attachment.StorageTestConfiguration.MemoryStorage() {
            String loadedKey;
            @Override public byte[] get(String key, long max) {
                var bytes = super.get(key, max);
                loadedKey = key;
                return bytes;
            }
        };
        String font = "fonts/SourceHanSansCN-Normal.ttf";
        try (var input = getClass().getClassLoader().getResourceAsStream(font)) {
            storage.objects.put("workpanel/" + font, input.readAllBytes());
        }
        var generator = new PoiPdfContractDocumentGenerator(storage, "", font);
        var draft = new LinkedHashMap<String,Object>();
        draft.put("title", "定制合同");
        draft.put("employee_name", "李四");
        draft.put("starts_on", "2026-12-01");
        draft.put("ends_on", "2027-11-30");
        draft.put("fields", Map.of("employer", "企业甲", "employee", "李四"));
        var generated = generator.generate(draft, customTemplate);
        assertEquals("workpanel/" + font, storage.loadedKey);
        try (var document = new XWPFDocument(new ByteArrayInputStream(generated.docx()))) {
            String text = document.getParagraphs().stream().map(p -> p.getText()).reduce("", (a, b) -> a + "\n" + b);
            assertTrue(text.contains("企业定制条款标题"));
            assertTrue(text.contains("企业甲"));
        }
        try (var document = Loader.loadPDF(generated.pdf())) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("定制合同"));
            assertTrue(text.contains("李四"));
        }
    }
}
