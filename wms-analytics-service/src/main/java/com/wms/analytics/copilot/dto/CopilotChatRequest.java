package com.wms.analytics.copilot.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class CopilotChatRequest {

    private String sessionId;

    @NotBlank
    private String message;

    private List<ChatTurn> history = new ArrayList<>();

    @Data
    public static class ChatTurn {
        private String role;    // user | assistant
        private String content;
    }
}