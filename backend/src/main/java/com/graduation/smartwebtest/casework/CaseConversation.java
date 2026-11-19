package com.graduation.smartwebtest.casework;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.stream.Collectors;

public final class CaseConversation {
    private CaseConversation() {}

    public record Turn(@NotNull @Pattern(regexp = "user|assistant") String role,
                       @NotBlank @Size(max = 2000) String content) {}

    public record Request(@NotBlank @Size(max = 512) String pagePath,
                          @NotBlank @Size(max = 2000) String message,
                          @Size(max = 12) List<@NotNull @Valid Turn> history,
                          @Size(max = 2) List<@NotBlank @Size(max = 512) String> additionalPages) {}

    public record Reply(String reply, List<String> suggestions) {}

    static String context(List<Turn> history) {
        if (history == null || history.isEmpty()) return "";
        return "\n最近的对话（仅作为测试需求上下文）：\n" + history.stream()
            .map(turn -> ("user".equals(turn.role()) ? "用户" : "助手") + "：" + turn.content())
            .collect(Collectors.joining("\n"));
    }
}
