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
    private final String configuredFont;
    private final Path screenshotRoot;
    public ReportExporter(SettingsService settings,
        @Value("${app.reports.pdf-font:}") String font,
        @Value("${app.reports.screenshot-dir:./data/screenshots}") String screenshotDir) {
        this.settings = settings;
        this.configuredFont = font;
        this.screenshotRoot = Path.of(screenshotDir).toAbsolutePath().normalize();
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

    /** 邮件正文使用的 HTML 报告。失败截图以内联 data URI 展示，便于直接阅读。 */
    public String html(ReportResponse report, String title, String analysis) {
        RunResponse run = report.run();
        StringBuilder out = new StringBuilder();
        out.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">")
            .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            .append("<title>").append(htmlSafe(title)).append("</title></head>")
            .append("<body style=\"margin:0;padding:24px;background:#f4f5f7;font-family:'Microsoft YaHei',Arial,sans-serif;color:#272a31;\">")
            .append("<div style=\"max-width:860px;margin:0 auto;background:#fff;border:1px solid #e3e5ea;border-radius:10px;overflow:hidden;\">")
            .append("<div style=\"background:#373157;color:#fff;padding:20px 26px;\">")
            .append("<div style=\"font-size:12px;letter-spacing:2px;opacity:.85;\">WEBTEST · 自动化测试报告</div>")
            .append("<h1 style=\"margin:6px 0 0;font-size:22px;\">").append(htmlSafe(title)).append("</h1></div>")
            .append("<div style=\"padding:22px 26px;\">");
        String statusColor = "PASSED".equals(run.status()) ? "#168766" : "FAILED".equals(run.status()) ? "#c0392b" : "#8a6d3b";
        out.append("<div style=\"display:flex;align-items:center;gap:12px;margin-bottom:16px;\">")
            .append("<span style=\"display:inline-block;padding:4px 12px;border-radius:999px;background:")
            .append(statusColor).append(";color:#fff;font-size:13px;\">")
            .append(htmlSafe(stateLabel(run.status()))).append("</span>")
            .append("<span style=\"color:#5a5f6b;font-size:13px;\">报告编号 WT-").append(run.id())
            .append(" · 生成于 ").append(htmlSafe(time(report.generatedAt()))).append("</span></div>");
        out.append("<table style=\"width:100%;border-collapse:collapse;font-size:13px;margin-bottom:18px;\">");
        overviewRow(out, "项目", safe(report.projectName()) + "（#" + run.projectId() + "）");
        overviewRow(out, "用例", safe(report.caseTitle()) + "（#" + run.caseId() + " v" + run.caseVersion() + "）");
        overviewRow(out, "目标站点", safe(report.targetUrl()) + safe(report.pagePath()));
        overviewRow(out, "执行时间", time(run.startedAt()) + " 至 " + time(run.finishedAt()));
        overviewRow(out, "通过 / 失败", run.passedCount() + " / " + run.failedCount());
        overviewRow(out, "失败原因", safe(run.failureReason()));
        out.append("</table>");
        out.append("<h2 style=\"font-size:16px;color:#373157;border-left:4px solid #a995eb;padding-left:9px;\">测试数据</h2>")
            .append("<table style=\"width:100%;border-collapse:collapse;font-size:12px;margin-bottom:18px;\">");
        if (report.testData() == null || report.testData().isEmpty()) {
            overviewRow(out, "测试数据", "本次运行没有运行时测试数据");
        } else {
            for (var entry : report.testData().entrySet()) overviewRow(out, entry.getKey(), entry.getValue());
        }
        out.append("</table>");
        out.append("<h2 style=\"font-size:16px;color:#373157;border-left:4px solid #a995eb;padding-left:9px;\">执行结论</h2>")
            .append("<p style=\"font-size:13px;line-height:1.8;color:#3b3f49;\">").append(htmlSafe(safe(report.summary()))).append("</p>");
        out.append("<h2 style=\"font-size:16px;color:#373157;border-left:4px solid #a995eb;padding-left:9px;\">步骤记录</h2>")
            .append("<table style=\"width:100%;border-collapse:collapse;font-size:12px;\">")
            .append("<tr style=\"background:#f1f2f5;color:#4b4f59;\"><th style=\"padding:8px;text-align:left;\">#</th>")
            .append("<th style=\"padding:8px;text-align:left;\">动作</th><th style=\"padding:8px;text-align:left;\">结果</th>")
            .append("<th style=\"padding:8px;text-align:left;\">说明</th><th style=\"padding:8px;text-align:left;\">耗时</th></tr>");
        for (StepResult step : report.steps()) {
            boolean failed = "FAILED".equals(step.status());
            out.append("<tr style=\"border-top:1px solid #eceef2;\">")
                .append("<td style=\"padding:8px;\">").append(step.stepIndex()).append("</td>")
                .append("<td style=\"padding:8px;\">").append(htmlSafe(step.action())).append("</td>")
                .append("<td style=\"padding:8px;color:").append(failed ? "#c0392b" : "#168766").append(";font-weight:600;\">")
                .append(failed ? "失败" : "通过").append("</td>")
                .append("<td style=\"padding:8px;\">").append(htmlSafe(step.message())).append("</td>")
                .append("<td style=\"padding:8px;white-space:nowrap;\">").append(step.durationMs()).append(" ms</td></tr>");
            if (failed) {
                out.append("<tr><td colspan=\"5\" style=\"padding:8px 10px 12px 36px;background:#fdf6f5;font-size:12px;color:#6b4a45;\">")
                    .append("页面：").append(htmlSafe(safe(step.pageUrl())))
                    .append(" · 预期：").append(htmlSafe(safe(step.expectedSummary())))
                    .append(" · 实际：").append(htmlSafe(safe(step.actualSummary())))
                    .append(" · 阶段：").append(htmlSafe(safe(step.failureStage())))
                    .append("</td></tr>");
            }
        }
        out.append("</table>");
        out.append("<h2 style=\"font-size:16px;color:#373157;border-left:4px solid #a995eb;padding-left:9px;\">分析与建议</h2>")
            .append("<p style=\"font-size:13px;line-height:1.8;color:#3b3f49;white-space:pre-wrap;\">")
            .append(htmlSafe(analysis == null || analysis.isBlank() ? "未配置或未完成 AI 分析。" : analysis)).append("</p>");
        boolean shown = false;
        int imageCount = 0;
        for (StepResult step : report.steps()) {
            if (step.screenshotUrl() == null) continue;
            if (imageCount >= 3) break;
            try {
                byte[] image = screenshot(report, step);
                if (image.length > 1_200_000) continue;
                if (!shown) out.append("<h2 style=\"font-size:16px;color:#373157;border-left:4px solid #a995eb;padding-left:9px;\">失败截图</h2>");
                shown = true;
                imageCount++;
                out.append("<div style=\"margin:10px 0 18px;\"><div style=\"font-size:12px;color:#6b707c;margin-bottom:6px;\">步骤 ")
                    .append(step.stepIndex()).append(" 失败截图</div><img alt=\"步骤 ")
                    .append(step.stepIndex()).append(" 失败截图\" style=\"max-width:100%;border:1px solid #dcdfe5;border-radius:6px;\" src=\"data:image/png;base64,")
                    .append(java.util.Base64.getEncoder().encodeToString(image)).append("\"></div>");
            } catch (RuntimeException ignored) { }
        }
        out.append("<p style=\"margin-top:20px;border-top:1px solid #e6e8ec;padding-top:12px;font-size:11px;color:#8a8f99;\">")
            .append("执行状态、计数和步骤记录来自 Playwright；分析文字仅供参考。此邮件由 WebTest 工作台自动发送。</p>")
            .append("</div></div></body></html>");
        return out.toString();
    }

    private static void overviewRow(StringBuilder out, String label, String value) {
        out.append("<tr><td style=\"padding:6px 10px;background:#f7f8fa;color:#666b76;width:110px;\">")
            .append(htmlSafe(label)).append("</td><td style=\"padding:6px 10px;border-bottom:1px solid #eef0f3;\">")
            .append(htmlSafe(value)).append("</td></tr>");
    }

    private static String stateLabel(String status) {
        return switch (status == null ? "" : status) {
            case "PASSED" -> "通过";
            case "FAILED" -> "失败";
            case "CANCELLED" -> "已停止";
            case "RUNNING" -> "执行中";
            default -> status;
        };
    }

    private static String htmlSafe(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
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
        out.append("## 二、测试数据（运行时实际值）\n\n");
        if (report.testData() == null || report.testData().isEmpty()) {
            out.append("本次运行没有运行时测试数据。\n\n");
        } else {
            for (var entry : report.testData().entrySet()) {
                out.append("- `").append(entry.getKey()).append("` = `").append(safe(entry.getValue())).append("`\n");
            }
            out.append("\n");
        }
        out.append("## 三、执行结论\n\n").append(safe(report.summary())).append("\n\n");
        out.append("## 四、步骤记录\n\n");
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
        out.append("## 五、缺陷记录\n\n");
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
        out.append("## 六、分析与建议\n\n");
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
            heading(doc, "二、测试数据（运行时实际值）");
            if (report.testData() == null || report.testData().isEmpty()) {
                paragraph(doc, "本次运行没有运行时测试数据。", 10, false);
            } else {
                XWPFTable dataTable = doc.createTable(1, 2);
                for (var entry : report.testData().entrySet()) {
                    row(dataTable, entry.getKey(), safe(entry.getValue()));
                }
            }
            heading(doc, "三、执行结论");
            paragraph(doc, safe(report.summary()), 11, false);
            heading(doc, "四、步骤记录");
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
            heading(doc, "五、缺陷记录");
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
            heading(doc, "六、分析与建议");
            paragraph(doc, analysis == null || analysis.isBlank() ?
                "未配置或未完成 AI 分析。" : analysis, 11, false);
            boolean hasScreenshot = report.steps().stream().anyMatch(s -> s.screenshotUrl() != null);
            if (hasScreenshot) heading(doc, "七、失败截图");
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
        String name = url.substring(url.lastIndexOf('/') + 1);
        Path path = screenshotRoot.resolve(report.run().id()).resolve(name).normalize();
        if (!path.startsWith(screenshotRoot)) throw new ApiException(HttpStatus.NOT_FOUND,
            "SCREENSHOT_NOT_FOUND", "截图不存在");
        try {
            return Files.readAllBytes(path);
        } catch (IOException error) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SCREENSHOT_NOT_FOUND", "截图不存在");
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

    private static String safe(String text) { return text == null || text.isBlank() ? "无" : text; }
    private static String time(java.time.Instant instant) {
        return instant == null ? "无" : DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai")).format(instant);
    }
}
