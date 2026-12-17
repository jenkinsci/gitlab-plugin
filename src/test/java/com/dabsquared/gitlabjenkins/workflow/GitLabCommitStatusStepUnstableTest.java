package com.dabsquared.gitlabjenkins.workflow;

import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;
import static org.mockserver.model.StringBody.subString;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.CredentialsStore;
import com.cloudbees.plugins.credentials.SystemCredentialsProvider;
import com.cloudbees.plugins.credentials.domains.Domain;
import com.dabsquared.gitlabjenkins.connection.GitLabConnection;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionConfig;
import com.dabsquared.gitlabjenkins.gitlab.api.impl.V4GitLabClientBuilder;
import hudson.model.Result;
import hudson.util.Secret;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
class GitLabCommitStatusStepUnstableTest {

    private static final String SHA = "abc123";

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
                        "test-connection",
                        "http://localhost:" + client.getPort() + "/gitlab",
                        "apiTokenId",
                        new V4GitLabClientBuilder(),
                        false,
                        10,
                        10));
    }

    @BeforeEach
    void mockGitLab() {
        mockServerClient
                .when(request()
                        .withMethod("GET")
                        .withPath("/gitlab/api/v4/projects/test%2Fproject/repository/commits/" + SHA))
                .respond(response().withStatusCode(200));
        mockServerClient.when(statusRequest()).respond(response().withStatusCode(200));
    }

    @AfterEach
    void tearDown() {
        mockServerClient.reset();
    }

    @Test
    void unstableInsideTheBlockReportsFailed() throws Exception {
        WorkflowRun run = runPipeline(block("tests", "unstable 'some tests failed'"));

        jenkins.assertBuildStatus(Result.UNSTABLE, run);
        mockServerClient.verify(status("tests", "failed"), VerificationTimes.once());
        mockServerClient.verify(status("tests", "success"), VerificationTimes.never());
    }

    @Test
    void warnErrorInsideTheBlockReportsFailed() throws Exception {
        WorkflowRun run = runPipeline(block("lint", "warnError('lint failed') { error 'boom' }"));

        jenkins.assertBuildStatus(Result.UNSTABLE, run);
        mockServerClient.verify(status("lint", "failed"), VerificationTimes.once());
    }

    @Test
    void earlierUnstableBlockDoesNotFailALaterBlock() throws Exception {
        WorkflowRun run = runPipeline(block("tests", "unstable 'some tests failed'") + block("deploy", "echo 'ok'"));

        jenkins.assertBuildStatus(Result.UNSTABLE, run);
        mockServerClient.verify(status("tests", "failed"), VerificationTimes.once());
        mockServerClient.verify(status("deploy", "success"), VerificationTimes.once());
    }

    @Test
    void unstableParallelBlockDoesNotFailAnOverlappingCleanSibling() throws Exception {
        // Both blocks are open when the tests block becomes unstable, and the clean deploy block ends first.
        // failFast only stops a branch from waiting forever if the other one throws before setting its flag.
        WorkflowRun run = runPipeline("def deployStarted = false\n"
                + "def testsUnstable = false\n"
                + "def deployDone = false\n"
                + "parallel tests: {\n"
                + block(
                        "tests",
                        "waitUntil { deployStarted }; unstable 'some tests failed'; testsUnstable = true;"
                                + " waitUntil { deployDone }")
                + "}, deploy: {\n"
                + block("deploy", "deployStarted = true; waitUntil { testsUnstable }; echo 'ok'")
                + "deployDone = true\n"
                + "}, failFast: true\n");

        jenkins.assertBuildStatus(Result.UNSTABLE, run);
        mockServerClient.verify(status("tests", "failed"), VerificationTimes.once());
        mockServerClient.verify(status("tests", "success"), VerificationTimes.never());
        mockServerClient.verify(status("deploy", "success"), VerificationTimes.once());
        mockServerClient.verify(status("deploy", "failed"), VerificationTimes.never());
    }

    @Test
    void unstableParallelBranchInsideTheBlockReportsFailed() throws Exception {
        WorkflowRun run = runPipeline(
                block("tests", "parallel lint: { echo 'ok' }, unit: { unstable 'some tests failed' }; echo 'joined'"));

        jenkins.assertBuildStatus(Result.UNSTABLE, run);
        mockServerClient.verify(status("tests", "failed"), VerificationTimes.once());
        mockServerClient.verify(status("tests", "success"), VerificationTimes.never());
    }

    @Test
    void cleanBlockReportsSuccess() throws Exception {
        WorkflowRun run = runPipeline(block("build", "echo 'ok'"));

        jenkins.assertBuildStatus(Result.SUCCESS, run);
        mockServerClient.verify(status("build", "success"), VerificationTimes.once());
    }

    private static String block(String name, String body) {
        return "gitlabCommitStatus(name: '" + name
                + "', connection: gitLabConnection(gitLabConnection: 'test-connection'),"
                + " builds: [[projectId: 'test/project', revisionHash: '" + SHA + "']]) { " + body + " }\n";
    }

    private static WorkflowRun runPipeline(String script) throws Exception {
        WorkflowJob project = jenkins.createProject(WorkflowJob.class);
        project.setDefinition(new CpsFlowDefinition(script, true));
        return project.scheduleBuild2(0).get();
    }

    private static HttpRequest statusRequest() {
        return request().withMethod("POST").withPath("/gitlab/api/v4/projects/test%2Fproject/statuses/" + SHA);
    }

    private static HttpRequest status(String name, String state) {
        return statusRequest().withBody(subString("state=" + state + "&context=" + name));
    }
}
