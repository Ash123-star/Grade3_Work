package cn.workpanel.module.attachment.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Db;
import cn.workpanel.shared.application.AiFilePolicy;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 跟进附件应用内预览；复用下载授权，按格式生成页面图片或有界结构化文本。 */
@Service
public class AttachmentPreviewService {
    private static final int MAX_PDF_PAGES = 16;
    private static final int MAX_DOC_BLOCKS = 500;
    private static final int MAX_SHEET_ROWS = 200;
    private static final int MAX_SHEET_COLS = 30;
    private static final int MAX_TEXT = 30000;
    private final AttachmentApplicationService attachments;

    public AttachmentPreviewService(AttachmentApplicationService attachments) {
        this.attachments = attachments;
    }

    public Map<String,Object> preview(Actor actor, String id) {
        var file = attachments.read(actor, id);
        byte[] bytes = (byte[]) file.get("data");
        String name = Db.str(file, "filename");
        String contentType = Db.str(file, "content_type").toLowerCase(Locale.ROOT);
        String lower = name.toLowerCase(Locale.ROOT);
        var result = new LinkedHashMap<String,Object>();
        result.put("id", id);
        result.put("filename", name);
        result.put("contentType", contentType);
        result.put("sizeBytes", (long) bytes.length);
        if ("PDF".equals(AiFilePolicy.signature(bytes)) || lower.endsWith(".pdf") || contentType.equals("application/pdf"))
            return pdf(result, bytes);
        if (contentType.matches("image/(png|jpeg|jpg|webp|gif)") || lower.matches(".*\\.(png|jpe?g|webp|gif)$"))
            return image(result, bytes, contentType);
        if (lower.endsWith(".docx") || contentType.contains("wordprocessingml"))
            return word(result, bytes);
        if (lower.endsWith(".xlsx") || contentType.contains("spreadsheetml"))
            return sheet(result, bytes);
        if (contentType.startsWith("text/") || lower.matches(".*\\.(txt|csv|md|json)$"))
            return text(result, bytes);
        return unavailable(result, "该文件格式暂不支持应用内预览，可下载到本地查看");
    }

