package com.cqwlw.maintenance;

import com.cqwlw.maintenance.service.ElevatorXlsxExporter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElevatorXlsxExporterTest {

    private static Map<String, Object> row() {
        Map<String, Object> r = new HashMap<>();
        r.put("regionName", "沙坪坝区");
        r.put("registrationCode", "31105001062020016662");
        r.put("factoryNumber", "D200686");
        r.put("projectName", "天鑫花园");
        r.put("useUnitName", "重庆凯厚物业管理有限公司");
        r.put("workerName", "李燚");
        r.put("assistantName", "熊进");
        r.put("nextCheckDate", "2027-01-01");
        return r;
    }

    @Test
    void exportBuildsWellFormedXlsxMatchingSampleLayout() throws Exception {
        byte[] bytes = ElevatorXlsxExporter.export(List.of(row(), row()));

        Map<String, String> entries = readZip(bytes);
        assertTrue(entries.containsKey("[Content_Types].xml"));
        assertTrue(entries.containsKey("xl/workbook.xml"));
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"));
        assertTrue(entries.containsKey("xl/styles.xml"));

        String sheet = entries.get("xl/worksheets/sheet1.xml");
        for (String h : new String[]{"设备所在区域", "设备注册代码", "出厂编号", "所属小区",
                "使用单位", "维保人员", "下次检验日期", "下次检测日期", "下次载荷日期"}) {
            assertTrue(sheet.contains(h), "缺少表头列：" + h);
        }
        assertTrue(sheet.contains("<mergeCell ref=\"A1:I1\"/>"), "标题行未合并 A1:I1");
        assertTrue(sheet.contains("维保电梯列表"), "缺少大标题");
        assertTrue(sheet.contains("31105001062020016662"), "注册代码应保留为文本");
        assertTrue(sheet.contains("李燚、熊进"), "维保人员应顿号拼接");
        assertTrue(sheet.contains("2027-01-01"), "检验日期应为 yyyy-MM-dd 文本");

        // 关键 XML 部件必须是良构 XML（可被标准解析器读取，Excel/WPS 才能打开）
        for (String part : new String[]{"xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/styles.xml"}) {
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new ByteArrayInputStream(entries.get(part).getBytes("UTF-8")));
        }
    }

    @Test
    void exportSkipsEmptyOptionalCellsButKeepsStyle() throws Exception {
        Map<String, Object> r = row();
        r.put("nextCheckDate", "");
        r.put("assistantName", "");
        byte[] bytes = ElevatorXlsxExporter.export(List.of(r));

        String sheet = readZip(bytes).get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("<c r=\"G3\" s=\"3\"/>"), "空单元格应保留样式占位");
        assertTrue(sheet.contains("<c r=\"H3\" s=\"3\"/>"), "检测日期列应存在");
        assertTrue(sheet.contains("<c r=\"I3\" s=\"3\"/>"), "载荷日期列应存在");
    }

    private static Map<String, String> readZip(byte[] bytes) throws Exception {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), java.nio.charset.StandardCharsets.UTF_8)) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                entries.put(e.getName(), new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
