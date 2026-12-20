package cn.workpanel.module.attachment;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.module.attachment.application.AttachmentApplicationService;
import cn.workpanel.module.attachment.application.AttachmentPreviewService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 跟进附件应用内预览：格式识别、内容结构和越权读取传播。 */
class AttachmentPreviewServiceTest {
    private final AttachmentApplicationService attachments = mock(AttachmentApplicationService.class);
    private final AttachmentPreviewService service = new AttachmentPreviewService(attachments);
    private final Actor actor = new Actor("u1", "c1", "EMPLOYEE", "", "", false, false, false, "ACTIVE");

    private void file(String filename, String contentType, byte[] bytes) {
        var row = new HashMap<String, Object>();
        row.put("filename", filename);
        row.put("content_type", contentType);
        row.put("data", bytes);
        when(attachments.read(eq(actor), any())).thenReturn(row);
    }

    private static byte[] png() throws Exception {
        var image = new BufferedImage(24, 16, BufferedImage.TYPE_INT_RGB);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static byte[] pdf() throws Exception {
        try (var document = new PDDocument()) {
            var page = new PDPage();
            document.addPage(page);
            try (var stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(40, 700);
                stream.showText("contract preview");
                stream.endText();
            }
            var out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] docx() throws Exception {
        try (var document = new XWPFDocument()) {
            var paragraph = document.createParagraph();
            paragraph.createRun().setText("Word 合同正文");
            var table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("字段");
            table.getRow(0).getCell(1).setText("值");
            table.getRow(1).getCell(0).setText("姓名");
            table.getRow(1).getCell(1).setText("张三");
            var out = new ByteArrayOutputStream();
            document.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] xlsx() throws Exception {
        try (Workbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("客户");
            var row = sheet.createRow(0);
            row.createCell(0).setCellValue("姓名");
            row.createCell(1).setCellValue("金额");
            var next = sheet.createRow(1);
            next.createCell(0).setCellValue("张三");
            next.createCell(1).setCellValue(128.5);
            var out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void previewsImagePdfWordSheetAndText() throws Exception {
        file("photo.png", "image/png", png());
        var image = service.preview(actor, "a1");
        assertEquals(true, image.get("previewAvailable"));
        assertEquals("IMAGE", image.get("kind"));
        var imagePages = (List<Map<String, Object>>) image.get("pages");
        assertTrue(imagePages.getFirst().get("image").toString().startsWith("data:image/png;base64,"));

        file("contract.pdf", "application/pdf", pdf());
        var pdf = service.preview(actor, "a2");
        assertEquals("PDF", pdf.get("kind"));
        assertEquals(1, pdf.get("totalPages"));
        var pages = (List<Map<String, Object>>) pdf.get("pages");
        assertEquals(1, pages.size());
        assertTrue(pages.getFirst().get("image").toString().startsWith("data:image/jpeg;base64,"));

        file("note.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx());
        var word = service.preview(actor, "a3");
        assertEquals("WORD", word.get("kind"));
        var blocks = (List<Map<String, Object>>) word.get("blocks");
        assertTrue(blocks.stream().anyMatch(block -> "table".equals(block.get("type"))));
        assertTrue(blocks.stream().anyMatch(block -> "paragraph".equals(block.get("type"))));

        file("list.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx());
        var sheet = service.preview(actor, "a4");
        assertEquals("SHEET", sheet.get("kind"));
        var sheets = (List<Map<String, Object>>) sheet.get("sheets");
        assertEquals("客户", sheets.getFirst().get("name"));
        assertEquals(List.of(List.of("姓名", "金额"), List.of("张三", "128.5")), sheets.getFirst().get("rows"));

        file("readme.txt", "text/plain", "第一行\n第二行".getBytes(StandardCharsets.UTF_8));
        var text = service.preview(actor, "a5");
        assertEquals("TEXT", text.get("kind"));
        assertEquals("第一行\n第二行", text.get("text"));
    }

    @Test
    void unsupportedFormatFallsBackToDownloadAndAuthorizationErrorPropagates() throws Exception {
        file("archive.zip", "application/zip", new byte[]{1, 2, 3});
        var result = service.preview(actor, "a6");
        assertEquals(false, result.get("previewAvailable"));
        assertEquals("FILE", result.get("kind"));
        assertTrue(result.get("message").toString().contains("下载"));

        when(attachments.read(eq(actor), eq("denied"))).thenThrow(ApiError.forbidden());
        var error = assertThrows(ApiError.class, () -> service.preview(actor, "denied"));
        assertEquals(403, error.status);
    }

    @Test
    void rendersUnembeddedChinesePdfWithBundledFallbackFont() throws Exception {
        byte[] source;
        try (var in = AttachmentPreviewServiceTest.class.getResourceAsStream("/unembedded-cjk.pdf")) {
            assertNotNull(in);
            source = in.readAllBytes();
        }
        file("劳动合同.pdf", "application/pdf", source);
        var result = service.preview(actor, "cjk");
        assertEquals(true, result.get("previewAvailable"));
        assertEquals("PDF", result.get("kind"));
        var pages = (List<Map<String, Object>>) result.get("pages");
        assertEquals(1, pages.size());
        String data = pages.getFirst().get("image").toString();
        byte[] jpeg = Base64.getDecoder().decode(data.substring(data.indexOf(',') + 1));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
        assertNotNull(image);
        int dark = 0;
        for (int y = 0; y < Math.min(image.getHeight(), 500); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                if (((rgb >> 16) & 255) < 100 && ((rgb >> 8) & 255) < 100 && (rgb & 255) < 100) dark++;
            }
        }
        assertTrue(dark > 500, "Chinese fallback glyphs should render, dark pixels=" + dark);
    }
}
