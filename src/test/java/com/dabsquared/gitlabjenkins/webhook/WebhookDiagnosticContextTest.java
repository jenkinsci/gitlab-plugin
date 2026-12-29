package com.dabsquared.gitlabjenkins.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.MessageFormat;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class WebhookDiagnosticContextTest {

    @Test
    void create_generatesUniqueCorrelationIds() {
        WebhookDiagnosticContext first = WebhookDiagnosticContext.create();
        WebhookDiagnosticContext second = WebhookDiagnosticContext.create();

        assertNotEquals(first.getCorrelationId(), second.getCorrelationId());
    }

    @Test
    void log_includesCorrelationIdAndMessage() {
        WebhookDiagnosticContext context = WebhookDiagnosticContext.create();

        Logger logger = Logger.getLogger("test." + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);

        LogRecord[] capturedRecord = new LogRecord[1];

        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                capturedRecord[0] = record;
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };

        handler.setLevel(Level.ALL);
        logger.addHandler(handler);

        try {
            context.log(logger, Level.FINEST, "Webhook received");

            assertTrue(capturedRecord[0] != null);

            String formattedMessage = MessageFormat.format(
                    capturedRecord[0].getMessage(),
                    capturedRecord[0].getParameters());

            assertTrue(formattedMessage.contains(context.getCorrelationId()));
            assertTrue(formattedMessage.contains("Webhook received"));
            assertEquals(Level.FINEST, capturedRecord[0].getLevel());
        } finally {
            logger.removeHandler(handler);
        }
    }
}
