package com.dabsquared.gitlabjenkins.trigger.handler.note;

import com.dabsquared.gitlabjenkins.gitlab.hook.model.NoteHook;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author Robin Müller
 */
class NopNoteHookTriggerHandler implements NoteHookTriggerHandler {

    private static final Logger LOGGER = Logger.getLogger(NopNoteHookTriggerHandler.class.getName());

    @Override
    public void handle(
            Job<?, ?> job,
            NoteHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter) {
        // nothing to do
    }

    @Override
    public void handle(
            Job<?, ?> job,
            NoteHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter,
            WebhookDiagnosticContext diagnosticContext) {
        if (diagnosticContext != null) {
            diagnosticContext.log(LOGGER, Level.FINEST, "note trigger disabled");
        }
    }
}
