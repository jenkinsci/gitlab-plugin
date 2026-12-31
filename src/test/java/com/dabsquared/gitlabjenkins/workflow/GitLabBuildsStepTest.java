package com.dabsquared.gitlabjenkins.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;
import static org.mockserver.model.StringBody.subString;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.CredentialsStore;
import com.cloudbees.plugins.credentials.SystemCredentialsProvider;
import com.cloudbees.plugins.credentials.domains.Domain;
import com.dabsquared.gitlabjenkins.GitLabPushTrigger;
import com.dabsquared.gitlabjenkins.connection.GitLabConnection;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionConfig;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.impl.V4GitLabClientBuilder;
import com.dabsquared.gitlabjenkins.trigger.TriggerOpenMergeRequest;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterType;
import hudson.model.Result;
import hudson.util.Secret;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import jenkins.model.Jenkins;
import org.apache.commons.io.IOUtils;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.job.properties.PipelineTriggersJobProperty;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.mockserver.client.MockServerClient;
import org.mockserver.junit.jupiter.MockServerExtension;
import org.mockserver.verify.VerificationTimes;

@WithJenkins
@ExtendWith(MockServerExtension.class)
class GitLabBuildsStepTest {
    private static final String SHA = "da1560886d4f094c3e6c9ef40349f7d38b5d27d7";

    private static JenkinsRule j;
    private static MockServerClient api;

    @BeforeAll
    static void setUp(JenkinsRule rule, MockServerClient client) throws Exception {
        j = rule;
        api = client;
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
        j.get(GitLabConnectionConfig.class)
                .addConnection(new GitLabConnection(
                        "test-connection",
                        "http://localhost:" + api.getPort() + "/gitlab",
                        "apiTokenId",
                        new V4GitLabClientBuilder(),
                        false,
                        10,
                        10));
    }

    @BeforeEach
    void mockGitLab() {
        api.reset();
        api.when(request().withMethod("GET").withPath("/gitlab/api/v4/projects/15/repository/commits/" + SHA))
                .respond(response().withStatusCode(200));
        api.when(statusRequest()).respond(response().withStatusCode(200));
    }

    @Test
    void laterBlockFailureUpdatesItsPendingStatuses() throws Exception {
        WorkflowRun control = trigger(j, "control", """
            gitlabBuilds(builds: ['control-deploy'], attachStatusToMergeRequestPipeline: false) {
                error 'Deployment precheck failed'
            }
            """);
        j.assertBuildStatus(Result.FAILURE, control);
        api.verify(status("control-deploy", "pending"), VerificationTimes.once());
        api.verify(status("control-deploy", "failed"), VerificationTimes.once());

        WorkflowRun run = trigger(j, "sequential", """
            gitlabBuilds(builds: ['compile'], attachStatusToMergeRequestPipeline: false) {
                gitlabCommitStatus(name: 'compile', attachStatusToMergeRequestPipeline: false) { echo 'Compile passed' }
            }
            gitlabBuilds(builds: ['deploy'], attachStatusToMergeRequestPipeline: false) {
                error 'Deployment precheck failed'
            }
            """);
        j.assertBuildStatus(Result.FAILURE, run);
        api.verify(status("compile", "success"), VerificationTimes.once());
        api.verify(status("deploy", "pending"), VerificationTimes.once());
        api.verify(status("deploy", "failed"), VerificationTimes.once());
    }

