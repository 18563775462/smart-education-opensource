package cn.iocoder.yudao.module.ai.service.education;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * 将电子表格转换为适合大模型核对的、带工作表和行号的 TSV 文本。
 *
 * <p>这里不尝试推断“姓名”“学号”“成绩”等业务语义，只忠实提取单元格；业务字段匹配仍由
 * 文件 Agent 完成，并在写入前经过现有草案确认与服务端权限校验。</p>
 */
final class EducationSpreadsheetExtractor {

    private static final Set<String> EXTENSIONS = Set.of("xls", "xlsx", "csv");
    private static final int MAX_SHEETS = 10;
    private static final int MAX_ROWS_PER_SHEET = 1_000;
    private static final int MAX_COLUMNS = 100;
    private static final int MAX_CELL_LENGTH = 2_000;
    private static final int MAX_OUTPUT_LENGTH = 90_000;

    private EducationSpreadsheetExtractor() {
    }

    static boolean supports(String extension) {
        return EXTENSIONS.contains(extension);
    }

    static String extract(byte[] bytes, String filename) throws Exception {
        String extension = extension(filename);
        return "csv".equals(extension) ? extractCsv(bytes, filename) : extractWorkbook(bytes, filename);
    }

    private static String extractWorkbook(byte[] bytes, String filename) throws Exception {
        StringBuilder output = new StringBuilder("[结构化电子表格：").append(sanitize(filename)).append("]\n");
        boolean truncated = false;
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            DataFormatter formatter = new DataFormatter(Locale.CHINA);
            int sheetCount = Math.min(workbook.getNumberOfSheets(), MAX_SHEETS);
            for (int sheetIndex = 0; sheetIndex < sheetCount && output.length() < MAX_OUTPUT_LENGTH; sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                output.append("\n[工作表 ").append(sheetIndex + 1).append("：")
                        .append(sanitize(sheet.getSheetName())).append("]\n");
                int lastRow = Math.min(sheet.getLastRowNum(), MAX_ROWS_PER_SHEET - 1);
                for (int rowIndex = sheet.getFirstRowNum(); rowIndex <= lastRow; rowIndex++) {
                    Row row = sheet.getRow(rowIndex);
                    if (row == null) continue;
                    appendRowPrefix(output, rowIndex);
                    int lastCell = Math.min(Math.max(row.getLastCellNum(), 0), MAX_COLUMNS);
                    for (int column = 0; column < lastCell; column++) {
                        if (column > 0) output.append('\t');
                        Cell cell = row.getCell(column, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                        // 不计算不可信工作簿中的公式，也不执行宏；公式仅作为待分析文本读取。
                        output.append(cell == null ? "" : sanitize(formatter.formatCellValue(cell)));
                    }
                    output.append('\n');
                    if (output.length() >= MAX_OUTPUT_LENGTH) {
                        truncated = true;
                        break;
                    }
                }
                if (sheet.getLastRowNum() >= MAX_ROWS_PER_SHEET) truncated = true;
            }
            if (workbook.getNumberOfSheets() > MAX_SHEETS) truncated = true;
        }
        return finish(output, truncated);
    }

    private static String extractCsv(byte[] bytes, String filename) throws Exception {
        String content = new String(bytes, StandardCharsets.UTF_8);
        if (content.startsWith("\uFEFF")) content = content.substring(1);
        StringBuilder output = new StringBuilder("[结构化 CSV：").append(sanitize(filename)).append("]\n");
        boolean truncated = false;
        int rowIndex = 0;
        try (var parser = CSVFormat.DEFAULT.builder().setIgnoreEmptyLines(false).build().parse(new StringReader(content))) {
            for (CSVRecord record : parser) {
                if (rowIndex >= MAX_ROWS_PER_SHEET || output.length() >= MAX_OUTPUT_LENGTH) {
                    truncated = true;
                    break;
                }
                appendRowPrefix(output, rowIndex++);
                int columns = Math.min(record.size(), MAX_COLUMNS);
                for (int column = 0; column < columns; column++) {
                    if (column > 0) output.append('\t');
                    output.append(sanitize(record.get(column)));
                }
                if (record.size() > MAX_COLUMNS) truncated = true;
                output.append('\n');
            }
        }
        return finish(output, truncated);
    }

    private static void appendRowPrefix(StringBuilder output, int zeroBasedRowIndex) {
        output.append("R").append(zeroBasedRowIndex + 1).append('\t');
    }

    private static String finish(StringBuilder output, boolean truncated) {
        if (output.length() > MAX_OUTPUT_LENGTH) output.setLength(MAX_OUTPUT_LENGTH);
        if (truncated) output.append("\n[表格内容已按安全上限截断，请缩小文件后重新上传以核对剩余数据]");
        return output.toString();
    }

    private static String sanitize(String value) {
        if (value == null) return "";
        String sanitized = value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
        return sanitized.length() <= MAX_CELL_LENGTH ? sanitized : sanitized.substring(0, MAX_CELL_LENGTH) + "…";
    }

    private static String extension(String filename) {
        int index = filename == null ? -1 : filename.lastIndexOf('.');
        return index < 0 ? "" : filename.substring(index + 1).toLowerCase(Locale.ROOT);
    }

}
