package com.dabsquared.gitlabjenkins.trigger.handler;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.gitlab.api.model.BuildState;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.PushHook;
import com.dabsquared.gitlabjenkins.trigger.exception.NoRevisionToBuildException;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.RevisionParameterAction;
import org.junit.jupiter.api.Test;

class AbstractWebHookTriggerHandlerCompatibilityTest {

    @Test
    void diagnosticOverload_preservesLegacySubclassOverride() {
        LegacyOverrideHandler handler = new LegacyOverrideHandler();

        WebHookTriggerHandler<PushHook> triggerHandler = handler;

        triggerHandler.handle(
                mock(Job.class),
                mock(PushHook.class),
                false,
                mock(BranchFilter.class),
                mock(MergeRequestLabelFilter.class),
                WebhookDiagnosticContext.create());

        assertTrue(handler.legacyHandleCalled);
    }

    private static class LegacyOverrideHandler extends AbstractWebHookTriggerHandler<PushHook> {

        private boolean legacyHandleCalled;

        @Override
        public void handle(
                Job<?, ?> job,
                PushHook hook,
                boolean ciSkip,
                BranchFilter branchFilter,
                MergeRequestLabelFilter mergeRequestLabelFilter) {
            legacyHandleCalled = true;
        }

        @Override
        protected String getTriggerType() {
            return "test";
        }

        @Override
        protected boolean isCiSkip(PushHook hook) {
            return false;
        }

        @Override
        protected CauseData retrieveCauseData(PushHook hook) {
            return null;
        }

        @Override
        protected String getSourceBranch(PushHook hook) {
            return null;
        }

        @Override
        protected String getTargetBranch(PushHook hook) {
            return null;
        }

        @Override
        protected RevisionParameterAction createRevisionParameter(PushHook hook, GitSCM gitSCM)
                throws NoRevisionToBuildException {
            return null;
        }

        @Override
        protected BuildStatusUpdate retrieveBuildStatusUpdate(PushHook hook) {
            return null;
        }
    }
}
