package com.dabsquared.gitlabjenkins.util;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.cause.CauseDataBuilder;
import com.dabsquared.gitlabjenkins.cause.GitLabWebHookCause;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionConfig;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.gitlab.api.model.BuildState;
import com.dabsquared.gitlabjenkins.gitlab.api.model.Pipeline;
import com.dabsquared.gitlabjenkins.workflow.GitLabBranchBuild;
import hudson.EnvVars;
import hudson.Functions;
import hudson.Util;
import hudson.model.Cause.UpstreamCause;
import hudson.model.Item;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.plugins.git.Revision;
import hudson.plugins.git.util.Build;
import hudson.plugins.git.util.BuildData;
import jakarta.ws.rs.WebApplicationException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import jenkins.model.Jenkins;
import org.eclipse.jgit.lib.ObjectId;
import org.jenkinsci.plugins.displayurlapi.DisplayURLProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.OngoingStubbing;
import org.mockserver.junit.jupiter.MockServerExtension;

/**
 * @author Daumantas Stulgis
 */
@ExtendWith(MockServerExtension.class)
class CommitStatusUpdaterTest {

    private static final int PROJECT_ID = 1;
    private static final String BUILD_URL = "job/Test-Job";
    private static final String STAGE = "test";
    private static final String REVISION = "1111111";
    private static final String JENKINS_URL = "https://gitlab.org/jenkins/";
    private static final String MR_SOURCE = "merge_request_event";

    @Mock
    private Run<?, ?> build;

    @Mock
    private TaskListener taskListener;

    @Mock
    private GitLabConnectionConfig gitLabConnectionConfig;

    @Mock
    private GitLabClient client;

    @Mock
    private GitLabWebHookCause gitlabCause;

    @Mock
    private BuildData action;

    @Mock
    private Revision lastBuiltRevision;

    @Mock
    private Build lastBuild;

    @Mock
    private Revision revision;

    @Mock
    private EnvVars environment;

    @Mock
    private UpstreamCause upCauseLevel1;

    @Mock
    private UpstreamCause upCauseLevel2;

    @Mock
    private Jenkins jenkins;

    @Mock
    private GitLabConnectionProperty connection;

    private AutoCloseable closeable;
    private MockedStatic<Jenkins> mockedJenkins;
    private MockedStatic<GitLabConnectionProperty> mockedGitLabConnectionProperty;
    private MockedStatic<DisplayURLProvider> mockedDisplayURLProvider;

    CauseData causeData;

