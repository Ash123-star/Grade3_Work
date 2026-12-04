package cn.workpanel.shared.application;

import cn.workpanel.core.ApiError;
import cn.workpanel.shared.application.SpreadsheetFiles;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SpreadsheetFilesTest {
    @Test void handlesQuotedCsvBomAndEmbeddedNewlines(){
        var rows=SpreadsheetFiles.read("客户.csv","\uFEFF客户名称,备注\r\n\"张,三\",\"第一行\n第二行\"\r\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("张,三","第一行\n第二行"),rows.get(1));
        assertThrows(ApiError.class,()->SpreadsheetFiles.read("a.csv","\"broken".getBytes()));
        assertThrows(ApiError.class,()->SpreadsheetFiles.read("a.csv",new byte[1048577]));
    }
    @Test void protectsCsvFormulasAndPreservesXlsxText()throws Exception{
        var csv=SpreadsheetFiles.write("客户","csv",List.of("名称"),List.of(List.of("=SUM(1)\nnext")));
        assertTrue(new String(csv.bytes(),StandardCharsets.UTF_8).contains("\"'=SUM(1)\nnext\""));
        var xlsx=SpreadsheetFiles.write("客户","xlsx",List.of("客户名称","联系电话"),List.of(List.of("示例","0013800000000")));
        assertEquals(List.of("示例","0013800000000"),SpreadsheetFiles.read(xlsx.filename(),xlsx.bytes()).get(1));
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(xlsx.bytes()))){
            assertEquals("@",book.getSheetAt(0).getRow(1).getCell(1).getCellStyle().getDataFormatString());
        }
    }
    @Test void rejectsFormulaAndRowOverflow()throws Exception{
        try(var workbook=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            workbook.createSheet().createRow(0).createCell(0).setCellFormula("1+1");workbook.write(out);
            assertThrows(ApiError.class,()->SpreadsheetFiles.read("a.xlsx",out.toByteArray()));
        }
        assertThrows(ApiError.class,()->SpreadsheetFiles.read("a.csv",("name\n"+"row\n".repeat(501)).getBytes()));
    }
}
