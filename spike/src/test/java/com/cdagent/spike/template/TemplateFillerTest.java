// spike/src/test/java/com/cdagent/spike/template/TemplateFillerTest.java
package com.cdagent.spike.template;

import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TemplateFillerTest {

    @Test
    void fillsExcelAndKeepsMergedRegionAndStyle() throws Exception {
        var wb = new XSSFWorkbook();
        var sheet = wb.createSheet("report");
        var title = sheet.createRow(0);
        title.createCell(0).setCellValue("门店周报");
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 1));

        var header = sheet.createRow(1);
        var headerCell = header.createCell(0);
        headerCell.setCellValue("门店");
        var font = wb.createFont();
        font.setBold(true);
        var style = wb.createCellStyle();
        style.setFont(font);
        headerCell.setCellStyle(style);

        var data = sheet.createRow(2);
        data.createCell(0).setCellValue("{{store}}");
        data.createCell(1).setCellValue("{{amount}}");

        var out = new ByteArrayOutputStream();
        wb.write(out);
        wb.close();

        byte[] filled = new ExcelTemplateFiller().fill(out.toByteArray(),
            Map.of("store", "S001", "amount", "1234.50"));

        try (var result = new XSSFWorkbook(new ByteArrayInputStream(filled))) {
            var resultSheet = result.getSheetAt(0);
            assertEquals("S001", resultSheet.getRow(2).getCell(0).getStringCellValue());
            assertEquals("1234.50", resultSheet.getRow(2).getCell(1).getStringCellValue());
            assertEquals(1, resultSheet.getMergedRegions().size());
            assertTrue(resultSheet.getRow(1).getCell(0).getCellStyle()
                .getFont().getBold(), "表头样式必须保留");
        }
    }

    @Test
    void fillsHtmlRepeatBlockAndEscapes() {
        String template = """
            <table><tbody>
            <tr data-repeat="row"><td>{{store}}</td><td>{{amount}}</td></tr>
            </tbody></table>
            """;

        String html = new HtmlTemplateFiller().fill(template, List.of(
            Map.of("store", "S001", "amount", "200"),
            Map.of("store", "<script>x</script>", "amount", "100")));

        var doc = Jsoup.parse(html);
        var trs = doc.select("tr");
        assertEquals(2, trs.size());
        assertEquals("S001", trs.get(0).child(0).text());
        assertFalse(doc.select("tr").get(1).html().contains("<script>"));
    }
}
