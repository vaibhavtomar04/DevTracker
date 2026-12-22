package com.devtrack.api.services;

import com.devtrack.api.dto.EmailRequestVo;
import com.devtrack.api.dto.ResponseVo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Dispatches DevTracker notification emails directly via the Resend HTTP API
 * using the verified devtracker.tech domain configured in Mailflare.
 */
@Service
@Slf4j
public class ResendEmailClient {

    @Value("${devtrack.mail.provider:resend}")
    private String mailProvider;

    @Value("${resend.api-key:}")
    private String resendApiKey;

    @Value("${resend.base-url:https://api.resend.com}")
    private String resendBaseUrl;

    @Value("${resend.default-from-name:DevTracker}")
    private String defaultFromName;

    @Value("${testing.mail.sender:noreply@devtracker.tech}")
    private String fallbackSender;

    public boolean isEnabled() {
        return "resend".equalsIgnoreCase(mailProvider != null ? mailProvider.trim() : "")
                && resendApiKey != null
                && !resendApiKey.isBlank();
    }

    public ResponseVo send(EmailRequestVo request) {
        if (!isEnabled()) {
            throw new IllegalStateException("Resend is not enabled or RESEND_API_KEY is missing.");
        }

        List<String> toList = splitAddresses(request.getTo());
        if (toList.isEmpty()) {
            throw new IllegalArgumentException("Email recipient (to) is empty.");
        }

        String rawSender = (request.getSender() != null && !request.getSender().isBlank())
                ? request.getSender().trim()
                : fallbackSender;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", formatFrom(rawSender));
        payload.put("to", toList);

        List<String> ccList = splitAddresses(request.getCc());
        if (!ccList.isEmpty()) {
            payload.put("cc", ccList);
        }

        List<String> bccList = splitAddresses(request.getBcc());
        if (!bccList.isEmpty()) {
            payload.put("bcc", bccList);
        }

        if (request.getReplyTo() != null && !request.getReplyTo().isBlank()) {
            payload.put("reply_to", request.getReplyTo().trim());
        }

        payload.put("subject", request.getSubject() != null ? request.getSubject() : "DevTracker Notification");
        payload.put("html", request.getBody() != null ? request.getBody() : "");

        if (request.getAttachmentData() != null && !request.getAttachmentData().isBlank()
                && request.getAttachmentName() != null && !request.getAttachmentName().isBlank()) {
            Map<String, Object> attachment = new LinkedHashMap<>();
            attachment.put("filename", request.getAttachmentName().trim());
            attachment.put("content", request.getAttachmentData().trim());
            payload.put("attachments", List.of(attachment));
        }

        String baseUrl = (resendBaseUrl != null && !resendBaseUrl.isBlank())
                ? resendBaseUrl.trim().replaceAll("/+$", "")
                : "https://api.resend.com";

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        RestTemplate restTemplate = new RestTemplate(factory);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(resendApiKey.trim());
        headers.add("Accept", MediaType.APPLICATION_JSON_VALUE);

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(payload, headers);
        ResponseEntity<Map> responseEntity = restTemplate.exchange(
                URI.create(baseUrl + "/emails"),
                HttpMethod.POST,
                entity,
                Map.class
        );

        String messageId = null;
        if (responseEntity.getBody() != null && responseEntity.getBody().get("id") != null) {
            messageId = String.valueOf(responseEntity.getBody().get("id"));
        }
        if (messageId == null || messageId.isBlank()) {
            messageId = "RESEND-" + System.currentTimeMillis();
        }

        log.info("Resend email sent | from={} | to={} | id={}", rawSender, toList, messageId);
        return ResponseVo.builder()
                .statusCode("0000")
                .statusType("SUCCESS")
                .statusDescription("Sent via Resend")
                .requestId(request.getRequestId())
                .originalMessageId(messageId)
                .build();
    }

    private String formatFrom(String sender) {
        if (sender.contains("<") && sender.contains(">")) {
            return sender;
        }
        if (defaultFromName != null && !defaultFromName.isBlank()) {
            return defaultFromName.trim() + " <" + sender + ">";
        }
        return sender;
    }

    private List<String> splitAddresses(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split("[,;]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }
}
