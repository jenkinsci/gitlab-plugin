package com.dabsquared.gitlabjenkins.workflow;

import static com.dabsquared.gitlabjenkins.cause.CauseDataBuilder.causeData;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.CredentialsStore;
import com.cloudbees.plugins.credentials.SystemCredentialsProvider;
import com.cloudbees.plugins.credentials.domains.Domain;
import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.cause.GitLabWebHookCause;
import com.dabsquared.gitlabjenkins.connection.GitLabConnection;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionConfig;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.impl.V4GitLabClientBuilder;
import hudson.model.CauseAction;
import hudson.model.Result;
import hudson.util.Secret;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.mockserver.client.MockServerClient;
import org.mockserver.junit.jupiter.MockServerExtension;
import org.mockserver.model.HttpRequest;
import org.mockserver.verify.VerificationTimes;

@WithJenkins
@ExtendWith(MockServerExtension.class)
class AcceptGitLabMergeRequestStepTest {

    private static final String CONNECTION = "test-connection";
    private static final int PROJECT_ID = 3;
    private static final int MERGE_REQUEST_IID = 1;

    private static JenkinsRule jenkins;
    private static MockServerClient mockServerClient;

    @BeforeAll
    static void setUp(JenkinsRule rule, MockServerClient client) throws Exception {
        jenkins = rule;
        mockServerClient = client;
        for (CredentialsStore store : CredentialsProvider.lookupStores(Jenkins.get())) {
            if (store instanceof SystemCredentialsProvider.StoreImpl) {
                store.addCredentials(
                        Domain.global(),
                        new StringCredentialsImpl(
                                CredentialsScope.SYSTEM,
                                "apiTokenId",
                                "GitLab API Token",
                                Secret.fromString("secret")));
            }
        }
        jenkins.get(GitLabConnectionConfig.class)
                .addConnection(new GitLabConnection(
                        CONNECTION,
                        "http://localhost:" + client.getPort() + "/gitlab",
                        "apiTokenId",
                        new V4GitLabClientBuilder(),
                        false,
                        10,
                        10));
    }

    @AfterEach
    void tearDown() {
        mockServerClient.reset();
    }

    @Test
    void failsWhenGitLabRefusesTheMerge() throws Exception {
        mockServerClient
                .when(acceptRequest())
                .respond(response().withStatusCode(422).withBody("{\"message\":\"Branch cannot be merged\"}"));

        WorkflowRun run = runPipeline("acceptGitLabMR()");

        jenkins.assertBuildStatus(Result.FAILURE, run);
        jenkins.assertLogContains("Failed to accept merge request for project '" + PROJECT_ID + "'", run);
    }

    @Test
    void failureCanBeCaughtInThePipeline() throws Exception {
        mockServerClient.when(acceptRequest()).respond(response().withStatusCode(405));

        WorkflowRun run = runPipeline("try { acceptGitLabMR() } catch (err) { echo 'not merged: ' + err.message }");

        jenkins.assertBuildStatus(Result.SUCCESS, run);
        jenkins.assertLogContains("not merged: Failed to accept merge request", run);
    }

    @Test
    void succeedsWhenGitLabMergesTheMergeRequest() throws Exception {
        mockServerClient.when(acceptRequest()).respond(response().withStatusCode(200));

        WorkflowRun run = runPipeline("acceptGitLabMR()");

        jenkins.assertBuildStatus(Result.SUCCESS, run);
        mockServerClient.verify(acceptRequest(), VerificationTimes.once());
    }

    private WorkflowRun runPipeline(String script) throws Exception {
        WorkflowJob project = jenkins.createProject(WorkflowJob.class);
        project.addProperty(new GitLabConnectionProperty(CONNECTION));
        project.setDefinition(new CpsFlowDefinition(script, true));
        GitLabWebHookCause cause = new GitLabWebHookCause(mergeRequestCause());
        return project.scheduleBuild2(0, new CauseAction(cause)).get();
    }

    private static HttpRequest acceptRequest() {
        return request()
                .withPath("/gitlab/api/v4/projects/" + PROJECT_ID + "/merge_requests/" + MERGE_REQUEST_IID + "/merge")
                .withMethod("PUT");
    }

    private static CauseData mergeRequestCause() {
        return causeData()
                .withActionType(CauseData.ActionType.MERGE)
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
                .withMergeRequestId(10)
                .withMergeRequestIid(MERGE_REQUEST_IID)
                .withTargetBranch("master")
                .withTargetRepoName("test")
                .withTargetNamespace("test-namespace")
                .withTargetRepoSshUrl("git@gitlab.org:test.git")
                .withTargetRepoHttpUrl("https://gitlab.org/test.git")
                .withTriggeredByUser("test")
                .withLastCommit("123")
                .withTargetProjectUrl("https://gitlab.org/test")
                .build();
    }
}
