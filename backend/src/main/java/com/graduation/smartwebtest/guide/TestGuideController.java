package com.graduation.smartwebtest.guide;

import java.net.URI;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class TestGuideController {
    private final TestGuideService guides;
    private final TestGuideExporter exporter;

    public TestGuideController(TestGuideService guides, TestGuideExporter exporter) {
        this.guides = guides;
        this.exporter = exporter;
    }

    @GetMapping("/projects/{projectId}/test-guides")
    public List<GuideView> list(@PathVariable long projectId) {
        return guides.list(projectId);
    }

    @PostMapping("/projects/{projectId}/test-guides")
    public ResponseEntity<GuideView> create(@PathVariable long projectId, @RequestBody GuideRequest request) {
        GuideView created = guides.create(projectId, request);
        return ResponseEntity.created(URI.create("/api/v1/test-guides/" + created.id())).body(created);
    }

    @GetMapping("/test-guides/{guideId}")
    public GuideView get(@PathVariable long guideId) {
        return guides.get(guideId);
    }

    @PutMapping("/test-guides/{guideId}")
    public GuideView update(@PathVariable long guideId, @RequestBody GuideRequest request) {
        return guides.update(guideId, request);
    }

    @DeleteMapping("/test-guides/{guideId}")
    public GuideView archive(@PathVariable long guideId) {
        return guides.archive(guideId);
    }

    @GetMapping("/test-guides/{guideId}/export")
    public ResponseEntity<byte[]> export(@PathVariable long guideId,
                                         @RequestParam(defaultValue = "md") String format) {
        GuideView guide = guides.get(guideId);
        byte[] content = exporter.export(guide, format);
        String normalized = format == null ? "md" : format.trim().toLowerCase();
        String extension = switch (normalized) {
            case "docx" -> "docx";
            case "pdf" -> "pdf";
            default -> "md";
        };
        MediaType type = switch (extension) {
            case "docx" -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            case "pdf" -> MediaType.APPLICATION_PDF;
            default -> MediaType.parseMediaType("text/markdown;charset=UTF-8");
        };
        return ResponseEntity.ok()
            .contentType(type)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("test-guide-" + guide.id() + "." + extension).build().toString())
            .body(content);
    }
}
