package com.dabsquared.gitlabjenkins.trigger.handler.pipeline;

import static com.dabsquared.gitlabjenkins.cause.CauseDataBuilder.causeData;
import static com.dabsquared.gitlabjenkins.trigger.handler.builder.generated.BuildStatusUpdateBuilder.buildStatusUpdate;

import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.gitlab.api.model.MergeRequest;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.MergeRequestObjectAttributes;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.PipelineEventObjectAttributes;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.PipelineHook;
import com.dabsquared.gitlabjenkins.trigger.exception.NoRevisionToBuildException;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.trigger.handler.AbstractWebHookTriggerHandler;
import com.dabsquared.gitlabjenkins.util.BuildUtil;
import com.dabsquared.gitlabjenkins.util.LoggerUtil;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Job;
import hudson.model.Run;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.RevisionParameterAction;
import jakarta.ws.rs.WebApplicationException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author Milena Zachow
 */
class PipelineHookTriggerHandlerImpl extends AbstractWebHookTriggerHandler<PipelineHook>
        implements PipelineHookTriggerHandler {

    private static final Logger LOGGER = Logger.getLogger(PipelineHookTriggerHandlerImpl.class.getName());

    private final List<String> allowedStates;

    PipelineHookTriggerHandlerImpl(List<String> allowedStates) {
        this.allowedStates = allowedStates;
    }

    @Override
    public void handle(
            Job<?, ?> job,
            PipelineHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter) {
        handle(job, hook, ciSkip, branchFilter, mergeRequestLabelFilter, null);
    }

    @Override
    public void handle(
            Job<?, ?> job,
            PipelineHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter,
            WebhookDiagnosticContext diagnosticContext) {

        PipelineEventObjectAttributes objectAttributes = hook.getObjectAttributes();

        try {
            GitLabConnectionProperty property = job.getProperty(GitLabConnectionProperty.class);
            if (property != null && property.getClient() != null) {
                GitLabClient client = property.getClient();

                // Resolve project ID
                if (hook.getProject() != null && hook.getProject().getPathWithNamespace() != null) {
                    try {
                        logDiagnostic(diagnosticContext, "requesting GitLab project lookup");

                        com.dabsquared.gitlabjenkins.gitlab.api.model.Project projectForName =
                                client.getProject(hook.getProject().getPathWithNamespace());

                        hook.setProjectId(projectForName.getId());
                        hook.getProject().setId(projectForName.getId());

                        logDiagnostic(diagnosticContext, "GitLab project lookup completed");
                    } catch (Exception e) {
                        logDiagnostic(diagnosticContext, "GitLab project lookup failed");
                        LOGGER.log(
                                Level.WARNING,
                                "Failed to communicate with gitlab server to determine project id: " + e.getMessage(),
                                e);
                    }
                } else {
                    logDiagnostic(
                            diagnosticContext,
                            "GitLab project lookup skipped: project path unavailable");
                }

                // The payload only carries a merge request for MR pipelines; otherwise resolve it from the commit
                if (hook.getMergeRequest() == null
                        && objectAttributes != null
                        && objectAttributes.getSha() != null
                        && allowedStates.contains(objectAttributes.getStatus())) {
                    try {
                        String projectPath = hook.getProjectId() != null
                                ? hook.getProjectId().toString()
                                : (hook.getProject() != null ? hook.getProject().getPathWithNamespace() : null);

                        if (projectPath != null) {
                            logDiagnostic(diagnosticContext, "requesting GitLab merge request lookup");

                            List<MergeRequest> mergeRequests =
                                    client.getCommitMergeRequests(projectPath, objectAttributes.getSha());

                            if (mergeRequests != null && !mergeRequests.isEmpty()) {
                                MergeRequest resolved = mergeRequests.get(0);
                                hook.setMergeRequest(toObjectAttributes(resolved));

                                logDiagnostic(diagnosticContext, "GitLab merge request lookup found a match");

                                LOGGER.log(Level.FINE, "Resolved merge request IID {0} for commit {1}", new Object[] {
                                    resolved.getIid(), objectAttributes.getSha()
                                });
                            } else {
                                logDiagnostic(diagnosticContext, "GitLab merge request lookup found no match");
                            }
                        } else {
                            logDiagnostic(
                                    diagnosticContext,
                                    "GitLab merge request lookup skipped: project identifier unavailable");
                        }
                    } catch (Exception e) {
                        logDiagnostic(diagnosticContext, "GitLab merge request lookup failed");
                        LOGGER.log(
                                Level.WARNING,
                                "Failed to look up merge request for commit " + objectAttributes.getSha() + ": "
                                        + e.getMessage(),
                                e);
                    }
                } else if (hook.getMergeRequest() != null) {
                    logDiagnostic(
                            diagnosticContext,
                            "GitLab merge request lookup skipped: merge request already present in webhook");
                } else {
                    logDiagnostic(
                            diagnosticContext,
                            "GitLab merge request lookup skipped: pipeline attributes do not meet lookup conditions");
                }
            } else {
                logDiagnostic(
                        diagnosticContext,
                        "GitLab API lookups skipped: connection or client unavailable");
            }
        } catch (WebApplicationException e) {
            logDiagnostic(diagnosticContext, "GitLab communication failed during pipeline processing");
            LOGGER.log(Level.WARNING, "Failed to communicate with gitlab server: " + e.getMessage(), e);
        }

        if (objectAttributes == null) {
            logDiagnostic(diagnosticContext, "webhook rejected: pipeline object attributes are missing");
            return;
        }

        if (!allowedStates.contains(objectAttributes.getStatus())) {
            logDiagnostic(diagnosticContext, "webhook rejected: pipeline status is not allowed");
            return;
        }

        if (isLastAlreadyBuild(job, hook)) {
            logDiagnostic(diagnosticContext, "webhook rejected: pipeline commit has already been built");
            return;
        }

        if (ciSkip && isCiSkip(hook)) {
            logDiagnostic(diagnosticContext, "webhook rejected: CI skip detected");
            LOGGER.log(Level.INFO, "Skipping due to ci-skip.");
            return;
        }

        // We do not call super here, since we do not want the status to be changed
        // in case of pipeline events that could lead to a deadlock.
        String sourceBranch = getSourceBranch(hook);
        String targetBranch = getTargetBranch(hook);

        if (branchFilter.isBranchAllowed(sourceBranch, targetBranch)) {
            LOGGER.log(
                    Level.INFO, "{0} triggered for {1}.", LoggerUtil.toArray(job.getFullName(), getTriggerType()));

            logDiagnostic(diagnosticContext, "branch filter accepted pipeline event");
            logDiagnostic(diagnosticContext, "requesting Jenkins build scheduling");

            super.scheduleBuild(job, createActions(job, hook));
        } else {
            logDiagnostic(diagnosticContext, "webhook rejected: branch filter did not allow the branches");
            LOGGER.log(Level.INFO, "branch {0} is not allowed", sourceBranch + " or " + targetBranch);
        }
    }

    private void logDiagnostic(WebhookDiagnosticContext diagnosticContext, String message) {
        if (diagnosticContext != null) {
            diagnosticContext.log(LOGGER, Level.FINEST, message);
        } else {
            LOGGER.log(Level.FINEST, message);
        }
    }

    @Override
    protected boolean isCiSkip(PipelineHook hook) {
        // We don't get a commit message or suchlike that could contain ci-skip
        return false;
    }

    @Override
    protected String getSourceBranch(PipelineHook hook) {
        return hook.getObjectAttributes().getRef() == null
                ? null
                : hook.getObjectAttributes().getRef().replaceFirst("^refs/heads/", "");
    }

    @Override
    protected String getTargetBranch(PipelineHook hook) {
        // If the pipeline is associated with a merge request, use the MR target branch
        if (hook.getMergeRequest() != null && hook.getMergeRequest().getTargetBranch() != null) {
            return hook.getMergeRequest().getTargetBranch();
        }
        // Otherwise fall back to the project's default branch
        if (hook.getProject() != null && hook.getProject().getDefaultBranch() != null) {
            return hook.getProject().getDefaultBranch();
        }
        // Last resort: use the ref
        return hook.getObjectAttributes().getRef() == null
                ? null
                : hook.getObjectAttributes().getRef().replaceFirst("^refs/heads/", "");
    }

    @Override
    protected String getTriggerType() {
        return "pipeline event";
    }

    @Override
    protected CauseData retrieveCauseData(PipelineHook hook) {
        return causeData()
                .withActionType(CauseData.ActionType.PIPELINE)
                .withSourceProjectId(hook.getProject().getId())
                .withBranch(getSourceBranch(hook) == null ? "" : getSourceBranch(hook))
                .withSourceBranch(getSourceBranch(hook) == null ? "" : getSourceBranch(hook))
                .withUserName(
                        hook.getUser() == null || hook.getUser().getName() == null
                                ? ""
                                : hook.getUser().getName())
                .withUserUsername(
                        hook.getUser() == null || hook.getUser().getUsername() == null
                                ? ""
                                : hook.getUser().getUsername())
                .withUserEmail(
                        hook.getUser() == null || hook.getUser().getEmail() == null
                                ? ""
                                : hook.getUser().getEmail())
                .withSourceRepoHomepage(
                        hook.getProject() == null || hook.getProject().getWebUrl() == null
                                ? ""
                                : hook.getProject().getWebUrl())
                .withSourceRepoName(
                        hook.getProject() == null || hook.getProject().getName() == null
                                ? (hook.getRepository() == null
                                                || hook.getRepository().getName() == null
                                        ? ""
                                        : hook.getRepository().getName())
                                : hook.getProject().getName())
                .withSourceNamespace(
                        hook.getProject() == null || hook.getProject().getNamespace() == null
                                ? ""
                                : hook.getProject().getNamespace())
                .withSourceRepoSshUrl(
                        hook.getProject() != null && hook.getProject().getGitSshUrl() != null
                                ? hook.getProject().getGitSshUrl()
                                : (hook.getRepository() == null
                                                || hook.getRepository().getGitSshUrl() == null
                                        ? ""
                                        : hook.getRepository().getGitSshUrl()))
                .withSourceRepoHttpUrl(
                        hook.getProject() != null && hook.getProject().getGitHttpUrl() != null
                                ? hook.getProject().getGitHttpUrl()
                                : (hook.getRepository() == null
                                                || hook.getRepository().getGitHttpUrl() == null
                                        ? ""
                                        : hook.getRepository().getGitHttpUrl()))
                .withMergeRequestTitle(
                        hook.getMergeRequest() != null && hook.getMergeRequest().getTitle() != null
                                ? hook.getMergeRequest().getTitle()
                                : "")
                .withMergeRequestIid(
                        hook.getMergeRequest() != null ? hook.getMergeRequest().getIid() : null)
                .withMergeRequestId(
                        hook.getMergeRequest() != null ? hook.getMergeRequest().getId() : null)
                .withTargetProjectId(hook.getProject().getId())
                .withTargetBranch(getTargetBranch(hook) == null ? "" : getTargetBranch(hook))
                .withTargetRepoName("")
                .withTargetNamespace("")
                .withTargetRepoSshUrl("")
                .withTargetRepoHttpUrl("")
                .withLastCommit(hook.getObjectAttributes().getSha())
                .withTriggeredByUser(
                        hook.getUser() == null || hook.getUser().getName() == null
                                ? ""
                                : hook.getUser().getName())
                .withRef(
                        hook.getObjectAttributes().getRef() == null
                                ? ""
                                : hook.getObjectAttributes().getRef())
                .withSha(
                        hook.getObjectAttributes().getSha() == null
                                ? ""
                                : hook.getObjectAttributes().getSha())
                .withBeforeSha(
                        hook.getObjectAttributes().getBeforeSha() == null
                                ? ""
                                : hook.getObjectAttributes().getBeforeSha())
                .withStatus(
                        hook.getObjectAttributes().getStatus() == null
                                ? ""
                                : hook.getObjectAttributes().getStatus())
                .withStages(
                        hook.getObjectAttributes().getStages() == null
                                ? ""
                                : hook.getObjectAttributes().getStages().toString())
                .withCreatedAt(
                        hook.getObjectAttributes().getCreatedAt() == null
                                ? ""
                                : hook.getObjectAttributes().getCreatedAt().toString())
                .withFinishedAt(
                        hook.getObjectAttributes().getFinishedAt() == null
                                ? ""
                                : hook.getObjectAttributes().getFinishedAt().toString())
                .withBuildDuration(String.valueOf(hook.getObjectAttributes().getDuration()))
                .withPipelineId(hook.getObjectAttributes().getId())
                .withPipelineIid(hook.getObjectAttributes().getIid())
                .withPipelineSource(hook.getObjectAttributes().getSource())
                .withPipelineUrl(hook.getObjectAttributes().getUrl())
                .withCommitMessage(
                        hook.getCommit() == null || hook.getCommit().getMessage() == null
                                ? null
                                : hook.getCommit().getMessage())
                .withCommitTitle(
                        hook.getCommit() == null || hook.getCommit().getTitle() == null
                                ? null
                                : hook.getCommit().getTitle())
                .withCommitAuthorName(
                        hook.getCommit() == null
                                        || hook.getCommit().getAuthor() == null
                                        || hook.getCommit().getAuthor().getName() == null
                                ? null
                                : hook.getCommit().getAuthor().getName())
                .withCommitAuthorEmail(
                        hook.getCommit() == null
                                        || hook.getCommit().getAuthor() == null
                                        || hook.getCommit().getAuthor().getEmail() == null
                                ? null
                                : hook.getCommit().getAuthor().getEmail())
                .withCommitUrl(
                        hook.getCommit() == null || hook.getCommit().getUrl() == null
                                ? null
                                : hook.getCommit().getUrl())
                .withProjectWebUrl(
                        hook.getProject() == null || hook.getProject().getWebUrl() == null
                                ? null
                                : hook.getProject().getWebUrl())
                .withProjectPathWithNamespace(
                        hook.getProject() == null || hook.getProject().getPathWithNamespace() == null
                                ? null
                                : hook.getProject().getPathWithNamespace())
                .build();
    }

    @Override
    protected RevisionParameterAction createRevisionParameter(PipelineHook hook, GitSCM gitSCM)
            throws NoRevisionToBuildException {
        return new RevisionParameterAction(retrieveRevisionToBuild(hook), retrieveUrIish(hook));
    }

    @Override
    protected BuildStatusUpdate retrieveBuildStatusUpdate(PipelineHook hook) {
        return buildStatusUpdate()
                .withProjectId(hook.getProject().getId())
                .withSha(hook.getObjectAttributes().getSha())
                .withRef(hook.getObjectAttributes().getRef())
                .build();
    }

    private String retrieveRevisionToBuild(PipelineHook hook) throws NoRevisionToBuildException {
        if (hook.getObjectAttributes() != null && hook.getObjectAttributes().getSha() != null) {
            return hook.getObjectAttributes().getSha();
        } else {
            throw new NoRevisionToBuildException();
        }
    }

    private static MergeRequestObjectAttributes toObjectAttributes(MergeRequest mergeRequest) {
        MergeRequestObjectAttributes attributes = new MergeRequestObjectAttributes();
        attributes.setId(mergeRequest.getId());
        attributes.setIid(mergeRequest.getIid());
        attributes.setTitle(mergeRequest.getTitle());
        attributes.setSourceBranch(mergeRequest.getSourceBranch());
        attributes.setTargetBranch(mergeRequest.getTargetBranch());
        return attributes;
    }

    private boolean isLastAlreadyBuild(Job<?, ?> project, PipelineHook hook) {
        PipelineEventObjectAttributes objectAttributes = hook.getObjectAttributes();
        if (objectAttributes != null && objectAttributes.getSha() != null) {
            Run<?, ?> lastBuild = BuildUtil.getBuildBySHA1IncludingMergeBuilds(project, objectAttributes.getSha());
            if (lastBuild != null) {
                LOGGER.log(Level.INFO, "Last commit has already been built in build #" + lastBuild.getNumber());
                return true;
            }
        }
        return false;
    }
}