    @BeforeEach
    void setUp() throws Exception {
        closeable = MockitoAnnotations.openMocks(this);
        mockedJenkins = Mockito.mockStatic(Jenkins.class);
        mockedJenkins.when(Jenkins::getInstance).thenReturn(jenkins);
        mockedJenkins.when(Jenkins::getActiveInstance).thenReturn(jenkins);
        when(jenkins.getRootUrl()).thenReturn(JENKINS_URL);
        when(jenkins.getDescriptor(GitLabConnectionConfig.class)).thenReturn(gitLabConnectionConfig);
        mockedGitLabConnectionProperty = Mockito.mockStatic(GitLabConnectionProperty.class);
        mockedGitLabConnectionProperty
                .when(() -> GitLabConnectionProperty.getClient(any(Run.class)))
                .thenReturn(client);
        when(gitLabConnectionConfig.getClient(any(String.class), any(Item.class), any(String.class)))
                .thenReturn(client);
        when(connection.getClient()).thenReturn(client);
        when(build.getAction(BuildData.class)).thenReturn(action);
        when(action.getLastBuiltRevision()).thenReturn(lastBuiltRevision);
        when(action.getLastBuild(any(ObjectId.class))).thenReturn(lastBuild);
        when(lastBuild.getMarked()).thenReturn(revision);
        when(revision.getSha1String()).thenReturn(REVISION);
        when(build.getUrl()).thenReturn(BUILD_URL);
        when(build.getEnvironment(any(TaskListener.class))).thenReturn(environment);
        when(build.getCause(GitLabWebHookCause.class)).thenReturn(gitlabCause);
        when(build.getCauses()).thenReturn(new ArrayList<>(Collections.singletonList(upCauseLevel1)));
        when(upCauseLevel1.getUpstreamCauses()).thenReturn(new ArrayList<>(Collections.singletonList(upCauseLevel2)));
        when(upCauseLevel2.getUpstreamCauses()).thenReturn(new ArrayList<>(Collections.singletonList(gitlabCause)));
        if (Functions.isWindows()) {
            when(taskListener.getLogger()).thenReturn(new PrintStream("nul"));
        } else {
            when(taskListener.getLogger()).thenReturn(new PrintStream("/dev/null"));
        }
        mockedDisplayURLProvider = Mockito.mockStatic(DisplayURLProvider.class);
        DisplayURLProvider urlProvider = mock(DisplayURLProvider.class);
        mockedDisplayURLProvider.when(DisplayURLProvider::get).thenReturn(urlProvider);
        String url = JENKINS_URL + Util.encode(build.getUrl());
        when(urlProvider.getRunURL(any())).thenReturn(url);

        causeData = CauseDataBuilder.causeData()
                .withActionType(CauseData.ActionType.NOTE)
                .withSourceProjectId(PROJECT_ID)
                .withTargetProjectId(PROJECT_ID)
                .withBranch("feature")
                .withSourceBranch("feature")
                .withUserName("")
                .withSourceRepoHomepage("https://gitlab.org/test")
                .withSourceRepoName("test")
                .withSourceNamespace("test-namespace")
                .withSourceRepoUrl("git@gitlab.org:test.git")
                .withSourceRepoSshUrl("git@gitlab.org:test.git")
                .withSourceRepoHttpUrl("https://gitlab.org/test.git")
                .withMergeRequestTitle("Test")
                .withMergeRequestId(1)
                .withMergeRequestIid(1)
                .withTargetBranch("master")
                .withTargetRepoName("test")
                .withTargetNamespace("test-namespace")
                .withTargetRepoSshUrl("git@gitlab.org:test.git")
                .withTargetRepoHttpUrl("https://gitlab.org/test.git")
                .withTriggeredByUser("test")
                .withLastCommit(REVISION)
                .withTargetProjectUrl("https://gitlab.org/test")
                .build();

        when(gitlabCause.getData()).thenReturn(causeData);
    }

    @AfterEach
    void tearDown() throws Exception {
        mockedDisplayURLProvider.close();
        mockedGitLabConnectionProperty.close();
        mockedJenkins.close();
        closeable.close();
    }

    @Test
    void buildStateUpdateTest() {
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE);

