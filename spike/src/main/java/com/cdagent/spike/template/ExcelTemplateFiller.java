// spike/src/main/java/com/cdagent/spike/template/ExcelTemplateFiller.java
package com.cdagent.spike.template;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

public final class ExcelTemplateFiller {

    public byte[] fill(byte[] template, Map<String, String> values) {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(template));
             var out = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheetAt(0);
            for (var row : sheet) {
                for (var cell : row) {
                    if (cell.getCellType() != org.apache.poi.ss.usermodel.CellType.STRING) {
                        continue;
                    }
                    String text = cell.getStringCellValue();
                    for (var entry : values.entrySet()) {
                        text = text.replace("{{" + entry.getKey() + "}}", entry.getValue());
                    }
                    cell.setCellValue(text);
                }
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("excel template fill failed", e);
        }
    }
}
