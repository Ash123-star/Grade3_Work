package cn.workpanel.shared.application;

import cn.workpanel.core.ApiError;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;

/** 有界表格读取与纯文本导出；不执行公式、不解析外部链接。 */
public final class SpreadsheetFiles {
    private static final int MAX_COLUMNS = 20;
    public record File(String filename,String contentType,byte[] bytes) {}
    private SpreadsheetFiles() {}
    public static File write(String name,String format,List<String> headers,List<List<String>> rows) {
        return write(name,format,headers,rows,"资料");
    }
    public static File write(String name,String format,List<String> headers,List<List<String>> rows,String sheetName) {
        if(!Set.of("csv","xlsx").contains(format)) throw ApiError.bad("INVALID_FORMAT","请选择Excel或CSV");
        try {
            if(format.equals("csv")) {
                var text=new StringBuilder("\uFEFF");
                var all=new ArrayList<List<String>>();all.add(headers);all.addAll(rows);
                for(var row:all) {
                    var cells=new ArrayList<String>();
                    for(String value:row) {
                        String safe=value==null?"":value;
                        String trimmed=safe.stripLeading();
                        if((!trimmed.isEmpty()&&"=+@-".indexOf(trimmed.charAt(0))>=0)||safe.startsWith("\t")||safe.startsWith("\r")) safe="'"+safe;
                        cells.add("\""+safe.replace("\"","\"\"")+"\"");
                    }
                    text.append(String.join(",",cells)).append("\r\n");
                }
                return new File(name+".csv","text/csv;charset=UTF-8",text.toString().getBytes(StandardCharsets.UTF_8));
            }
            try(var workbook=new XSSFWorkbook();var bytes=new ByteArrayOutputStream()) {
                var sheet=workbook.createSheet(sheetName);
                var style=workbook.createCellStyle();style.setDataFormat(workbook.createDataFormat().getFormat("@"));
                for(int i=0;i<headers.size();i++){sheet.setColumnWidth(i,Math.min(50,Math.max(18,headers.get(i).length()*3))*256);sheet.setDefaultColumnStyle(i,style);}
                var all=new ArrayList<List<String>>();all.add(headers);all.addAll(rows);
                for(int r=0;r<all.size();r++) {
                    var row=sheet.createRow(r);
                    for(int c=0;c<all.get(r).size();c++) {
                        var cell=row.createCell(c,CellType.STRING);
                        cell.setCellStyle(style);
                        cell.setCellValue(all.get(r).get(c));
                    }
                }
                sheet.createFreezePane(0,1);workbook.write(bytes);
                return new File(name+".xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes.toByteArray());
            }
        } catch(IOException e) { throw new ApiError(503,"EXPORT_FAILED","文件生成失败，请重试"); }
    }
    public static List<List<String>> read(String name,byte[] bytes) {
        return read(name,bytes,Map.of());
    }
    public enum NumericColumn { IDENTIFIER, DECIMAL, DATE }
    /** Optional header-specific interpretation; existing templates keep their display formatting. */
    public static List<List<String>> read(String name,byte[] bytes,Map<String,NumericColumn> numericColumns) {
        return read(name,bytes,numericColumns,1,null);
    }
    public static List<List<String>> read(String name,byte[] bytes,Map<String,NumericColumn> numericColumns,int maxMiB,String sheetName) {
        if(bytes.length==0||bytes.length>maxMiB*1024*1024) throw ApiError.bad("INVALID_IMPORT_FILE","请选择"+maxMiB+"MiB以内的Excel或UTF-8 CSV文件");
        if(name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            try { return csv(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()); }
            catch(CharacterCodingException e){throw ApiError.bad("INVALID_IMPORT_FILE","CSV须为UTF-8编码，请用Excel另存为CSV UTF-8");}
        }
        if(!name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) throw ApiError.bad("INVALID_IMPORT_FILE","请选择.xlsx或.csv文件");
        try {
            long expanded=0;int count=0;
            try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
                byte[] buffer=new byte[8192];
                while(zip.getNextEntry()!=null) {
                    if(++count>1000) throw ApiError.bad("INVALID_IMPORT_FILE","Excel内容过于复杂，请使用模板");
                    int n;while((n=zip.read(buffer))!=-1) { expanded+=n;if(expanded>20*1024*1024) throw ApiError.bad("INVALID_IMPORT_FILE","Excel展开内容过大，请使用模板"); }
                }
            }
            try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
                if(workbook.getNumberOfSheets()==0)throw ApiError.bad("INVALID_IMPORT_FILE","缺少工作表");
                var sheet=workbook.getSheetAt(0);
                if(sheetName!=null&&(workbook.getNumberOfSheets()!=1||!sheetName.equals(sheet.getSheetName())))
                    throw ApiError.bad("INVALID_IMPORT_FILE","请仅保留工作表："+sheetName);
                if(sheetName!=null&&!workbook.getExternalLinksTable().isEmpty())throw ApiError.bad("INVALID_IMPORT_FILE","请移除外部链接");
                int last=sheet.getLastRowNum();
                if(last>500) {
                    last=0;
                    for(var row:sheet)for(var cell:row)if(cell.getCellType()!=CellType.BLANK &&
                            (cell.getCellType()!=CellType.STRING||!cell.getStringCellValue().isBlank()))last=Math.max(last,row.getRowNum());
                    if(last>500)throw ApiError.bad("IMPORT_LIMIT","每批最多500条记录");
                }
                var result=new ArrayList<List<String>>();var formatter=new DataFormatter(Locale.ROOT);
                for(int r=0;r<=last;r++) {
                    var source=sheet.getRow(r);var row=new ArrayList<String>();
                    int columns=source==null?0:source.getLastCellNum();
                    if(columns>MAX_COLUMNS) {
                        for(var cell:source) {
                            if(cell.getColumnIndex()<MAX_COLUMNS || cell.getCellType()==CellType.BLANK) continue;
                            if(cell.getCellType()!=CellType.STRING || !cell.getStringCellValue().isBlank())
                                throw columnLimit();
                        }
                    }
                    for(int c=0;c<Math.min(columns,MAX_COLUMNS);c++) {
                        var cell=source.getCell(c);
                        if(cell!=null&&cell.getCellType()==CellType.FORMULA) throw ApiError.bad("IMPORT_FORMULA","第"+(r+1)+"行含公式，请粘贴为值后导入");
                        String header=r>0&&c<result.getFirst().size()?result.getFirst().get(c).strip():"";
                        String value=cell==null?"":cellValue(cell,formatter,numericColumns.get(header),header);
                        if(value.length()>4000) throw ApiError.bad("INVALID_IMPORT_FILE","第"+(r+1)+"行单元格过长");
                        row.add(value);
                    }
                    result.add(row);
                }
                return result;
            }
        } catch(ApiError e){throw e;} catch(Exception e){throw ApiError.bad("INVALID_IMPORT_FILE","Excel无法读取，请使用未加密的.xlsx模板");}
    }
    private static String cellValue(Cell cell,DataFormatter formatter,NumericColumn kind,String header) {
        if(kind==null || cell.getCellType()!=CellType.NUMERIC)return formatter.formatCellValue(cell);
        if(kind==NumericColumn.DATE && DateUtil.isCellDateFormatted(cell)){
            var value=cell.getLocalDateTimeCellValue();
            return value.toLocalTime().equals(java.time.LocalTime.MIDNIGHT)?value.toLocalDate().toString():value.toString();
        }
        double number=cell.getNumericCellValue();
        if(kind==NumericColumn.IDENTIFIER){
            if(number<0 || number!=Math.rint(number) || number>=1e15)
                throw ApiError.bad("IMPORT_IDENTIFIER","第"+(cell.getRowIndex()+1)+"行"+header+"不能安全读取，请从来源重新按文本导入");
            if(Objects.toString(cell.getCellStyle().getDataFormatString(),"").matches("0+"))return formatter.formatCellValue(cell);
        }
        return org.apache.poi.ss.util.NumberToTextConverter.toText(number);
    }
    private static List<List<String>> csv(String input) {
        String text=input.startsWith("\uFEFF")?input.substring(1):input;
        var rows=new ArrayList<List<String>>();var row=new ArrayList<String>();var cell=new StringBuilder();
        boolean quoted=false,closed=false;
        for(int i=0;i<text.length();i++) {
            char ch=text.charAt(i);
            if(ch=='"') {
                if(quoted&&i+1<text.length()&&text.charAt(i+1)=='"'){cell.append('"');i++;}
                else if(quoted){quoted=false;closed=true;}
                else if(cell.isEmpty()&&!closed) quoted=true;
                else throw ApiError.bad("INVALID_IMPORT_FILE","CSV引号不匹配");
            } else if(!quoted&&(ch==','||ch=='\r'||ch=='\n')) {
                addCsvCell(row,cell);cell.setLength(0);closed=false;
                if(ch!=','){rows.add(row);row=new ArrayList<>();if(ch=='\r'&&i+1<text.length()&&text.charAt(i+1)=='\n')i++;}
                if(rows.size()>501) throw ApiError.bad("IMPORT_LIMIT","每批最多500条记录");
            } else {
                if(closed) throw ApiError.bad("INVALID_IMPORT_FILE","CSV引号后存在无效字符");
                cell.append(ch);if(cell.length()>4000) throw ApiError.bad("INVALID_IMPORT_FILE","单元格过长");
            }
        }
        if(quoted)throw ApiError.bad("INVALID_IMPORT_FILE","CSV引号不匹配");
        if(!cell.isEmpty()||!row.isEmpty()||closed){addCsvCell(row,cell);rows.add(row);}
        if(rows.size()>501)throw ApiError.bad("IMPORT_LIMIT","每批最多500条记录");
        return rows;
    }
    private static void addCsvCell(List<String> row,StringBuilder cell) {
        String value=cell.toString();
        if(row.size()<MAX_COLUMNS) row.add(value);
        else if(!value.isBlank()) throw columnLimit();
    }
    private static ApiError columnLimit() {
        return ApiError.bad("IMPORT_LIMIT","表格最多20列，请使用模板");
    }
}
