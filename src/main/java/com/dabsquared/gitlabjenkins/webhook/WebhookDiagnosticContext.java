package com.dabsquared.gitlabjenkins.webhook;

import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class WebhookDiagnosticContext {

    private final String correlationId;

    private WebhookDiagnosticContext() {
        this.correlationId = UUID.randomUUID().toString();
    }

    public static WebhookDiagnosticContext create() {
        return new WebhookDiagnosticContext();
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void log(Logger logger, Level level, String message) {
        logger.log(
                level,
                "Webhook [id={0}] {1}",
                new Object[] {correlationId, message}
        );
    }
}
