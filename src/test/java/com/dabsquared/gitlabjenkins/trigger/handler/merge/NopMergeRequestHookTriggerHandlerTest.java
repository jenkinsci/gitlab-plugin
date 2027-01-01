package com.dabsquared.gitlabjenkins.trigger.handler.merge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dabsquared.gitlabjenkins.gitlab.hook.model.MergeRequestHook;
import com.dabsquared.gitlabjenkins.testing.TestLogHandler;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class NopMergeRequestHookTriggerHandlerTest {

    @Test
    void handle_withDiagnosticContext_logsTriggerDisabled() {
        Logger logger = Logger.getLogger(NopMergeRequestHookTriggerHandler.class.getName());
        TestLogHandler logHandler = new TestLogHandler();
        Level previousLevel = logger.getLevel();

        logger.setLevel(Level.FINEST);
        logger.addHandler(logHandler);

        try {
            WebhookDiagnosticContext diagnosticContext = WebhookDiagnosticContext.create();

            NopMergeRequestHookTriggerHandler handler = new NopMergeRequestHookTriggerHandler();

            handler.handle(
                    Mockito.mock(Job.class),
                    Mockito.mock(MergeRequestHook.class),
                    false,
                    Mockito.mock(BranchFilter.class),
                    Mockito.mock(MergeRequestLabelFilter.class),
                    diagnosticContext);

            assertEquals(1, logHandler.getRecords().size());

            var record = logHandler.getRecords().get(0);
            assertEquals(Level.FINEST, record.getLevel());
            assertEquals("Webhook [id={0}] {1}", record.getMessage());
            assertEquals(diagnosticContext.getCorrelationId(), record.getParameters()[0]);
            assertEquals("merge request trigger disabled", record.getParameters()[1]);
        } finally {
            logger.removeHandler(logHandler);
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void handle_withoutDiagnosticContext_doesNothing() {
        NopMergeRequestHookTriggerHandler handler = new NopMergeRequestHookTriggerHandler();

        assertDoesNotThrow(() -> handler.handle(
                Mockito.mock(Job.class),
                Mockito.mock(MergeRequestHook.class),
                false,
                Mockito.mock(BranchFilter.class),
                Mockito.mock(MergeRequestLabelFilter.class)));
    }
}
