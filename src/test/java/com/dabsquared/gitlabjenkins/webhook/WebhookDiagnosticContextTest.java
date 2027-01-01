package com.dabsquared.gitlabjenkins.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dabsquared.gitlabjenkins.testing.TestLogHandler;
import java.text.MessageFormat;
import java.util.UUID;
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

        TestLogHandler logHandler = new TestLogHandler();
        logger.addHandler(logHandler);

        try {
            context.log(logger, Level.FINEST, "Webhook received");

            assertEquals(1, logHandler.getRecords().size());

            LogRecord record = logHandler.getRecords().get(0);
            String formattedMessage =
                    MessageFormat.format(record.getMessage(), record.getParameters());

            assertTrue(formattedMessage.contains(context.getCorrelationId()));
            assertTrue(formattedMessage.contains("Webhook received"));
            assertEquals(Level.FINEST, record.getLevel());
        } finally {
            logger.removeHandler(logHandler);
        }
    }
}