        verify(client)
                .changeBuildStatus(
                        Integer.toString(PROJECT_ID),
                        REVISION,
                        BuildState.success,
                        "feature",
                        STAGE,
                        DisplayURLProvider.get().getRunURL(build),
                        BuildState.success.name(),
                        null);
    }

    @Test
    void buildStateUpdateTestSpecificConnection() {
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, null, connection);

        verify(client)
                .changeBuildStatus(
                        Integer.toString(PROJECT_ID),
                        REVISION,
                        BuildState.success,
                        "feature",
                        STAGE,
                        DisplayURLProvider.get().getRunURL(build),
                        BuildState.success.name(),
                        null);
    }

    @Test
    void buildStateUpdateTestSpecificBuild() {
        ArrayList builds = new ArrayList();
        builds.add(new GitLabBranchBuild(Integer.toString(PROJECT_ID), REVISION));
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, builds, null);

        verify(client)
                .changeBuildStatus(
                        Integer.toString(PROJECT_ID),
                        REVISION,
                        BuildState.success,
                        "feature",
                        STAGE,
                        DisplayURLProvider.get().getRunURL(build),
                        BuildState.success.name(),
                        null);
    }

    @Test
    void multipleExplicitBuildsDoNotUseTriggeringProjectBranch() {
        List<GitLabBranchBuild> builds = List.of(
                new GitLabBranchBuild("testing/first", REVISION), new GitLabBranchBuild("testing/second", "2222222"));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, builds, null);

        for (GitLabBranchBuild target : builds) {
            verify(client)
                    .changeBuildStatus(
                            target.getProjectId(),
                            target.getRevisionHash(),
                            BuildState.success,
                            null,
                            STAGE,
                            DisplayURLProvider.get().getRunURL(build),
                            BuildState.success.name(),
                            null);
        }
    }

    @Test
    void multipleExplicitBuildsUseTheirOwnRefs() {
        GitLabBranchBuild first = new GitLabBranchBuild("testing/first", REVISION);
        first.setRef("feature-first");

        GitLabBranchBuild second = new GitLabBranchBuild("testing/second", "2222222");
        second.setRef("feature-second");

        List<GitLabBranchBuild> builds = List.of(first, second);
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, builds, null);

        for (GitLabBranchBuild target : builds) {
            verify(client)
                    .changeBuildStatus(
                            target.getProjectId(),
                            target.getRevisionHash(),
                            BuildState.success,
                            target.getRef(),
                            STAGE,
                            DisplayURLProvider.get().getRunURL(build),
                            BuildState.success.name(),
                            null);
        }
    }

    @Test
    void explicitRefTakesPrecedenceOverMergeRequestPipelineAttachment() {
        GitLabBranchBuild target = new GitLabBranchBuild(Integer.toString(PROJECT_ID), REVISION);
        target.setRef("feature-second");
        when(gitLabConnectionConfig.isAttachStatusToMergeRequestPipeline()).thenReturn(true);

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, List.of(target), null);

        verify(client, never()).getPipelines(any(), any(), any());
        verifyStatus(BuildState.success, "feature-second", null);
    }

    @Test
    void buildStateUpdateTestSpecificConnectionSpecificBuild() {
        ArrayList builds = new ArrayList();
        builds.add(new GitLabBranchBuild(Integer.toString(PROJECT_ID), REVISION));
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, builds, connection);

        verify(client)
                .changeBuildStatus(
                        Integer.toString(PROJECT_ID),
                        REVISION,
                        BuildState.success,
                        "feature",
                        STAGE,
                        DisplayURLProvider.get().getRunURL(build),
                        BuildState.success.name(),
                        null);
    }

    @Test
    void testTagEvent() {
        causeData = CauseDataBuilder.causeData()
                .withActionType(CauseData.ActionType.TAG_PUSH)
                .withSourceProjectId(PROJECT_ID)
                .withTargetProjectId(PROJECT_ID)
                .withBranch("refs/tags/3.0.0")
                .withSourceBranch("refs/tags/3.0.0")
                .withUserName("")
                .withSourceRepoHomepage("https://gitlab.org/test")
                .withSourceRepoName("test")
                .withSourceNamespace("test-namespace")
                .withSourceRepoUrl("git@gitlab.org:test.git")
                .withSourceRepoSshUrl("git@gitlab.org:test.git")
                .withSourceRepoHttpUrl("https://gitlab.org/test.git")
                .withMergeRequestTitle("Test")
                .withMergeRequestId(1)
                .withMergeRequestIid(1)
                .withTargetBranch("master")
                .withTargetRepoName("test")
                .withTargetNamespace("test-namespace")
                .withTargetRepoSshUrl("git@gitlab.org:test.git")
                .withTargetRepoHttpUrl("https://gitlab.org/test.git")
                .withTriggeredByUser("test")
                .withLastCommit(REVISION)
                .withTargetProjectUrl("https://gitlab.org/test")
                .build();

        when(build.getCause(GitLabWebHookCause.class)).thenReturn(gitlabCause);
        when(gitlabCause.getData()).thenReturn(causeData);

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE);

        verify(client)
                .changeBuildStatus(
                        Integer.toString(PROJECT_ID),
                        REVISION,
                        BuildState.success,
                        "3.0.0",
                        STAGE,
                        DisplayURLProvider.get().getRunURL(build),
                        BuildState.success.name(),
                        null);
    }

    @Test
    void mergeRequestPipelineIsNotLookedUpByDefault() {
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE);

        verify(client, never()).getPipelines(any(), any(), any());
        verifyStatus(BuildState.success, "feature", null);
    }

    @Test
    void globalOptionAttachesStatusToMergeRequestPipelineAndOmitsRef() {
        when(gitLabConnectionConfig.isAttachStatusToMergeRequestPipeline()).thenReturn(true);
        whenPipelinesLookedUp().thenReturn(List.of(pipeline(42, MR_SOURCE, REVISION)));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE);

        verifyStatus(BuildState.success, null, 42);
    }

    @Test
    void laterUpdateTargetsMergeRequestPipelineCreatedAfterEarlierUpdate() {
        when(gitLabConnectionConfig.isAttachStatusToMergeRequestPipeline()).thenReturn(true);
        whenPipelinesLookedUp()
                .thenReturn(Collections.emptyList())
                .thenReturn(List.of(pipeline(42, MR_SOURCE, REVISION)));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.pending, STAGE);
        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE);

        verifyStatus(BuildState.pending, "feature", null);
        verifyStatus(BuildState.success, null, 42);
    }

    @Test
    void explicitTrueOverridesDisabledGlobalOption() {
        when(gitLabConnectionConfig.isAttachStatusToMergeRequestPipeline()).thenReturn(false);
        whenPipelinesLookedUp().thenReturn(List.of(pipeline(42, MR_SOURCE, REVISION)));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, true);

        verifyStatus(BuildState.success, null, 42);
    }

    @Test
    void explicitFalseOverridesEnabledGlobalOption() {
        when(gitLabConnectionConfig.isAttachStatusToMergeRequestPipeline()).thenReturn(true);
        whenPipelinesLookedUp().thenReturn(List.of(pipeline(42, MR_SOURCE, REVISION)));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, false);

        verify(client, never()).getPipelines(any(), any(), any());
        verifyStatus(BuildState.success, "feature", null);
    }

    @Test
    void nonMergeRequestPipelinesAndOtherCommitsAreIgnored() {
        whenPipelinesLookedUp()
                .thenReturn(List.of(
                        pipeline(50, "push", REVISION),
                        pipeline(51, "external", REVISION),
                        pipeline(52, MR_SOURCE, "2222222")));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, true);

        verifyStatus(BuildState.success, "feature", null);
    }

    @Test
    void newestMergeRequestPipelineIsSelected() {
        whenPipelinesLookedUp()
                .thenReturn(List.of(
                        pipeline(40, MR_SOURCE, REVISION),
                        pipeline(42, MR_SOURCE, REVISION),
                        pipeline(41, MR_SOURCE, REVISION)));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, true);

        verifyStatus(BuildState.success, null, 42);
    }

    @Test
    void pipelineLookupFailureFallsBackToDefaultBehavior() {
        whenPipelinesLookedUp().thenThrow(new WebApplicationException(500));

        CommitStatusUpdater.updateCommitStatus(build, taskListener, BuildState.success, STAGE, true);

        verifyStatus(BuildState.success, "feature", null);
    }

    private OngoingStubbing<List<Pipeline>> whenPipelinesLookedUp() {
        return when(client.getPipelines(Integer.toString(PROJECT_ID), REVISION, MR_SOURCE));
    }

    private void verifyStatus(BuildState state, String ref, Integer pipelineId) {
        verify(client)
                .changeBuildStatus(
                        Integer.toString(PROJECT_ID),
                        REVISION,
                        state,
                        ref,
                        STAGE,
                        DisplayURLProvider.get().getRunURL(build),
                        state.name(),
                        pipelineId);
    }

    private static Pipeline pipeline(int id, String source, String sha) {
        Pipeline pipeline = new Pipeline();
        pipeline.setId(id);
        pipeline.setSource(source);
        pipeline.setSha(sha);
        return pipeline;
    }
}
