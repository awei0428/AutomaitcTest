package com.graduation.smartwebtest.execution;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.settings.SettingsService;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import javax.imageio.ImageIO;

@Service
public class ReportExporter {
    private final SettingsService settings;
    private final RunService runs;
    private final String configuredFont;
    public ReportExporter(SettingsService settings, RunService runs,
        @Value("${app.reports.pdf-font:}") String font) {
        this.settings = settings;
        this.runs = runs;
        this.configuredFont = font;
    }

    public byte[] export(ReportResponse report, String format, String editedTitle, String editedAnalysis) {
        if (editedAnalysis != null && editedAnalysis.length() > 5000)
            throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_EDIT_TOO_LONG", "临时修改内容过长");
        String analysis = editedAnalysis == null ? report.aiAnalysis() : editedAnalysis;
        String title = editedTitle == null ? settings.config().reportTitle() : editedTitle.trim();
        if (title.isBlank() || title.length() > 150 || title.contains("\n"))
            throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_TITLE_INVALID", "报告标题不合法");
        return switch (format) {
            case "md" -> markdown(report, title, analysis, false).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            case "mdzip" -> markdownPackage(report, title, analysis);
            case "docx" -> word(report, title, analysis);
            case "pdf" -> pdf(report, title, analysis);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_FORMAT_INVALID",
                "仅支持 md、mdzip、docx、pdf");
        };
    }

    private String markdown(ReportResponse report, String title, String analysis, boolean portable) {
        RunResponse run = report.run();
        StringBuilder out = new StringBuilder("# ").append(title).append("\n\n");
        out.append("报告编号：WT-").append(run.id()).append("  |  生成时间：")
            .append(time(report.generatedAt())).append("\n\n");
        out.append("## 一、测试概况\n\n");
        out.append("- 项目：").append(safe(report.projectName())).append("\n");
        out.append("- 用例：").append(safe(report.caseTitle())).append("\n");
        out.append("- 目标站点：").append(safe(report.targetUrl())).append("\n");
        out.append("- 页面路径：").append(safe(report.pagePath())).append("\n");
        out.append("- 执行编号：").append(run.id()).append("\n");
        out.append("- 项目编号：").append(run.projectId()).append("\n");
        out.append("- 用例编号及版本：").append(run.caseId()).append(" / v").append(run.caseVersion()).append("\n");
        out.append("- 执行状态：").append(run.status()).append("\n");
        out.append("- 开始时间：").append(time(run.startedAt())).append("\n");
        out.append("- 结束时间：").append(time(run.finishedAt())).append("\n");
        out.append("- 通过步骤：").append(run.passedCount()).append("\n");
        out.append("- 失败步骤：").append(run.failedCount()).append("\n");
        out.append("- 失败原因：").append(safe(run.failureReason())).append("\n\n");
        out.append("## 二、执行结论\n\n").append(safe(report.summary())).append("\n\n");
        out.append("## 三、步骤记录\n\n");
        for (StepResult step : report.steps()) {
            out.append("### 步骤 ").append(step.stepIndex()).append("：")
                .append(step.action()).append("\n\n");
            out.append("- 目标元素：").append(safe(step.targetElementId())).append("\n");
            out.append("- 状态：").append(step.status()).append("\n");
            out.append("- 耗时：").append(step.durationMs()).append(" ms\n");
            out.append("- 记录：").append(safe(step.message())).append("\n");
            out.append("- 页面：").append(safe(step.pageUrl())).append("\n");
            out.append("- 预期：").append(safe(step.expectedSummary())).append("\n");
            out.append("- 实际：").append(safe(step.actualSummary())).append("\n");
            if (step.failureStage() != null)
                out.append("- 失败阶段：").append(step.failureStage()).append("\n");
            if (step.screenshotUrl() != null)
                out.append("- 失败截图：[").append("查看截图").append("](")
                    .append(portable ? "screenshots/step-" + step.stepIndex() + ".png" : step.screenshotUrl())
                    .append(")\n");
            out.append("\n");
        }
        out.append("## 四、缺陷记录\n\n");
        boolean hasDefect = false;
        for (StepResult step : report.steps()) {
            if (!step.status().equals("FAILED")) continue;
            hasDefect = true;
            out.append("### BUG-").append(run.id()).append("-").append(step.stepIndex()).append("\n\n");
            out.append("- 严重程度：待人工评估\n");
            out.append("- 复现位置：").append(safe(step.pageUrl())).append("\n");
            out.append("- 失败步骤：").append(step.stepIndex()).append(" · ").append(step.action()).append("\n");
            out.append("- 预期：").append(safe(step.expectedSummary())).append("\n");
            out.append("- 实际：").append(safe(step.actualSummary())).append("\n");
            out.append("- 诊断：").append(safe(step.message())).append("\n\n");
        }
        if (!hasDefect) out.append("本次执行没有记录到失败步骤。\n\n");
        out.append("## 五、分析与建议\n\n");
        out.append(analysis == null || analysis.isBlank() ? "未配置或未完成 AI 分析。" : analysis).append("\n\n");
        out.append("> 执行状态、计数和步骤记录来自 Playwright；分析文字仅供参考。\n");
        return out.toString();
    }

    private byte[] markdownPackage(ReportResponse report, String title, String analysis) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, java.nio.charset.StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("report.md"));
            zip.write(markdown(report, title, analysis, true).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            for (StepResult step : report.steps()) {
                if (step.screenshotUrl() == null) continue;
                zip.putNextEntry(new ZipEntry("screenshots/step-" + step.stepIndex() + ".png"));
                zip.write(screenshot(report, step));
                zip.closeEntry();
            }
            zip.finish();
            return out.toByteArray();
        } catch (IOException error) { throw new IllegalStateException("Markdown 证据包导出失败", error); }
    }

    private byte[] word(ReportResponse report, String title, String analysis) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            paragraph(doc, title, 18, true);
            heading(doc, "一、测试概况");
            RunResponse run = report.run();
            XWPFTable table = doc.createTable(1, 2);
            row(table, "执行编号", run.id());
            row(table, "项目", safe(report.projectName()) + "（#" + run.projectId() + "）");
            row(table, "用例", safe(report.caseTitle()) + "（#" + run.caseId() + " v" + run.caseVersion() + "）");
            row(table, "目标页面", safe(report.targetUrl()) + safe(report.pagePath()));
            row(table, "项目 / 用例", run.projectId() + " / " + run.caseId() + " v" + run.caseVersion());
            row(table, "状态", run.status());
            row(table, "执行时间", time(run.startedAt()) + " 至 " + time(run.finishedAt()));
            row(table, "通过 / 失败", run.passedCount() + " / " + run.failedCount());
            row(table, "失败原因", safe(run.failureReason()));
            heading(doc, "二、执行结论");
            paragraph(doc, safe(report.summary()), 11, false);
            heading(doc, "三、步骤记录");
            for (StepResult step : report.steps()) {
                paragraph(doc, "步骤 " + step.stepIndex() + "  " + step.action() + "  " +
                    step.status() + "  " + step.durationMs() + " ms", 11, true);
                paragraph(doc, "目标：" + safe(step.targetElementId()) + "；" +
                    safe(step.message()), 10, false);
                paragraph(doc, "预期：" + safe(step.expectedSummary()) + "\n实际：" +
                    safe(step.actualSummary()) + "\n页面：" + safe(step.pageUrl()), 10, false);
                if (step.screenshotUrl() != null)
                    paragraph(doc, "失败截图：" + step.screenshotUrl(), 10, false);
            }
            heading(doc, "四、缺陷记录");
            boolean hasDefect = false;
            for (StepResult step : report.steps()) {
                if (!step.status().equals("FAILED")) continue;
                hasDefect = true;
                paragraph(doc, "BUG-" + run.id() + "-" + step.stepIndex() + " · 严重程度待人工评估", 11, true);
                paragraph(doc, "复现位置：" + safe(step.pageUrl()) + "\n预期：" +
                    safe(step.expectedSummary()) + "\n实际：" + safe(step.actualSummary()) +
                    "\n诊断：" + safe(step.message()), 10, false);
            }
            if (!hasDefect) paragraph(doc, "本次执行没有记录到失败步骤。", 10, false);
            heading(doc, "五、分析与建议");
            paragraph(doc, analysis == null || analysis.isBlank() ?
                "未配置或未完成 AI 分析。" : analysis, 11, false);
            boolean hasScreenshot = report.steps().stream().anyMatch(s -> s.screenshotUrl() != null);
            if (hasScreenshot) heading(doc, "六、失败截图");
            for (StepResult step : report.steps()) {
                if (step.screenshotUrl() == null) continue;
                byte[] image = screenshot(report, step);
                var bitmap = ImageIO.read(new ByteArrayInputStream(image));
                if (bitmap == null) continue;
                int width = Math.min(500, bitmap.getWidth());
                int height = Math.max(1, width * bitmap.getHeight() / bitmap.getWidth());
                paragraph(doc, "步骤 " + step.stepIndex() + " 失败截图", 11, true);
                doc.createParagraph().createRun().addPicture(new ByteArrayInputStream(image),
                    Document.PICTURE_TYPE_PNG, "step-" + step.stepIndex() + ".png",
                    Units.pixelToEMU(width), Units.pixelToEMU(height));
            }
            paragraph(doc, "执行状态、计数和步骤记录来自 Playwright；分析文字仅供参考。", 9, false);
            doc.write(out);
            return out.toByteArray();
        } catch (Exception error) { throw new IllegalStateException("Word 导出失败", error); }
    }

    private static void row(XWPFTable table, String label, String value) {
        var row = table.getNumberOfRows() == 1 && table.getRow(0).getCell(0).getText().isBlank()
            ? table.getRow(0) : table.createRow();
        row.getCell(0).setText(label);
        row.getCell(1).setText(value);
    }

    private static void heading(XWPFDocument doc, String text) { paragraph(doc, text, 14, true); }
    private static void paragraph(XWPFDocument doc, String text, int size, boolean bold) {
        XWPFParagraph paragraph = doc.createParagraph();
        XWPFRun run = paragraph.createRun();
        run.setFontFamily("Microsoft YaHei");
        run.setFontSize(size);
        run.setBold(bold);
        String[] lines = text.split("\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) run.addBreak();
            run.setText(lines[i]);
        }
    }

    private byte[] pdf(ReportResponse report, String title, String analysis) {
        List<String> lines = List.of(markdown(report, title, analysis, false).split("\n"));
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
                float gap = titleLine ? 17 : section ? 10 : subsection ? 5 : 2;
                if (raw.isBlank()) { y -= 4; continue; }
                for (String wrapped : wrap(line, typeface, size, 490)) {
                    if (page == null || y < 78) {
                        if (stream != null) stream.close();
                        page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        stream = new PDPageContentStream(doc, page);
                        pdfPageHeader(stream, typeface);
                        y = 744;
                    }
                    if (section) {
                        stream.setStrokingColor(new Color(206, 208, 215));
                        stream.moveTo(50, y + 9);
                        stream.lineTo(545, y + 9);
                        stream.stroke();
                        y -= 5;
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
                y -= gap;
            }
            for (StepResult step : report.steps()) {
                if (step.screenshotUrl() == null) continue;
                byte[] image = screenshot(report, step);
                var bitmap = ImageIO.read(new ByteArrayInputStream(image));
                if (bitmap == null) continue;
                float width = Math.min(490, bitmap.getWidth());
                float height = width * bitmap.getHeight() / bitmap.getWidth();
                if (height > 650) { height = 650; width = height * bitmap.getWidth() / bitmap.getHeight(); }
                if (page == null || y < height + 100) {
                    if (stream != null) stream.close();
                    page = new PDPage(PDRectangle.A4);
                    doc.addPage(page);
                    stream = new PDPageContentStream(doc, page);
                    pdfPageHeader(stream, typeface);
                    y = 744;
                }
                stream.beginText();
                stream.setFont(typeface, 12);
                stream.setNonStrokingColor(new Color(55, 49, 87));
                stream.newLineAtOffset(50, y);
                stream.showText("步骤 " + step.stepIndex() + " 失败截图");
                stream.endText();
                y -= 25;
                stream.drawImage(PDImageXObject.createFromByteArray(doc, image,
                    "step-" + step.stepIndex()), 50, y - height, width, height);
                y -= height + 20;
            }
            if (stream != null) stream.close();
            for (int index = 0; index < doc.getNumberOfPages(); index++) {
                try (PDPageContentStream footer = new PDPageContentStream(doc, doc.getPage(index),
                    PDPageContentStream.AppendMode.APPEND, true)) {
                    footer.setStrokingColor(new Color(206, 208, 215));
                    footer.moveTo(50, 54);
                    footer.lineTo(545, 54);
                    footer.stroke();
                    footer.beginText();
                    footer.setFont(typeface, 9);
                    footer.setNonStrokingColor(new Color(117, 119, 127));
                    footer.newLineAtOffset(50, 37);
                    footer.showText("WebTest · WT-" + report.run().id() + " · " + (index + 1)
                        + " / " + doc.getNumberOfPages());
                    footer.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException error) { throw new IllegalStateException("PDF 导出失败", error); }
    }

    private static void pdfPageHeader(PDPageContentStream stream, PDType0Font font) throws IOException {
        stream.setNonStrokingColor(new Color(55, 49, 87));
        stream.addRect(0, 808, PDRectangle.A4.getWidth(), 34);
        stream.fill();
        stream.beginText();
        stream.setFont(font, 10);
        stream.setNonStrokingColor(Color.WHITE);
        stream.newLineAtOffset(50, 821);
        stream.showText("WEBTEST  /  测试执行与缺陷报告");
        stream.endText();
    }

    private byte[] screenshot(ReportResponse report, StepResult step) {
        String url = step.screenshotUrl();
        return runs.screenshot(Long.parseLong(report.run().id()),
            url.substring(url.lastIndexOf('/') + 1));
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

    private static String safe(String text) { return text == null || text.isBlank() ? "无" : text; }
    private static String time(java.time.Instant instant) {
        return instant == null ? "无" : DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai")).format(instant);
    }
}
