package cn.workpanel.module.organization.application;

import cn.workpanel.module.attachment.infrastructure.ObjectStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Generates DOCX and PDF from one immutable draft snapshot.
 * Supports company-confirmed OSS DOCX templates (falling back to bundled general template)
 * and multi-source Chinese font loading (local path -> OSS object cached in memory -> bundled classpath font).
 */
@Component
public class PoiPdfContractDocumentGenerator implements ContractDocumentGenerator {
    static final String FONT_RESOURCE = "/fonts/SourceHanSansCN-Normal.ttf";
    private static final long MAX_FONT_BYTES = 32L * 1024 * 1024;
    private static final Map<String, String> SECTION_LABELS = new LinkedHashMap<>();
    static {
        SECTION_LABELS.put("employer", "用人单位");
        SECTION_LABELS.put("employee", "员工姓名");
        SECTION_LABELS.put("term", "合同期限与试用约定");
        SECTION_LABELS.put("work", "工作内容及地点");
        SECTION_LABELS.put("hours", "工作时间与休假");
        SECTION_LABELS.put("pay", "劳动报酬");
        SECTION_LABELS.put("benefits", "社会保险与福利");
        SECTION_LABELS.put("protection", "劳动保护");
        SECTION_LABELS.put("termination", "变更、解除与争议处理");
        SECTION_LABELS.put("additional", "补充约定");
    }

    // 平顶山市人社局《劳动合同（通用）》原件；不以手写条款替代示范文本。
    public static final String TEMPLATE_VERSION = "general-pds-2020-b5de5d49";

    public static byte[] template() {
        try (var input = PoiPdfContractDocumentGenerator.class.getResourceAsStream("/contracts/general-pds-2020.docx")) {
            if (input == null) throw new IllegalStateException("合同模板缺失");
            return input.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("合同模板读取失败", e);
        }
    }

    private final ObjectStorage storage;
    private final String fontPath;
    private final String fontOssKey;
    private volatile byte[] cachedFontBytes;

    public PoiPdfContractDocumentGenerator() {
        this(null, "", "");
    }

    @Autowired
    public PoiPdfContractDocumentGenerator(
        ObjectStorage storage,
        @Value("${app.pdf-font-path:}") String fontPath,
        @Value("${app.pdf-font-oss-key:}") String fontOssKey
    ) {
        this.storage = storage;
        this.fontPath = fontPath == null ? "" : fontPath.strip();
        this.fontOssKey = fontOssKey == null ? "" : fontOssKey.strip();
    }

    @Override
    public GeneratedDocuments generate(Map<String, Object> draft) {
        return generate(draft, null);
    }

    @Override
    public GeneratedDocuments generate(Map<String, Object> draft, byte[] templateBytes) {
        String title = text(draft.get("title"));
        String employee = text(draft.get("employee_name"));
        String starts = date(draft.get("starts_on"));
        String ends = date(draft.get("ends_on"));
        Map<?, ?> fields = draft.get("fields") instanceof Map<?, ?> map ? map : Map.of();
        try {
            boolean custom = templateBytes != null && templateBytes.length > 0;
            var word = docx(title, employee, starts, ends, fields, custom ? templateBytes : template(), !custom);
            return new GeneratedDocuments(word, pdf(word));
        } catch (IOException e) {
            throw new IllegalStateException("合同文件生成失败", e);
        }
    }

