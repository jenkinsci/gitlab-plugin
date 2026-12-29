package com.dabsquared.gitlabjenkins.trigger.handler;

import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.CommitBuilder.commit;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.MergeRequestObjectAttributesBuilder.mergeRequestObjectAttributes;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.UserBuilder.user;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.contains;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.dabsquared.gitlabjenkins.GitLabPushTrigger;
import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.cause.GitLabWebHookCause;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.gitlab.api.model.BuildState;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.Action;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.MergeRequestHook;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.PushHook;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.Repository;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.State;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.User;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.CommitBuilder;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.MergeRequestHookBuilder;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.ProjectBuilder;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.PushHookBuilder;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.RepositoryBuilder;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.UserBuilder;
import com.dabsquared.gitlabjenkins.publisher.GitLabCommitStatusPublisher;
import com.dabsquared.gitlabjenkins.trigger.TriggerOpenMergeRequest;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterType;
import hudson.model.AbstractBuild;
import hudson.model.Computer;
import hudson.model.Executor;
import hudson.model.FreeStyleProject;
import hudson.model.ItemGroup;
import hudson.model.Job;
import hudson.model.OneOffExecutor;
import hudson.model.Project;
import hudson.model.Queue;
import hudson.model.Result;
import hudson.model.Run;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockFolder;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

@WithJenkins
@ExtendWith(MockitoExtension.class)
class MergeRequestBuildHandlerTest {

    private static final String GITLAB_BUILD_NAME = "Jenkins";

    private static JenkinsRule jenkins;

    @Mock
    private GitLabClient gitLabClient;

    @Mock
    private GitLabConnectionProperty gitLabConnectionProperty;

    @BeforeAll
    static void setUp(JenkinsRule rule) {
        jenkins = rule;
    }

    @BeforeEach
    void setUp() {
        lenient().when(gitLabConnectionProperty.getClient()).thenReturn(gitLabClient);
    }

    @AfterEach
    void tearDown() {
        Queue queue = jenkins.getInstance().getQueue();
        for (Queue.Item item : queue.getItems()) {
            queue.cancel(item);
        }
    }

    @Test
    void projectCanBeConfiguredToSendPendingBuildStatusWhenTriggered() throws Exception {
        Project project =
                freestyleProject("freestyleProject1", new GitLabCommitStatusPublisher(GITLAB_BUILD_NAME, false));

        GitLabPushTrigger gitLabPushTrigger = gitLabPushTrigger(project);

        gitLabPushTrigger.onPost(pushHook(1, "branch1", "commit1"));

        verify(gitLabClient)
                .changeBuildStatus(
                        eq(1),
                        eq("commit1"),
                        eq(BuildState.pending),
                        eq("branch1"),
                        eq(GITLAB_BUILD_NAME),
                        contains("/freestyleProject1/"),
                        eq(BuildState.pending.name()));
        verifyNoMoreInteractions(gitLabClient);
    }

    @Test
    void workflowJobCanConfiguredToSendToPendingBuildStatusWhenTriggered() throws Exception {
        WorkflowJob workflowJob = workflowJob();

        GitLabPushTrigger gitLabPushTrigger = gitLabPushTrigger(workflowJob);
        gitLabPushTrigger.setPendingBuildName(GITLAB_BUILD_NAME);

        gitLabPushTrigger.onPost(mergeRequestHook(1, "branch1", "commit1"));

        verify(gitLabClient)
                .changeBuildStatus(
                        eq(1),
                        eq("commit1"),
                        eq(BuildState.pending),
                        eq("branch1"),
                        eq(GITLAB_BUILD_NAME),
                        contains("/workflowJob/"),
                        eq(BuildState.pending.name()));
        verifyNoMoreInteractions(gitLabClient);
    }

    @Test
    void queuedMergeRequestBuildsCanBeCancelledOnMergeRequestUpdate() throws Exception {
        Project project = freestyleProject("project1", new GitLabCommitStatusPublisher(GITLAB_BUILD_NAME, false));

        GitLabPushTrigger gitLabPushTrigger = gitLabPushTrigger(project);
        gitLabPushTrigger.setCancelPendingBuildsOnUpdate(true);

        assertThat(jenkins.getInstance().getQueue().getItems().length, is(0));

        gitLabPushTrigger.onPost(mergeRequestHook(1, "sourceBranch", "commit1")); // Will be cancelled
        gitLabPushTrigger.onPost(mergeRequestHook(1, "sourceBranch", "commit2")); // Will be cancelled
        gitLabPushTrigger.onPost(mergeRequestHook(1, "sourceBranch", "commit3"));
        gitLabPushTrigger.onPost(mergeRequestHook(1, "anotherBranch", "commit4"));
        gitLabPushTrigger.onPost(mergeRequestHook(2, "sourceBranch", "commit5"));

        verify(gitLabClient)
                .changeBuildStatus(
                        eq(1),
                        eq("commit1"),
                        eq(BuildState.canceled),
                        eq("sourceBranch"),
                        eq("Jenkins"),
                        contains("project1"),
                        eq(BuildState.canceled.name()));
        verify(gitLabClient)
                .changeBuildStatus(
                        eq(1),
                        eq("commit2"),
                        eq(BuildState.canceled),
                        eq("sourceBranch"),
                        eq("Jenkins"),
                        contains("project1"),
                        eq(BuildState.canceled.name()));

        assertThat(jenkins.getInstance().getQueue().getItems().length, is(3));
    }

