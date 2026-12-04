package com.cqwlw.maintenance.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 维保电梯列表 xlsx 导出：对齐监管口径样表（合并标题行 + 9 列）。
 * 用 JDK 自带 zip 手写最小 OOXML，避免引入 POI；日期/编号一律文本单元格，防止丢前导零。
 */
public final class ElevatorXlsxExporter {

    private ElevatorXlsxExporter() {
    }

    private static final String SHEET_NAME = "维保电梯列表";
    private static final String[] HEADERS = {
            "设备所在区域", "设备注册代码", "出厂编号", "所属小区", "使用单位", "维保人员",
            "下次检验日期", "下次检测日期", "下次载荷日期"
    };
    // 样表列宽（像素）换算：Excel 列宽字符 ≈ (px - 5) / 7
    private static final String[] COL_WIDTHS = {"19.29", "39.29", "24.29", "29.29", "34.29", "29.29", "19.29", "19.29", "19.29"};

    public static byte[] export(List<Map<String, Object>> rows) {
        String sheet = sheetXml(rows);
        String[] entries = {
                "[Content_Types].xml", contentTypes(),
                "_rels/.rels", rootRels(),
                "xl/workbook.xml", workbookXml(),
                "xl/_rels/workbook.xml.rels", workbookRels(),
                "xl/styles.xml", stylesXml(),
                "xl/worksheets/sheet1.xml", sheet
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (int i = 0; i < entries.length; i += 2) {
                zip.putNextEntry(new ZipEntry(entries[i]));
                zip.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (Exception e) {
            throw new IllegalStateException("生成维保电梯列表 xlsx 失败", e);
        }
        return out.toByteArray();
    }

    private static String sheetXml(List<Map<String, Object>> rows) {
        StringBuilder sb = new StringBuilder();
        int last = rows.size() + 2;
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        sb.append("<dimension ref=\"A1:I").append(last).append("\"/>");
        sb.append("<sheetViews><sheetView workbookViewId=\"0\"/></sheetViews>");
        sb.append("<sheetFormatPr defaultRowHeight=\"15\"/>");
        sb.append("<cols>");
        for (int c = 0; c < COL_WIDTHS.length; c++) {
            sb.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1)
                    .append("\" width=\"").append(COL_WIDTHS[c]).append("\" customWidth=\"1\"/>");
        }
        sb.append("</cols><sheetData>");
        // 行 1：合并大标题；行 2：列标题；行 3+：数据
        sb.append("<row r=\"1\" ht=\"42.75\" customHeight=\"1\">");
        sb.append(cell("A1", 1, SHEET_NAME));
        sb.append("</row>");
        sb.append("<row r=\"2\" ht=\"39.75\" customHeight=\"1\">");
        for (int c = 0; c < HEADERS.length; c++) {
            sb.append(cell(colRef(c, 2), 2, HEADERS[c]));
        }
        sb.append("</row>");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> r = rows.get(i);
            int rowNo = i + 3;
            sb.append("<row r=\"").append(rowNo).append("\">");
            String[] values = {
                    str(r.get("regionName")),
                    str(r.get("registrationCode")),
                    str(r.get("factoryNumber")),
                    str(r.get("projectName")),
                    str(r.get("useUnitName")),
                    maintainers(r),
                    str(r.get("nextCheckDate")),
                    "",
                    ""
            };
            for (int c = 0; c < values.length; c++) {
                sb.append(cell(colRef(c, rowNo), 3, values[c]));
            }
            sb.append("</row>");
        }
        sb.append("</sheetData>");
        sb.append("<mergeCells count=\"1\"><mergeCell ref=\"A1:I1\"/></mergeCells>");
        sb.append("</worksheet>");
        return sb.toString();
    }

    // 维保人员：主维保 + 配合人，多人用顿号分隔（对齐样表）
    private static String maintainers(Map<String, Object> r) {
        String worker = str(r.get("workerName"));
        String assistant = str(r.get("assistantName"));
        if (worker.isEmpty()) return assistant;
        if (assistant.isEmpty()) return worker;
        return worker + "、" + assistant;
    }

    private static String colRef(int col, int row) {
        return String.valueOf((char) ('A' + col)) + row;
    }

    private static String cell(String ref, int style, String value) {
        if (value.isEmpty()) {
            return "<c r=\"" + ref + "\" s=\"" + style + "\"/>";
        }
        return "<c r=\"" + ref + "\" s=\"" + style + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"
                + escape(value) + "</t></is></c>";
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String contentTypes() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "</Types>";
    }

    private static String rootRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "</Relationships>";
    }

    private static String workbookXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"" + SHEET_NAME + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                + "</workbook>";
    }

    private static String workbookRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "</Relationships>";
    }

    // 字体 0=黑体18加粗(标题) 1=宋体14加粗(表头) 2=宋体14(数据)；全表居中、无边框、无底色
    private static String stylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<fonts count=\"3\">"
                + "<font><b/><sz val=\"18\"/><name val=\"黑体\"/><charset val=\"134\"/></font>"
                + "<font><b/><sz val=\"14\"/><name val=\"宋体\"/><charset val=\"134\"/></font>"
                + "<font><sz val=\"14\"/><name val=\"宋体\"/><charset val=\"134\"/></font>"
                + "</fonts>"
                + "<fills count=\"2\">"
                + "<fill><patternFill patternType=\"none\"/></fill>"
                + "<fill><patternFill patternType=\"gray125\"/></fill>"
                + "</fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"4\">"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">"
                + "<alignment horizontal=\"center\" vertical=\"center\"/></xf>"
                + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">"
                + "<alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>"
                + "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">"
                + "<alignment horizontal=\"center\" vertical=\"center\"/></xf>"
                + "</cellXfs>"
                + "</styleSheet>";
    }
}
