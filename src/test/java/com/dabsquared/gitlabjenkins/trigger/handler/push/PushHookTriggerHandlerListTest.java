package com.dabsquared.gitlabjenkins.trigger.handler.push;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.dabsquared.gitlabjenkins.gitlab.hook.model.PushHook;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import org.junit.jupiter.api.Test;

class PushHookTriggerHandlerListTest {

    @Test
    void handle_forwardsDiagnosticContextToAllHandlers() {
        PushHookTriggerHandler firstHandler = mock(PushHookTriggerHandler.class);
        PushHookTriggerHandler secondHandler = mock(PushHookTriggerHandler.class);

        PushHookTriggerHandlerList handlerList =
                new PushHookTriggerHandlerList(java.util.List.of(firstHandler, secondHandler));

        Job<?, ?> job = mock(Job.class);
        PushHook hook = mock(PushHook.class);
        BranchFilter branchFilter = mock(BranchFilter.class);
        MergeRequestLabelFilter mergeRequestLabelFilter = mock(MergeRequestLabelFilter.class);
        WebhookDiagnosticContext diagnosticContext = WebhookDiagnosticContext.create();

        handlerList.handle(
                job,
                hook,
                false,
                branchFilter,
                mergeRequestLabelFilter,
                diagnosticContext);

        verify(firstHandler).handle(
                job, hook, false, branchFilter, mergeRequestLabelFilter, diagnosticContext);

        verify(secondHandler).handle(
                job, hook, false, branchFilter, mergeRequestLabelFilter, diagnosticContext);
    }

    @Test
    void handle_legacyMethodForwardsNullDiagnosticContext() {
        PushHookTriggerHandler handler = mock(PushHookTriggerHandler.class);

        PushHookTriggerHandlerList handlerList =
                new PushHookTriggerHandlerList(java.util.List.of(handler));

        Job<?, ?> job = mock(Job.class);
        PushHook hook = mock(PushHook.class);
        BranchFilter branchFilter = mock(BranchFilter.class);
        MergeRequestLabelFilter mergeRequestLabelFilter = mock(MergeRequestLabelFilter.class);

        handlerList.handle(job, hook, false, branchFilter, mergeRequestLabelFilter);

        verify(handler).handle(
                job, hook, false, branchFilter, mergeRequestLabelFilter, null);
    }
}
