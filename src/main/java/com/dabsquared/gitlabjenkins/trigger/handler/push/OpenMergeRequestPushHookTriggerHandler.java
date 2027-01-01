package com.dabsquared.gitlabjenkins.trigger.handler.push;

import static com.dabsquared.gitlabjenkins.cause.CauseDataBuilder.causeData;
import static com.dabsquared.gitlabjenkins.util.LoggerUtil.toArray;

import com.dabsquared.gitlabjenkins.GitLabPushTrigger;
import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.cause.GitLabWebHookCause;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.gitlab.api.model.Branch;
import com.dabsquared.gitlabjenkins.gitlab.api.model.BuildState;
import com.dabsquared.gitlabjenkins.gitlab.api.model.MergeRequest;
import com.dabsquared.gitlabjenkins.gitlab.api.model.Project;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.Commit;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.PushHook;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.State;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilter;
import com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilter;
import com.dabsquared.gitlabjenkins.trigger.handler.MergeRequestBuildHandler;
import com.dabsquared.gitlabjenkins.util.LoggerUtil;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.model.Action;
import hudson.model.CauseAction;
import hudson.model.Job;
import hudson.plugins.git.RevisionParameterAction;
import hudson.triggers.Trigger;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.ParameterizedJobMixIn;
import jenkins.model.ParameterizedJobMixIn.ParameterizedJob;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.transport.URIish;
import org.jenkinsci.plugins.displayurlapi.DisplayURLProvider;

/**
 * @author Robin Müller
 */
class OpenMergeRequestPushHookTriggerHandler implements PushHookTriggerHandler {

    private static final Logger LOGGER =
            Logger.getLogger(OpenMergeRequestPushHookTriggerHandler.class.getName());

    private final boolean skipWorkInProgressMergeRequest;

    OpenMergeRequestPushHookTriggerHandler(boolean skipWorkInProgressMergeRequest) {
        this.skipWorkInProgressMergeRequest = skipWorkInProgressMergeRequest;
    }

    @Override
    public void handle(
            Job<?, ?> job,
            PushHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter) {
        handle(job, hook, ciSkip, branchFilter, mergeRequestLabelFilter, null);
    }

    @Override
    public void handle(
            Job<?, ?> job,
            PushHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            MergeRequestLabelFilter mergeRequestLabelFilter,
            WebhookDiagnosticContext diagnosticContext) {
        try {
            if (job instanceof ParameterizedJob<?, ?> project) {
                GitLabConnectionProperty property = job.getProperty(GitLabConnectionProperty.class);
                Collection<Trigger<?>> triggerList = project.getTriggers().values();

                for (Trigger<?> t : triggerList) {
                    if (t instanceof GitLabPushTrigger trigger) {
                        Integer projectId = hook.getProjectId();
                        GitLabClient client = property != null ? property.getClient() : null;

                        if (client != null && projectId != null) {
                            List<MergeRequest> openMergeRequests =
                                    getOpenMergeRequests(client, projectId.toString());

                            if (openMergeRequests.isEmpty()) {
                                logDiagnostic(
                                        diagnosticContext,
                                        "no open merge requests found for project");
                            } else {
                                for (MergeRequest mergeRequest : openMergeRequests) {
                                    if (mergeRequestLabelFilter.isMergeRequestAllowed(
                                            mergeRequest.getLabels())) {
                                        logDiagnostic(
                                                diagnosticContext,
                                                "open merge request label filter accepted webhook");

                                        handleMergeRequest(
                                                job,
                                                hook,
                                                ciSkip,
                                                branchFilter,
                                                client,
                                                trigger,
                                                mergeRequest,
                                                diagnosticContext);
                                    } else {
                                        logDiagnostic(
                                                diagnosticContext,
                                                "webhook rejected: open merge request label filter did not allow the labels");
                                    }
                                }
                            }
                        } else {
                            logDiagnostic(
                                    diagnosticContext,
                                    "open merge request processing skipped: required GitLab connection information unavailable");
                        }
                    }
                }
            } else {
                logDiagnostic(
                        diagnosticContext,
                        "open merge request processing skipped: job is not a ParameterizedJob");
                LOGGER.log(
                        Level.FINE,
                        "Not a ParameterizedJob: {0}",
                        LoggerUtil.toArray(job.getClass().getName()));
            }
        } catch (WebApplicationException | ProcessingException e) {
            logDiagnostic(
                    diagnosticContext,
                    "open merge request processing failed: GitLab communication error");
            LOGGER.log(
                    Level.WARNING,
                    "Failed to communicate with gitlab server to determine if this is an update for a merge request: "
                            + e.getMessage(),
                    e);
        }
    }

