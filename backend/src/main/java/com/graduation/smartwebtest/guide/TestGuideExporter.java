package com.graduation.smartwebtest.guide;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.casework.CaseCoverage;
import com.graduation.smartwebtest.casework.CaseDataSet;
import com.graduation.smartwebtest.casework.CaseTestData;
import com.graduation.smartwebtest.casework.TestStep;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 测试向导导出：Markdown / Word / PDF。 */
@Service
public class TestGuideExporter {
    private final String configuredFont;

    public TestGuideExporter(@Value("${app.reports.pdf-font:}") String font) {
        this.configuredFont = font;
    }

    public byte[] export(GuideView guide, String format) {
        String normalized = format == null ? "md" : format.trim().toLowerCase();
        return switch (normalized) {
            case "md", "markdown" -> markdown(guide).getBytes(StandardCharsets.UTF_8);
            case "docx" -> word(guide);
            case "pdf" -> pdf(guide);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "GUIDE_FORMAT_INVALID",
                "仅支持 md、docx、pdf");
        };
    }

    public String markdown(GuideView guide) {
        StringBuilder out = new StringBuilder();
        out.append("# 测试向导：").append(guide.name()).append("\n\n");
        out.append("- 向导编号：").append(guide.id()).append("\n");
        out.append("- 项目编号：").append(guide.projectId()).append("\n");
        out.append("- 来源：").append(guide.source()).append("\n");
        out.append("- 状态：").append(guide.status()).append("\n");
        out.append("- 步骤数：").append(guide.nodes().size()).append("\n");
        if (guide.description() != null) out.append("- 说明：").append(guide.description()).append("\n");
        out.append("\n## 测试序列\n\n");
        for (GuideNode node : guide.nodes()) {
            out.append(node.seq()).append(". **#").append(node.caseId()).append(" ").append(node.title())
                .append("**");
            if (node.coverage() != null) {
                out.append("（").append(safe(node.coverage().priority())).append(" / ")
                    .append(safe(node.coverage().caseType())).append("）");
            }
            out.append(" — ").append(node.status()).append("\n");
        }
        out.append("\n");
        for (GuideNode node : guide.nodes()) {
            out.append("## 第 ").append(node.seq()).append(" 步：#").append(node.caseId()).append(" ")
                .append(node.title()).append("\n\n");
            CaseCoverage coverage = node.coverage();
            if (coverage != null) {
                out.append("- 优先级：").append(safe(coverage.priority())).append("  |  类型：")
                    .append(safe(coverage.caseType())).append("  |  方法：")
                    .append(safe(coverage.technique())).append("\n");
            }
            out.append("- 用例状态：").append(node.status()).append("\n");
            out.append("- 页面：").append(safe(node.pagePath())).append("\n");
            out.append("- 测试需求：").append(safe(node.requirementText())).append("\n\n");
            out.append("### 测试数据\n\n");
            if (node.testData().isEmpty()) {
                out.append("- 无默认测试数据\n");
            } else {
                for (CaseTestData data : node.testData()) {
                    out.append("- `").append(data.ref()).append("` = `")
                        .append(data.value() == null ? "" : data.value()).append("`")
                        .append(data.sensitive() != null && data.sensitive() ? "（敏感）" : "");
                    if (data.label() != null) out.append(" · ").append(data.label());
                    if (data.description() != null) out.append(" · ").append(data.description());
                    out.append("\n");
                }
            }
            if (!node.dataSets().isEmpty()) {
                out.append("\n### 数据行\n\n");
                for (CaseDataSet dataSet : node.dataSets()) {
                    out.append("- ").append(safe(dataSet.name())).append("：");
                    List<String> parts = new ArrayList<>();
                    dataSet.values().forEach((key, value) -> parts.add("`" + key + "`=" + value));
                    out.append(String.join("，", parts)).append("\n");
                }
            }
            out.append("\n### 操作步骤\n\n");
            int index = 0;
            for (TestStep step : node.steps()) {
                index++;
                out.append(index).append(". ").append(stepText(step)).append("\n");
            }
            out.append("\n### 预期\n\n");
            out.append("按上述步骤执行，步骤断言全部通过；执行后可在工作台查看实际结果与截图。\n\n");
            out.append("---\n\n");
        }
        out.append("> 本向导由 WebTest 生成；用例编号与工作台列表/流程图一致。\n");
        return out.toString();
    }

    private String stepText(TestStep step) {
        String target = step.targetElementId() == null ? "" : " 元素 " + step.targetElementId();
        String params = step.params() == null || step.params().isEmpty() ? "" : " 参数 " + step.params();
        String expected = step.expected() == null || step.expected().isEmpty() ? "" : " 预期 " + step.expected();
        return step.action() + target + params + expected;
    }

    private byte[] word(GuideView guide) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String raw : markdown(guide).split("\n", -1)) {
                if (raw.startsWith("# ")) paragraph(doc, raw.substring(2), 18, true);
                else if (raw.startsWith("## ")) paragraph(doc, raw.substring(3), 14, true);
                else if (raw.startsWith("### ")) paragraph(doc, raw.substring(4), 12, true);
                else if (raw.startsWith("- ")) paragraph(doc, "• " + raw.substring(2), 10, false);
                else paragraph(doc, raw, 10, false);
            }
            doc.write(out);
            return out.toByteArray();
        } catch (Exception error) {
            throw new IllegalStateException("测试向导 Word 导出失败", error);
        }
    }

    private static void paragraph(XWPFDocument doc, String text, int size, boolean bold) {
        XWPFParagraph paragraph = doc.createParagraph();
        XWPFRun run = paragraph.createRun();
        run.setFontFamily("Microsoft YaHei");
        run.setFontSize(size);
        run.setBold(bold);
        run.setText(text);
    }

    private byte[] pdf(GuideView guide) {
        List<String> lines = List.of(markdown(guide).split("\n", -1));
        Path font = fontPath();
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType0Font typeface = PDType0Font.load(doc, font.toFile());
            PDPage page = null;
            PDPageContentStream stream = null;
            float y = 0;
            for (String raw : lines) {
                boolean titleLine = raw.startsWith("# ");
                boolean section = raw.startsWith("## ");
                boolean subsection = raw.startsWith("### ");
                String line = raw.replaceFirst("^#{1,3} ", "").replaceFirst("^- ", "  -  ");
                int size = titleLine ? 20 : section ? 14 : subsection ? 12 : 10;
                float leading = titleLine ? 29 : section ? 24 : subsection ? 20 : 16;
                if (raw.isBlank()) { y -= 4; continue; }
                for (String wrapped : wrap(line, typeface, size, 490)) {
                    if (page == null || y < 78) {
                        if (stream != null) stream.close();
                        page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        stream = new PDPageContentStream(doc, page);
                        stream.setNonStrokingColor(new Color(55, 49, 87));
                        stream.addRect(0, 808, PDRectangle.A4.getWidth(), 34);
                        stream.fill();
                        stream.beginText();
                        stream.setFont(typeface, 10);
                        stream.setNonStrokingColor(Color.WHITE);
                        stream.newLineAtOffset(50, 821);
                        stream.showText("WEBTEST  /  测试向导");
                        stream.endText();
                        y = 744;
                    }
                    stream.beginText();
                    stream.setFont(typeface, size);
                    stream.setNonStrokingColor(titleLine || section ? new Color(55, 49, 87)
                        : subsection ? new Color(69, 67, 80) : new Color(53, 55, 65));
                    stream.newLineAtOffset(50, y);
                    stream.showText(wrapped.isEmpty() ? " " : wrapped);
                    stream.endText();
                    y -= leading;
                }
                y -= titleLine ? 17 : section ? 10 : subsection ? 5 : 2;
            }
            if (stream != null) stream.close();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("测试向导 PDF 导出失败", error);
        }
    }

    private Path fontPath() {
        List<String> choices = List.of(configuredFont, "C:/Windows/Fonts/simhei.ttf",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
            "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttf");
        return choices.stream().filter(s -> !s.isBlank()).map(Path::of)
            .filter(Files::isRegularFile).findFirst().orElseThrow(() -> new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE, "PDF_FONT_MISSING",
                "服务器缺少中文 PDF 字体，请配置 REPORT_PDF_FONT"));
    }

    private static List<String> wrap(String text, PDType0Font font, int size, int maxWidth) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            String part = new String(Character.toChars(codePoint));
            offset += Character.charCount(codePoint);
            if (font.getStringWidth(current + part) / 1000 * size > maxWidth && !current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
            }
            current.append(part);
        }
        lines.add(current.toString());
        return lines;
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "无" : value;
    }
}