    @Test
    void cancelPendingBuildsDoesNotMatchJobsWithSameShortNameInOtherFolders() throws Exception {
        MockFolder folderA = jenkins.createFolder("team-a");
        FreeStyleProject projectA = folderA.createProject(FreeStyleProject.class, "build");
        projectA.setQuietPeriod(5000);
        projectA.getPublishersList().add(new GitLabCommitStatusPublisher(GITLAB_BUILD_NAME, false));
        projectA.addProperty(gitLabConnectionProperty);

        MockFolder folderB = jenkins.createFolder("team-b");
        FreeStyleProject projectB = folderB.createProject(FreeStyleProject.class, "build");
        projectB.setQuietPeriod(5000);
        projectB.getPublishersList().add(new GitLabCommitStatusPublisher(GITLAB_BUILD_NAME, false));
        projectB.addProperty(gitLabConnectionProperty);

        GitLabPushTrigger triggerA = gitLabPushTrigger(projectA);
        GitLabPushTrigger triggerB = gitLabPushTrigger(projectB);

        triggerA.onPost(mergeRequestHook(1, "sourceBranch", "commitA"));
        triggerB.onPost(mergeRequestHook(1, "sourceBranch", "commitB"));
        assertThat(jenkins.getInstance().getQueue().getItems().length, is(2));

        new MergeRequestBuildHandler().cancelPendingBuilds(projectA, 1, "sourceBranch");

        Queue.Item[] remaining = jenkins.getInstance().getQueue().getItems();
        assertThat(remaining.length, is(1));
        assertThat(remaining[0].task, is(projectB));
        verify(gitLabClient)
                .changeBuildStatus(
                        eq(1),
                        eq("commitA"),
                        eq(BuildState.canceled),
                        eq("sourceBranch"),
                        eq(GITLAB_BUILD_NAME),
                        contains("team-a/job/build"),
                        eq(BuildState.canceled.name()));
        verify(gitLabClient, never())
                .changeBuildStatus(
                        eq(1),
                        eq("commitB"),
                        eq(BuildState.canceled),
                        any(),
                        any(),
                        any(),
                        any());
    }

    @Test
    void cancelPendingBuildsHandlesMissingConnectionPropertyAndNullClient() throws Exception {
        FreeStyleProject withoutProperty = jenkins.createFreeStyleProject("no-prop");
        withoutProperty.setQuietPeriod(5000);
        withoutProperty.getPublishersList().add(new GitLabCommitStatusPublisher(GITLAB_BUILD_NAME, false));
        GitLabPushTrigger triggerWithoutProperty = gitLabPushTrigger(withoutProperty);
        triggerWithoutProperty.onPost(mergeRequestHook(1, "sourceBranch", "commit1"));

        FreeStyleProject withNullClient = jenkins.createFreeStyleProject("null-client");
        withNullClient.setQuietPeriod(5000);
        withNullClient.getPublishersList().add(new GitLabCommitStatusPublisher(GITLAB_BUILD_NAME, false));
        GitLabConnectionProperty nullClientProperty = mock(GitLabConnectionProperty.class);
        when(nullClientProperty.getClient()).thenReturn(null);
        withNullClient.addProperty(nullClientProperty);
        GitLabPushTrigger triggerWithNullClient = gitLabPushTrigger(withNullClient);
        triggerWithNullClient.onPost(mergeRequestHook(1, "sourceBranch", "commit2"));

        assertThat(jenkins.getInstance().getQueue().getItems().length, is(2));

        MergeRequestBuildHandler handler = new MergeRequestBuildHandler();
        handler.cancelPendingBuilds(withoutProperty, 1, "sourceBranch");
        handler.cancelPendingBuilds(withNullClient, 1, "sourceBranch");

        assertThat(jenkins.getInstance().getQueue().getItems().length, is(0));
    }

