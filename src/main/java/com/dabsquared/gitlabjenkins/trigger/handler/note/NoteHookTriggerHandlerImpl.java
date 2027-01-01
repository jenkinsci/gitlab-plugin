package com.dabsquared.gitlabjenkins.trigger.handler.note;

import static com.dabsquared.gitlabjenkins.cause.CauseDataBuilder.causeData;
import static com.dabsquared.gitlabjenkins.trigger.handler.builder.generated.BuildStatusUpdateBuilder.buildStatusUpdate;
import static java.util.stream.Collectors.toList;

import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.MergeRequestLabel;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.NoteHook;
import com.dabsquared.gitlabjenkins.trigger.exception.NoRevisionToBuildException;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.trigger.handler.AbstractWebHookTriggerHandler;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.RevisionParameterAction;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;

/**
 * @author Nikolay Ustinov
 */
class NoteHookTriggerHandlerImpl extends AbstractWebHookTriggerHandler<NoteHook> implements NoteHookTriggerHandler {

    private static final Logger LOGGER = Logger.getLogger(NoteHookTriggerHandlerImpl.class.getName());

    private final String noteRegex;

    NoteHookTriggerHandlerImpl(String noteRegex) {
        this.noteRegex = noteRegex;
    }

    @Override
    public void handle(
            Job<?, ?> job,
            NoteHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter) {
        handle(job, hook, ciSkip, branchFilter, mergeRequestLabelFilter, null);
    }

    @Override
    public void handle(
            Job<?, ?> job,
            NoteHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter,
            WebhookDiagnosticContext diagnosticContext) {
        if (isValidTriggerPhrase(hook.getObjectAttributes().getNote(), diagnosticContext)) {
            super.handleWithDiagnosticContext(
                    job, hook, ciSkip, branchFilter, mergeRequestLabelFilter, diagnosticContext);
        }
    }

    @Override
    protected boolean isCiSkip(NoteHook hook) {
        return hook.getMergeRequest() != null
                && hook.getMergeRequest().getDescription() != null
                && hook.getMergeRequest().getDescription().contains("[ci-skip]");
    }

    @Override
    protected String getSourceBranch(NoteHook hook) {
        return hook.getMergeRequest() == null ? null : hook.getMergeRequest().getSourceBranch();
    }

    @Override
    protected String getTargetBranch(NoteHook hook) {
        return hook.getMergeRequest() == null ? null : hook.getMergeRequest().getTargetBranch();
    }

    @Override
    protected String getTriggerType() {
        return "note";
    }

    @Override
    protected CauseData retrieveCauseData(NoteHook hook) {
        return causeData()
                .withActionType(CauseData.ActionType.NOTE)
                .withSourceProjectId(hook.getMergeRequest().getSourceProjectId())
                .withTargetProjectId(hook.getMergeRequest().getTargetProjectId())
                .withBranch(hook.getMergeRequest().getSourceBranch())
                .withSourceBranch(hook.getMergeRequest().getSourceBranch())
                .withUserName(
                        hook.getUser() != null && hook.getUser().getName() != null
                                ? hook.getUser().getName()
                                : hook.getMergeRequest()
                                        .getLastCommit()
                                        .getAuthor()
                                        .getName())
                .withUserUsername(hook.getUser() == null ? null : hook.getUser().getUsername())
                .withUserEmail(hook.getUser() == null ? null : hook.getUser().getEmail())
                .withSourceRepoHomepage(hook.getMergeRequest().getSource().getHomepage())
                .withSourceRepoName(hook.getMergeRequest().getSource().getName())
                .withSourceNamespace(hook.getMergeRequest().getSource().getNamespace())
                .withSourceRepoUrl(hook.getMergeRequest().getSource().getUrl())
                .withSourceRepoSshUrl(hook.getMergeRequest().getSource().getSshUrl())
                .withSourceRepoHttpUrl(hook.getMergeRequest().getSource().getHttpUrl())
                .withMergeRequestTitle(hook.getMergeRequest().getTitle())
                .withMergeRequestDescription(hook.getMergeRequest().getDescription())
                .withMergeRequestId(hook.getMergeRequest().getId())
                .withMergeRequestIid(hook.getMergeRequest().getIid())
                .withMergeRequestState(hook.getMergeRequest().getState().toString())
                .withMergeRequestTargetProjectId(hook.getMergeRequest().getTargetProjectId())
                .withTargetBranch(hook.getMergeRequest().getTargetBranch())
                .withTargetRepoName(hook.getMergeRequest().getTarget().getName())
                .withTargetNamespace(hook.getMergeRequest().getTarget().getNamespace())
                .withTargetRepoSshUrl(hook.getMergeRequest().getTarget().getSshUrl())
                .withTargetRepoHttpUrl(hook.getMergeRequest().getTarget().getHttpUrl())
                .withTriggeredByUser(
                        hook.getMergeRequest().getLastCommit().getAuthor().getName())
                .withLastCommit(hook.getMergeRequest().getLastCommit().getId())
                .withTargetProjectUrl(hook.getMergeRequest().getTarget().getWebUrl())
                .withTriggerPhrase(hook.getObjectAttributes().getNote())
                .withCommentAuthor(
                        hook.getUser() == null ? null : hook.getUser().getUsername())
                .withMergeRequestLabels(
                        hook.getMergeRequest().getLabels() == null
                                ? null
                                : hook.getMergeRequest().getLabels().stream()
                                        .map(MergeRequestLabel::getTitle)
                                        .collect(toList()))
                .build();
    }

    @Override
    protected RevisionParameterAction createRevisionParameter(NoteHook hook, GitSCM gitSCM)
            throws NoRevisionToBuildException {
        return new RevisionParameterAction(retrieveRevisionToBuild(hook), retrieveUrIish(hook));
    }

    @Override
    protected BuildStatusUpdate retrieveBuildStatusUpdate(NoteHook hook) {
        return buildStatusUpdate()
                .withProjectId(hook.getMergeRequest().getSourceProjectId())
                .withSha(hook.getMergeRequest().getLastCommit().getId())
                .withRef(hook.getMergeRequest().getSourceBranch())
                .build();
    }

    private String retrieveRevisionToBuild(NoteHook hook) throws NoRevisionToBuildException {
        if (hook.getMergeRequest() != null
                && hook.getMergeRequest().getLastCommit() != null
                && hook.getMergeRequest().getLastCommit().getId() != null) {

            return hook.getMergeRequest().getLastCommit().getId();
        } else {
            throw new NoRevisionToBuildException();
        }
    }

    private boolean isValidTriggerPhrase(String note, WebhookDiagnosticContext diagnosticContext) {
        if (StringUtils.isEmpty(this.noteRegex)) {
            logDiagnostic(diagnosticContext, "webhook rejected: no trigger phrase pattern configured");
            return false;
        }

        final Pattern pattern = Pattern.compile(this.noteRegex);
        boolean matches = pattern.matcher(note).matches();

        if (matches) {
            logDiagnostic(diagnosticContext, "note matched the configured trigger phrase pattern");
        } else {
            logDiagnostic(
                    diagnosticContext,
                    "webhook rejected: note does not match the configured trigger phrase pattern");
        }

        return matches;
    }

    private void logDiagnostic(WebhookDiagnosticContext diagnosticContext, String message) {
        if (diagnosticContext != null) {
            diagnosticContext.log(LOGGER, Level.FINEST, message);
        } else {
            LOGGER.log(Level.FINEST, message);
        }
    }
}
