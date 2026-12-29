package com.dabsquared.gitlabjenkins.trigger.handler.pipeline;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import com.dabsquared.gitlabjenkins.gitlab.hook.model.PipelineHook;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class NopPipelineHookTriggerHandlerTest {

    @Test
    void handle_logsCorrelatedDisabledDiagnostic() {
        Logger logger = Logger.getLogger(NopPipelineHookTriggerHandler.class.getName());
        TestLogHandler logHandler = new TestLogHandler();
        Level previousLevel = logger.getLevel();
        WebhookDiagnosticContext context = WebhookDiagnosticContext.create();

        logger.setLevel(Level.FINEST);
        logger.addHandler(logHandler);

        try {
            new NopPipelineHookTriggerHandler().handle(
                    mock(Job.class),
                    mock(PipelineHook.class),
                    false,
                    mock(BranchFilter.class),
                    mock(MergeRequestLabelFilter.class),
                    context);

            assertEquals(1, logHandler.records.size());

            LogRecord record = logHandler.records.get(0);
            assertEquals(Level.FINEST, record.getLevel());
            assertEquals("Webhook [id={0}] {1}", record.getMessage());
            assertArrayEquals(
                    new Object[] {context.getCorrelationId(), "pipeline trigger disabled"},
                    record.getParameters());
        } finally {
            logger.removeHandler(logHandler);
            logger.setLevel(previousLevel);
        }
    }

    private static class TestLogHandler extends Handler {
        private final List<LogRecord> records = new ArrayList<>();

        TestLogHandler() {
            setLevel(Level.ALL);
        }

        @Override
        public void publish(LogRecord record) {
            if (isLoggable(record)) {
                records.add(record);
            }
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }
}