    private List<MergeRequest> getOpenMergeRequests(GitLabClient client, String projectId) {
        List<MergeRequest> result = new ArrayList<>();
        Integer page = 1;

        do {
            List<MergeRequest> mergeRequests = client.getMergeRequests(projectId, State.opened, page, 100);
            result.addAll(mergeRequests);
            page = mergeRequests.isEmpty() ? null : page + 1;
        } while (page != null);

        return result;
    }

    private void handleMergeRequest(
            Job<?, ?> job,
            PushHook hook,
            boolean ciSkip,
            BranchFilter branchFilter,
            GitLabClient client,
            GitLabPushTrigger trigger,
            MergeRequest mergeRequest,
            WebhookDiagnosticContext diagnosticContext) {

        if (ciSkip
                && mergeRequest.getDescription() != null
                && mergeRequest.getDescription().contains("[ci-skip]")) {
            logDiagnostic(diagnosticContext, "open merge request rejected: CI skip detected");
            LOGGER.log(Level.INFO, "Skipping MR " + mergeRequest.getTitle() + " due to ci-skip.");
            return;
        }

        Boolean workInProgress = mergeRequest.getWorkInProgress();

        if (skipWorkInProgressMergeRequest && workInProgress != null && workInProgress) {
            logDiagnostic(diagnosticContext, "open merge request rejected: work-in-progress filtering enabled");
            LOGGER.log(
                    Level.INFO,
                    "Skip WIP Merge Request #{0} ({1})",
                    toArray(mergeRequest.getIid(), mergeRequest.getTitle()));
            return;
        }

        String sourceBranch = mergeRequest.getSourceBranch();
        String targetBranch = mergeRequest.getTargetBranch();

        if (targetBranch != null
                && branchFilter.isBranchAllowed(sourceBranch, targetBranch)
                && hook.getRef().equals("refs/heads/" + targetBranch)
                && sourceBranch != null) {

            logDiagnostic(
                    diagnosticContext,
                    "open merge request branch conditions accepted webhook");

            LOGGER.log(
                    Level.INFO,
                    "{0} triggered for push to target branch of open merge request #{1}.",
                    LoggerUtil.toArray(job.getFullName(), mergeRequest.getId()));

            logDiagnostic(diagnosticContext, "requesting source branch lookup for open merge request");
            Branch branch = client.getBranch(mergeRequest.getSourceProjectId().toString(), sourceBranch);
            logDiagnostic(diagnosticContext, "source branch lookup completed");

            logDiagnostic(diagnosticContext, "requesting source project lookup for open merge request");
            Project project =
                    client.getProject(mergeRequest.getSourceProjectId().toString());
            logDiagnostic(diagnosticContext, "source project lookup completed");

            String commit = branch.getCommit().getId();

            setCommitStatusPendingIfNecessary(
                    job, mergeRequest.getSourceProjectId(), commit, branch.getName(), diagnosticContext);

            String rawPayload = trigger.getExposeRawWebhookPayload() ? hook.getRawPayload() : null;
            List<Action> actions = Arrays.<Action>asList(
                    new CauseAction(
                            new GitLabWebHookCause(retrieveCauseData(hook, project, mergeRequest, branch), rawPayload)),
                    new RevisionParameterAction(commit, retrieveUrIish(hook, diagnosticContext)));

            logDiagnostic(
                    diagnosticContext,
                    "requesting Jenkins build scheduling for open merge request");

            scheduleBuild(job, actions.toArray(new Action[actions.size()]));
        } else {
            logDiagnostic(
                    diagnosticContext,
                    "open merge request rejected: branch conditions did not match");
        }
    }

