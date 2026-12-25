package com.dabsquared.gitlabjenkins.webhook.build;

import static com.dabsquared.gitlabjenkins.cause.CauseDataBuilder.causeData;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

import com.dabsquared.gitlabjenkins.GitLabPushTrigger;
import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.cause.GitLabWebHookCause;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.NoteHook;
import com.dabsquared.gitlabjenkins.testhelpers.LoopbackGitRepository;
import hudson.model.FreeStyleProject;
import hudson.model.ParametersAction;
import hudson.model.StringParameterValue;
import hudson.model.queue.QueueTaskFuture;
import hudson.plugins.git.GitSCM;
import java.io.File;
import java.nio.charset.StandardCharsets;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.kohsuke.stapler.HttpResponses;
import org.kohsuke.stapler.StaplerResponse2;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Nikolay Ustinov
 */
@WithJenkins
@ExtendWith(MockitoExtension.class)
class NoteBuildActionTest {

    private static JenkinsRule jenkins;

    @TempDir
    private File tmp;

    @RegisterExtension
    final LoopbackGitRepository repository = new LoopbackGitRepository();

    @Mock
    private StaplerResponse2 response;

    @Mock
    private GitLabPushTrigger trigger;

    private String gitRepoUrl;
    private String commitSha1;

    @BeforeAll
    static void setUp(JenkinsRule rule) {
        jenkins = rule;
    }

    @BeforeEach
    void setUp() throws Exception {
        repository.start(tmp);
        commitSha1 = repository.commit();
        gitRepoUrl = repository.url();
    }

    @Test
    void build() throws Exception {
        FreeStyleProject testProject = jenkins.createFreeStyleProject();
        testProject.addTrigger(trigger);

        assertThrows(
                HttpResponses.HttpResponseException.class,
                () -> new NoteBuildAction(testProject, getJson("NoteEvent.json"), null).execute(response));
        verify(trigger).onPost(any(NoteHook.class));
    }

    @Test
    void build_alreadyBuiltMR_alreadyBuiltMR() throws Exception {
        FreeStyleProject testProject = jenkins.createFreeStyleProject();
        testProject.addTrigger(trigger);
        testProject.setScm(new GitSCM(gitRepoUrl));
        QueueTaskFuture<?> future = testProject.scheduleBuild2(
                0, new ParametersAction(new StringParameterValue("gitlabTargetBranch", "master")));
        future.get();

        assertThrows(
                HttpResponses.HttpResponseException.class,
                () -> new NoteBuildAction(testProject, getJson("NoteEvent_alreadyBuiltMR.json"), null)
                        .execute(response));
        verify(trigger).onPost(any(NoteHook.class));
    }

    @Test
    void build_alreadyBuiltMR_differentTargetBranch() throws Exception {
        FreeStyleProject testProject = jenkins.createFreeStyleProject();
        testProject.addTrigger(trigger);
        testProject.setScm(new GitSCM(gitRepoUrl));
        QueueTaskFuture<?> future = testProject.scheduleBuild2(
                0,
                new GitLabWebHookCause(causeData()
                        .withActionType(CauseData.ActionType.NOTE)
                        .withSourceProjectId(1)
                        .withTargetProjectId(1)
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
                        .withLastCommit("123")
                        .withTargetProjectUrl("https://gitlab.org/test")
                        .build()));
        future.get();

        assertThrows(
                HttpResponses.HttpResponseException.class,
                () -> new NoteBuildAction(testProject, getJson("NoteEvent_alreadyBuiltMR.json"), null)
                        .execute(response));
        verify(trigger).onPost(any(NoteHook.class));
    }

    @Test
    void build_issueCommentWithoutMergeRequest() throws Exception {
        FreeStyleProject testProject = jenkins.createFreeStyleProject();
        GitLabPushTrigger realTrigger = new GitLabPushTrigger();
        realTrigger.setTriggerOnNoteRequest(true);
        realTrigger.setNoteRegex(".*");
        testProject.addTrigger(realTrigger);

        String issueNoteJson = """
                {
                  "object_kind": "note",
                  "user": {
                    "name": "Administrator",
                    "username": "root"
                  },
                  "project_id": 5,
                  "object_attributes": {
                    "id": 1245,
                    "note": "Issue comment text",
                    "noteable_type": "Issue"
                  },
                  "issue": {
                    "id": 10,
                    "iid": 2,
                    "title": "Sample issue"
                  }
                }
                """;

        assertThrows(
                HttpResponses.HttpResponseException.class,
                () -> new NoteBuildAction(testProject, issueNoteJson, null).execute(response));
        jenkins.waitUntilNoActivity();
        assertNull(testProject.getLastBuild());
    }

    private String getJson(String name) throws Exception {
        return IOUtils.toString(getClass().getResourceAsStream(name), StandardCharsets.UTF_8)
                .replace("${commitSha1}", commitSha1);
    }
}