    private byte[] docx(
        String title,
        String employee,
        String starts,
        String ends,
        Map<?, ?> fields,
        byte[] baseTemplate,
        boolean defaultTemplate
    ) throws IOException {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(baseTemplate));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (defaultTemplate && document.getParagraphs().size() > 9) {
                document.getParagraphs().get(8).createRun().setText(clean(fields.get("employer")));
                document.getParagraphs().get(9).createRun().setText(employee);
            }
            document.createParagraph().setPageBreak(true);
            paragraph(document, title + "（待签信息核对页）", 18, true, ParagraphAlignment.CENTER);
            paragraph(document, "员工：" + employee + "   合同期间：" + starts + " 至 " + ends, 10, false, ParagraphAlignment.CENTER);
            paragraph(document, "", 10, false, ParagraphAlignment.LEFT);
            for (var entry : SECTION_LABELS.entrySet()) {
                paragraph(document, entry.getValue(), 12, true, ParagraphAlignment.LEFT);
                paragraph(document, clean(fields.get(entry.getKey())), 10, false, ParagraphAlignment.LEFT);
            }
            document.write(out);
            return out.toByteArray();
        }
    }

    private static void paragraph(XWPFDocument document, String value, int size, boolean bold, ParagraphAlignment alignment) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setAlignment(alignment);
        XWPFRun run = paragraph.createRun();
        run.setBold(bold);
        run.setFontSize(size);
        run.setText(value == null ? "" : value);
    }

    private byte[] pdf(byte[] word) throws IOException {
        try (var source = new XWPFDocument(new ByteArrayInputStream(word));
             var document = new PDDocument();
             var out = new ByteArrayOutputStream()) {
            PDType0Font font = PDType0Font.load(document, new ByteArrayInputStream(fontBytes()), true);
            PdfCanvas canvas = new PdfCanvas(document, font);
            for (var paragraph : source.getParagraphs()) {
                if (paragraph.isPageBreak()) canvas.newPage();
                canvas.block(clean(paragraph.getText()), 10);
            }
            canvas.close();
            document.save(out);
            return out.toByteArray();
        }
    }

    private byte[] fontBytes() {
        byte[] cached = cachedFontBytes;
        if (cached != null) return cached;
        synchronized (this) {
            if (cachedFontBytes != null) return cachedFontBytes;
            byte[] loaded = null;
            if (!fontPath.isEmpty()) {
                Path local = Path.of(fontPath);
                if (Files.isRegularFile(local)) {
                    try {
                        loaded = Files.readAllBytes(local);
                    } catch (IOException ignored) {
                        // Fall back cleanly to OSS / classpath font.
                    }
                }
            }
            if (loaded == null && !fontOssKey.isEmpty() && storage != null) {
                try {
                    loaded = storage.get(storage.key(fontOssKey), MAX_FONT_BYTES);
                } catch (RuntimeException ignored) {
                    // Fall back cleanly to classpath font when OSS is unconfigured in offline tests.
                }
            }
            if (loaded == null || loaded.length == 0) {
                loaded = loadClasspathFont();
            }
            cachedFontBytes = loaded;
            return loaded;
        }
    }

    private static byte[] loadClasspathFont() {
        try (InputStream in = PoiPdfContractDocumentGenerator.class.getResourceAsStream(FONT_RESOURCE)) {
            if (in == null) throw new IllegalStateException("缺少合同 PDF 字体资源 " + FONT_RESOURCE);
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("无法读取合同 PDF 字体", e);
        }
    }

    private static final class PdfCanvas {
        private final PDDocument document;
        private final PDType0Font font;
        private final float margin = 56f;
        private final float width = PDRectangle.A4.getWidth() - margin * 2;
        private final float lineHeight = 17f;
        private PDPageContentStream content;
        private float y;

        PdfCanvas(PDDocument document, PDType0Font font) throws IOException {
            this.document = document;
            this.font = font;
            newPage();
        }

        private void newPage() throws IOException {
            if (content != null) content.close();
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            content = new PDPageContentStream(document, page);
            y = PDRectangle.A4.getHeight() - margin;
        }

        void block(String value, float size) throws IOException {
            for (String line : wrap(value, size)) write(line, size);
            y -= 6f;
        }

        private void write(String line, float size) throws IOException {
            if (y < margin + lineHeight) newPage();
            content.beginText();
            content.setFont(font, size);
            content.newLineAtOffset(margin, y);
            content.showText(line);
            content.endText();
            y -= lineHeight;
        }

        void close() throws IOException {
            if (content != null) content.close();
        }

        private List<String> wrap(String value, float size) throws IOException {
            var lines = new ArrayList<String>();
            for (String paragraph : (value == null ? "" : value).split("\n", -1)) {
                if (paragraph.isEmpty()) {
                    lines.add("");
                    continue;
                }
                var current = new StringBuilder();
                for (int offset = 0; offset < paragraph.length(); ) {
                    int cp = paragraph.codePointAt(offset);
                    String next = current + new String(Character.toChars(cp));
                    if (current.length() > 0 && font.getStringWidth(next) / 1000f * size > width) {
                        lines.add(current.toString());
                        current = new StringBuilder();
                    }
                    current.appendCodePoint(cp);
                    offset += Character.charCount(cp);
                }
                lines.add(current.toString());
            }
            return lines;
        }
    }

    private static String clean(Object value) {
        String text = text(value).replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ");
        StringBuilder result = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            if (cp == '\n' || cp >= 32) result.appendCodePoint(cp);
        });
        return result.toString();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).strip();
    }

    private static String date(Object value) {
        String text = text(value);
        return text.length() > 10 ? text.substring(0, 10) : text;
    }
}