    private CauseData retrieveCauseData(PushHook hook, Project project, MergeRequest mergeRequest, Branch branch) {
        return causeData()
                .withActionType(CauseData.ActionType.MERGE)
                .withSourceProjectId(mergeRequest.getSourceProjectId())
                .withTargetProjectId(hook.getProjectId())
                .withBranch(branch.getName())
                .withSourceBranch(branch.getName())
                .withUserName(branch.getCommit().getAuthorName())
                .withUserEmail(branch.getCommit().getAuthorEmail())
                .withSourceRepoHomepage(project.getWebUrl())
                .withSourceRepoName(project.getName())
                .withSourceNamespace(project.getNamespace().getPath())
                .withSourceRepoUrl(project.getSshUrlToRepo())
                .withSourceRepoSshUrl(project.getSshUrlToRepo())
                .withSourceRepoHttpUrl(project.getHttpUrlToRepo())
                .withMergeCommitSha(mergeRequest.getCommitSha())
                .withMergeRequestTitle(mergeRequest.getTitle())
                .withMergeRequestDescription(mergeRequest.getDescription())
                .withMergeRequestId(mergeRequest.getId())
                .withMergeRequestIid(mergeRequest.getIid())
                .withMergeRequestTargetProjectId(mergeRequest.getTargetProjectId())
                .withTargetBranch(mergeRequest.getTargetBranch())
                .withTargetRepoName(hook.getRepository().getName())
                .withTargetNamespace(hook.getProject().getNamespace())
                .withTargetRepoSshUrl(hook.getRepository().getGitSshUrl())
                .withTargetRepoHttpUrl(hook.getRepository().getGitHttpUrl())
                .withTriggeredByUser(retrieveTriggeredByUser(hook))
                .withLastCommit(branch.getCommit().getId())
                .withTargetProjectUrl(project.getWebUrl())
                .build();
    }

    static String retrieveTriggeredByUser(PushHook hook) {
        final List<Commit> commits = hook.getCommits();

        if (commits != null && !commits.isEmpty()) {
            return StringUtils.defaultString(commits.get(0).getAuthor().getName());
        }

        // A push hook can carry an empty commits list, e.g. after a force push to the target branch.
        // CauseData refuses to build when the triggering user is null, so the hook itself has to
        // answer, and an unknown user stays the empty string the cause model already uses.
        final String userName = StringUtils.defaultIfBlank(hook.getUserName(), hook.getUserUsername());
        return StringUtils.defaultString(userName);
    }

    private void setCommitStatusPendingIfNecessary(
            Job<?, ?> job,
            Integer projectId,
            String commit,
            String ref,
            WebhookDiagnosticContext diagnosticContext) {
        String buildName = MergeRequestBuildHandler.resolvePendingBuildName(job);

        if (StringUtils.isNotBlank(buildName)) {
            GitLabClient client =
                    job.getProperty(GitLabConnectionProperty.class).getClient();

            try {
                String fixedTagRef = StringUtils.removeStart(ref, "refs/tags/");
                String targetUrl = DisplayURLProvider.get().getJobURL(job);

                logDiagnostic(diagnosticContext, "requesting GitLab pending commit status update");

                client.changeBuildStatus(
                        projectId,
                        commit,
                        BuildState.pending,
                        fixedTagRef,
                        buildName,
                        targetUrl,
                        BuildState.pending.name());

                logDiagnostic(diagnosticContext, "GitLab pending commit status update completed");
            } catch (WebApplicationException | ProcessingException e) {
                logDiagnostic(diagnosticContext, "GitLab pending commit status update failed");
                LOGGER.log(Level.SEVERE, "Failed to set build state to pending", e);
            }
        } else {
            logDiagnostic(
                    diagnosticContext,
                    "GitLab pending commit status update skipped: no pending build name configured");
        }
    }

    private void scheduleBuild(Job<?, ?> job, Action[] actions) {
        int projectBuildDelay = 0;

        if (job instanceof ParameterizedJobMixIn.ParameterizedJob abstractProject) {
            if (abstractProject.getQuietPeriod() > projectBuildDelay) {
                projectBuildDelay = abstractProject.getQuietPeriod();
            }
        }

        retrieveScheduleJob(job).scheduleBuild2(projectBuildDelay, actions);
    }

    private ParameterizedJobMixIn retrieveScheduleJob(final Job<?, ?> job) {
        // TODO 1.621+ use standard method
        return new ParameterizedJobMixIn() {
            @Override
            protected Job asJob() {
                return job;
            }
        };
    }

    private URIish retrieveUrIish(PushHook hook, WebhookDiagnosticContext diagnosticContext) {
        try {
            if (hook.getRepository() != null) {
                return new URIish(hook.getRepository().getUrl());
            }
        } catch (URISyntaxException e) {
            logDiagnostic(diagnosticContext, "repository URL could not be parsed");
            LOGGER.log(Level.WARNING, "could not parse URL", e);
        }

        return null;
    }

    private void logDiagnostic(WebhookDiagnosticContext diagnosticContext, String message) {
        if (diagnosticContext != null) {
            diagnosticContext.log(LOGGER, Level.FINEST, message);
        } else {
            LOGGER.log(Level.FINEST, message);
        }
    }
}
