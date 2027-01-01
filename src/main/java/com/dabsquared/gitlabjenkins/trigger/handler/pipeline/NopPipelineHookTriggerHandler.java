package com.dabsquared.gitlabjenkins.trigger.handler.pipeline;

import com.dabsquared.gitlabjenkins.gitlab.hook.model.PipelineHook;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author Milena Zachow
 */
class NopPipelineHookTriggerHandler implements PipelineHookTriggerHandler {

    private static final Logger LOGGER = Logger.getLogger(NopPipelineHookTriggerHandler.class.getName());

    @Override
    public void handle(
            Job<?, ?> job,
            PipelineHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter) {}

    @Override
    public void handle(
            Job<?, ?> job,
            PipelineHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter,
            WebhookDiagnosticContext diagnosticContext) {
        if (diagnosticContext != null) {
            diagnosticContext.log(LOGGER, Level.FINEST, "pipeline trigger disabled");
        }
    }
}