    @Test
    void cancelRunningBuildsAbortsOnlyBuildsMatchingSourceProjectIdAndSourceBranch() {
        Job<?, ?> job = mock(Job.class);
        lenient().when(job.getName()).thenReturn("job1");

        Job<?, ?> otherJob = mock(Job.class);

        // Matching: same source project, same source branch — should be aborted.
        Executor matchExec = mock(Executor.class);
        AbstractBuild<?, ?> match1 = runningBuildWithCause(job, 1, "feature-branch");
        when(matchExec.getCurrentExecutable()).thenReturn(match1);

        OneOffExecutor matchOneOffExec = mock(OneOffExecutor.class);
        AbstractBuild<?, ?> match2 = runningBuildWithCause(job, 1, "feature-branch");
        when(matchOneOffExec.getCurrentExecutable()).thenReturn(match2);

        // Non-matching: same project, different branch.
        Executor otherBranchExec = mock(Executor.class);
        AbstractBuild<?, ?> otherBranch = runningBuildWithCause(job, 1, "another-branch");
        when(otherBranchExec.getCurrentExecutable()).thenReturn(otherBranch);

        // Non-matching: different project, same branch.
        Executor otherProjectExec = mock(Executor.class);
        AbstractBuild<?, ?> otherProject = runningBuildWithCause(job, 2, "feature-branch");
        when(otherProjectExec.getCurrentExecutable()).thenReturn(otherProject);

        // Non-matching: already finished.
        Executor finishedExec = mock(Executor.class);
        AbstractBuild<?, ?> finished = mock(AbstractBuild.class);
        doReturn(job).when(finished).getParent();
        when(finished.isBuilding()).thenReturn(false);
        when(finishedExec.getCurrentExecutable()).thenReturn(finished);

        // Non-matching: building but has no GitLab cause (e.g. triggered manually).
        Executor manualExec = mock(Executor.class);
        AbstractBuild<?, ?> manualBuild = mock(AbstractBuild.class);
        doReturn(job).when(manualBuild).getParent();
        when(manualBuild.isBuilding()).thenReturn(true);
        when(manualBuild.getCause(GitLabWebHookCause.class)).thenReturn(null);
        when(manualExec.getCurrentExecutable()).thenReturn(manualBuild);

        // Non-matching: belongs to a different job.
        Executor otherJobExec = mock(Executor.class);
        AbstractBuild<?, ?> otherJobRun = mock(AbstractBuild.class);
        doReturn(otherJob).when(otherJobRun).getParent();
        when(otherJobExec.getCurrentExecutable()).thenReturn(otherJobRun);

        Computer computer = mock(Computer.class);
        doReturn(Arrays.asList(matchExec, otherBranchExec, otherProjectExec, finishedExec, manualExec, otherJobExec))
                .when(computer)
                .getExecutors();
        doReturn(Collections.singletonList(matchOneOffExec)).when(computer).getOneOffExecutors();

        Jenkins jenkinsMock = mock(Jenkins.class);
        when(jenkinsMock.getComputers()).thenReturn(new Computer[] {computer});

        try (MockedStatic<Jenkins> mockedJenkins = mockStatic(Jenkins.class)) {
            mockedJenkins.when(Jenkins::getInstanceOrNull).thenReturn(jenkinsMock);
            new MergeRequestBuildHandler().cancelRunningBuilds(job, 1, "feature-branch");
        }

        verify(matchExec)
                .interrupt(eq(Result.ABORTED), any(MergeRequestBuildHandler.SupersededByMergeRequestUpdate.class));
        verify(matchOneOffExec)
                .interrupt(eq(Result.ABORTED), any(MergeRequestBuildHandler.SupersededByMergeRequestUpdate.class));
        verify(otherBranchExec, never()).interrupt(any(), any());
        verify(otherProjectExec, never()).interrupt(any(), any());
        verify(finishedExec, never()).interrupt(any(), any());
        verify(manualExec, never()).interrupt(any(), any());
        verify(otherJobExec, never()).interrupt(any(), any());
        verify(job, never()).getBuilds();
    }

    private static AbstractBuild<?, ?> runningBuildWithCause(
            Job<?, ?> parent, int sourceProjectId, String sourceBranch) {
        AbstractBuild<?, ?> run = mock(AbstractBuild.class);
        doReturn(parent).when(run).getParent();
        when(run.isBuilding()).thenReturn(true);

        CauseData causeData = mock(CauseData.class);
        when(causeData.getSourceProjectId()).thenReturn(sourceProjectId);
        // Branch is only read after project id matches (see MergeRequestBuildHandler.cancelRunningBuilds).
        lenient().when(causeData.getSourceBranch()).thenReturn(sourceBranch);

        GitLabWebHookCause cause = mock(GitLabWebHookCause.class);
        when(cause.getData()).thenReturn(causeData);
        when(run.getCause(GitLabWebHookCause.class)).thenReturn(cause);
        return run;
    }