    private Map<String,Object> pdf(Map<String,Object> result, byte[] bytes) {
        PreviewFontMapper.install();
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.isEncrypted()) return unavailable(result, "文件已加密，请下载后查看");
            int total = document.getNumberOfPages();
            int limit = Math.min(total, MAX_PDF_PAGES);
            if (limit < 1) return unavailable(result, "文件没有可预览页面");
            var pages = new ArrayList<Map<String,Object>>();
            var renderer = new PDFRenderer(document);
            for (int i = 0; i < limit; i++) {
                var box = document.getPage(i).getCropBox();
                double widthPoints = Math.max(1, box.getWidth());
                float dpi = (float) Math.max(72, Math.min(150, 1200d * 72d / widthPoints));
                BufferedImage image = renderer.renderImageWithDPI(i, dpi, ImageType.RGB);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(image, "jpeg", out);
                var page = new LinkedHashMap<String,Object>();
                page.put("page", i + 1);
                page.put("width", image.getWidth());
                page.put("height", image.getHeight());
                page.put("image", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(out.toByteArray()));
                pages.add(page);
                image.flush();
            }
            result.put("previewAvailable", true);
            result.put("kind", "PDF");
            result.put("pages", pages);
            result.put("totalPages", total);
            result.put("truncated", total > limit);
            if (total > limit) result.put("notice", "仅显示前 " + limit + " 页，下载后可查看完整文件");
            return result;
        } catch (Exception e) {
            return unavailable(result, "PDF 暂时无法预览，可下载到本地查看");
        }
    }

    private Map<String,Object> image(Map<String,Object> result, byte[] bytes, String contentType) {
        String mime = switch (contentType) {
            case "image/jpg","image/jpeg" -> "image/jpeg";
            case "image/webp" -> "image/webp";
            case "image/gif" -> "image/gif";
            default -> "image/png";
        };
        String lower = Db.str(result, "filename").toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) mime = "image/jpeg";
        else if (lower.endsWith(".webp")) mime = "image/webp";
        else if (lower.endsWith(".gif")) mime = "image/gif";
        else if (lower.endsWith(".png")) mime = "image/png";
        var page = new LinkedHashMap<String,Object>();
        page.put("page", 1);
        page.put("image", "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes));
        result.put("previewAvailable", true);
        result.put("kind", "IMAGE");
        result.put("pages", List.of(page));
        return result;
    }

    private Map<String,Object> word(Map<String,Object> result, byte[] bytes) {
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var blocks = new ArrayList<Map<String,Object>>();
            int characters = 0;
            boolean truncated = false;
            for (IBodyElement element : document.getBodyElements()) {
                if (blocks.size() >= MAX_DOC_BLOCKS || characters >= MAX_TEXT) { truncated = true; break; }
                if (element instanceof XWPFParagraph paragraph) {
                    String text = safe(paragraph.getText());
                    if (text.isBlank()) continue;
                    String style = paragraph.getStyle() == null ? "" : paragraph.getStyle().toLowerCase(Locale.ROOT);
                    String type = style.contains("heading") || style.startsWith("title") ? "heading" : "paragraph";
                    String clipped = clip(text, MAX_TEXT - characters);
                    characters += clipped.length();
                    var block = new LinkedHashMap<String,Object>();
                    block.put("type", type);
                    block.put("text", clipped);
                    blocks.add(block);
                    if (clipped.length() < text.length()) { truncated = true; break; }
                } else if (element instanceof XWPFTable table) {
                    var rows = new ArrayList<List<String>>();
                    boolean tableCut = false;
                    for (XWPFTableRow row : table.getRows()) {
                        if (rows.size() >= 100) { tableCut = true; break; }
                        var cells = new ArrayList<String>();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            if (cells.size() >= 20) { tableCut = true; break; }
                            String cellText = safe(cell.getText());
                            cells.add(clip(cellText, 500));
                            characters += Math.min(cellText.length(), 500);
                        }
                        rows.add(cells);
                    }
                    var block = new LinkedHashMap<String,Object>();
                    block.put("type", "table");
                    block.put("rows", rows);
                    blocks.add(block);
                    if (tableCut || characters >= MAX_TEXT) { truncated = true; break; }
                }
            }
            result.put("previewAvailable", true);
            result.put("kind", "WORD");
            result.put("blocks", blocks);
            result.put("truncated", truncated);
            if (truncated) result.put("notice", "文档较长，仅预览前部分内容，可下载后查看完整文件");
            return result;
        } catch (Exception e) {
            return unavailable(result, "文档暂时无法预览，可下载到本地查看");
        }
    }

    private Map<String,Object> sheet(Map<String,Object> result, byte[] bytes) {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var formatter = new DataFormatter(Locale.CHINA);
            var sheets = new ArrayList<Map<String,Object>>();
            int characters = 0;
            boolean truncated = false;
            for (int i = 0; i < workbook.getNumberOfSheets() && sheets.size() < 12; i++) {
                Sheet sheet = workbook.getSheetAt(i);
                var rows = new ArrayList<List<String>>();
                for (Row row : sheet) {
                    if (rows.size() >= MAX_SHEET_ROWS || characters >= MAX_TEXT) { truncated = true; break; }
                    var cells = new ArrayList<String>();
                    int last = Math.min(row.getLastCellNum(), MAX_SHEET_COLS);
                    if (last < 0) continue;
                    for (int c = 0; c < last; c++) {
                        Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                        String value = cell == null ? "" : safe(formatter.formatCellValue(cell));
                        String clipped = clip(value, 400);
                        cells.add(clipped);
                        characters += clipped.length();
                    }
                    rows.add(cells);
                }
                var sheetResult = new LinkedHashMap<String,Object>();
                sheetResult.put("name", sheet.getSheetName());
                sheetResult.put("rows", rows);
                sheets.add(sheetResult);
            }
            if (workbook.getNumberOfSheets() > sheets.size()) truncated = true;
            result.put("previewAvailable", true);
            result.put("kind", "SHEET");
            result.put("sheets", sheets);
            result.put("truncated", truncated);
            if (truncated) result.put("notice", "表格较大，仅预览前部分内容，可下载后查看完整文件");
            return result;
        } catch (Exception e) {
            return unavailable(result, "表格暂时无法预览，可下载到本地查看");
        }
    }

    private Map<String,Object> text(Map<String,Object> result, byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8).replace("\u0000", "");
        boolean truncated = text.length() > MAX_TEXT;
        result.put("previewAvailable", true);
        result.put("kind", "TEXT");
        result.put("text", clip(text, MAX_TEXT));
        result.put("truncated", truncated);
        return result;
    }

    private static Map<String,Object> unavailable(Map<String,Object> result, String message) {
        result.put("previewAvailable", false);
        result.put("kind", "FILE");
        result.put("message", message);
        return result;
    }

    private static String safe(String value) {
        return value == null ? "" : value.replace("\u0000", "").strip();
    }

    private static String clip(String value, int max) {
        if (max <= 0 || value.length() <= max) return value;
        return value.substring(0, max) + "…";
    }
}