    @Test
    void laterBlockRecognizesStatusesUpdatedByBothSteps() throws Exception {
        WorkflowRun run = trigger(j, "completed", """
            gitlabBuilds(builds: ['compile']) {
                gitlabCommitStatus(name: 'compile') { echo 'Compile passed' }
            }
            gitlabBuilds(builds: ['test', 'deploy']) {
                gitlabCommitStatus(name: 'test') { echo 'Tests passed' }
                updateGitlabCommitStatus(name: 'deploy', state: 'success')
            }
            gitlabBuilds(builds: ['publish', 'release']) {
                gitlabCommitStatus(name: 'publish') { echo 'Publish passed' }
                updateGitlabCommitStatus(name: 'release', state: 'success')
                error 'Unexpected failure after reporting both statuses'
            }
            """);
        j.assertBuildStatus(Result.FAILURE, run);
        api.verify(status("test", "success"), VerificationTimes.once());
        api.verify(status("deploy", "success"), VerificationTimes.once());
        api.verify(status("test", "failed"), VerificationTimes.never());
        api.verify(status("deploy", "failed"), VerificationTimes.never());
        api.verify(status("publish", "success"), VerificationTimes.once());
        api.verify(status("release", "success"), VerificationTimes.once());
        api.verify(status("publish", "failed"), VerificationTimes.never());
        api.verify(status("release", "failed"), VerificationTimes.never());
        j.assertLogNotContains("There are still pending GitLab builds", run);
    }

    @Test
    void nestedBlocksTrackTheirOwnPendingStatuses() throws Exception {
        WorkflowRun run = trigger(j, "nested", """
            gitlabBuilds(builds: ['outer']) {
                gitlabBuilds(builds: ['inner']) {
                    gitlabCommitStatus(name: 'inner') { echo 'Inner passed' }
                }
                error 'Outer failed before its build started'
            }
            """);
        j.assertBuildStatus(Result.FAILURE, run);
        api.verify(status("inner", "success"), VerificationTimes.once());
        api.verify(status("inner", "failed"), VerificationTimes.never());
        api.verify(status("outer", "failed"), VerificationTimes.once());
        j.assertLogNotContains("There are still pending GitLab builds", run);
    }

    @Test
    void parallelBlocksTrackTheirOwnPendingStatuses() throws Exception {
        WorkflowRun run = trigger(j, "parallel", """
            def compileStarted = false
            def deployDone = false
            parallel compile: {
                gitlabBuilds(builds: ['compile']) {
                    compileStarted = true
                    waitUntil { deployDone }
                    gitlabCommitStatus(name: 'compile') { echo 'Compile passed' }
                }
            }, deploy: {
                waitUntil { compileStarted }
                try {
                    catchError {
                        gitlabBuilds(builds: ['deploy']) {
                            error 'Deployment precheck failed'
                        }
                    }
                } finally {
                    deployDone = true
                }
            }
            """);
        j.assertBuildStatus(Result.FAILURE, run);
        api.verify(status("compile", "success"), VerificationTimes.once());
        api.verify(status("compile", "failed"), VerificationTimes.never());
        api.verify(status("deploy", "failed"), VerificationTimes.once());
    }

    private WorkflowRun trigger(JenkinsRule j, String name, String pipeline) throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class, name);
        job.addProperty(new GitLabConnectionProperty("test-connection"));
        GitLabPushTrigger trigger = new GitLabPushTrigger();
        trigger.setTriggerOnPush(true);
        trigger.setTriggerOpenMergeRequestOnPush(TriggerOpenMergeRequest.never);
        trigger.setBranchFilterType(BranchFilterType.All);
        trigger.setSecretToken("webhook-secret");
        job.addProperty(new PipelineTriggersJobProperty(List.of(trigger)));
        job.setDefinition(new CpsFlowDefinition(pipeline, true));
        job.setQuietPeriod(0);
        String payload = IOUtils.toString(
                getClass().getResourceAsStream("/com/dabsquared/gitlabjenkins/webhook/build/PushEvent.json"),
                StandardCharsets.UTF_8);
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder(URI.create(j.getURL().toString() + "project/" + name))
                                .header("X-Gitlab-Event", "Push Hook")
                                .header("X-Gitlab-Token", "webhook-secret")
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(payload))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        j.waitUntilNoActivity();
        return job.getLastBuild();
    }

    private org.mockserver.model.HttpRequest statusRequest() {
        return request().withMethod("POST").withPath("/gitlab/api/v4/projects/15/statuses/" + SHA);
    }

    private org.mockserver.model.HttpRequest status(String name, String state) {
        return statusRequest().withBody(subString("state=" + state + "&ref=master&context=" + name));
    }
}