    private GitLabPushTrigger gitLabPushTrigger(Project project) throws Exception {
        GitLabPushTrigger gitLabPushTrigger = gitLabPushTrigger();
        project.addTrigger(gitLabPushTrigger);
        gitLabPushTrigger.start(project, true);
        return gitLabPushTrigger;
    }

    private GitLabPushTrigger gitLabPushTrigger(WorkflowJob workflowJob) throws Exception {
        GitLabPushTrigger gitLabPushTrigger = gitLabPushTrigger();
        workflowJob.addTrigger(gitLabPushTrigger);
        gitLabPushTrigger.start(workflowJob, true);
        return gitLabPushTrigger;
    }

    private GitLabPushTrigger gitLabPushTrigger() {
        GitLabPushTrigger gitLabPushTrigger = new GitLabPushTrigger();
        gitLabPushTrigger.setTriggerOnPush(true);
        gitLabPushTrigger.setTriggerOnMergeRequest(true);
        gitLabPushTrigger.setTriggerOpenMergeRequestOnPush(TriggerOpenMergeRequest.source);
        gitLabPushTrigger.setPendingBuildName(GITLAB_BUILD_NAME);
        gitLabPushTrigger.setBranchFilterType(BranchFilterType.NameBasedFilter);
        gitLabPushTrigger.setBranchFilterName("");
        return gitLabPushTrigger;
    }

    private MergeRequestHook mergeRequestHook(int projectId, String branch, String commitId) {
        return MergeRequestHookBuilder.mergeRequestHook()
                .withObjectAttributes(mergeRequestObjectAttributes()
                        .withAction(Action.update)
                        .withState(State.updated)
                        .withIid(1)
                        .withTitle("test")
                        .withTargetProjectId(1)
                        .withTargetBranch("targetBranch")
                        .withSourceBranch(branch)
                        .withSourceProjectId(projectId)
                        .withLastCommit(
                                commit().withAuthor(user().withName("author").build())
                                        .withId(commitId)
                                        .build())
                        .withSource(ProjectBuilder.project()
                                .withName("test")
                                .withNamespace("test-namespace")
                                .withHomepage("https://gitlab.org/test")
                                .withUrl("git@gitlab.org:test.git")
                                .withSshUrl("git@gitlab.org:test.git")
                                .withHttpUrl("https://gitlab.org/test.git")
                                .build())
                        .withTarget(ProjectBuilder.project()
                                .withName("test")
                                .withNamespace("test-namespace")
                                .withHomepage("https://gitlab.org/test")
                                .withUrl("git@gitlab.org:test.git")
                                .withSshUrl("git@gitlab.org:test.git")
                                .withHttpUrl("https://gitlab.org/test.git")
                                .build())
                        .build())
                .withProject(ProjectBuilder.project()
                        .withWebUrl("https://gitlab.org/test.git")
                        .build())
                .build();
    }

    private PushHook pushHook(int projectId, String branch, String commitId) {
        User user = new UserBuilder().withName("username").build();

        Repository repository = new RepositoryBuilder()
                .withName("repository")
                .withGitSshUrl("sshUrl")
                .withGitHttpUrl("httpUrl")
                .build();

        return new PushHookBuilder()
                .withProjectId(projectId)
                .withRef(branch)
                .withAfter(commitId)
                .withRepository(new Repository())
                .withProject(ProjectBuilder.project().withNamespace("namespace").build())
                .withCommits(Arrays.asList(
                        CommitBuilder.commit().withId(commitId).withAuthor(user).build()))
                .withRepository(repository)
                .withObjectKind("push")
                .withUserName("username")
                .build();
    }

    private Project freestyleProject(String name, GitLabCommitStatusPublisher gitLabCommitStatusPublisher)
            throws Exception {
        FreeStyleProject project = jenkins.createFreeStyleProject(name);
        project.setQuietPeriod(5000);
        project.getPublishersList().add(gitLabCommitStatusPublisher);
        project.addProperty(gitLabConnectionProperty);
        return project;
    }

    private WorkflowJob workflowJob() throws Exception {
        ItemGroup itemGroup = mock(ItemGroup.class);
        when(itemGroup.getFullName()).thenReturn("parent");
        when(itemGroup.getUrlChildPrefix()).thenReturn("prefix");

        WorkflowJob workflowJob = new WorkflowJob(itemGroup, "workflowJob");
        when(itemGroup.getRootDirFor(workflowJob)).thenReturn(new File("work"));

        workflowJob.addProperty(gitLabConnectionProperty);
        workflowJob.setQuietPeriod(5000);
        workflowJob.onCreatedFromScratch();
        return workflowJob;
    }
}
