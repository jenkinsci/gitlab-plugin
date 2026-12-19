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
import hudson.util.Secret;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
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
class GitLabCommitStatusStepNameTest {

    private static final String SHA = "abc123";
    private static final String TARGET = "connection: gitLabConnection(gitLabConnection: 'test-connection'),"
            + " builds: [[projectId: 'test/project', revisionHash: '" + SHA + "']]";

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
    void usesStageNameWhenNameIsOmitted() throws Exception {
        run("stage('Lint') { gitlabCommitStatus(" + TARGET + ") { echo 'lint' } }");

        mockServerClient.verify(status("success", "Lint"), VerificationTimes.once());
        mockServerClient.verify(status("success", "jenkins"), VerificationTimes.never());
    }

    @Test
    void explicitNameWins() throws Exception {
        run("stage('Lint') { gitlabCommitStatus(name: 'checks', " + TARGET + ") { echo 'lint' } }");

        mockServerClient.verify(status("success", "checks"), VerificationTimes.once());
    }

    @Test
    void keepsJenkinsOutsideAStage() throws Exception {
        run("gitlabCommitStatus(" + TARGET + ") { echo 'build' }");

        mockServerClient.verify(status("success", "jenkins"), VerificationTimes.once());
    }

    private static void run(String script) throws Exception {
        WorkflowJob project = jenkins.createProject(WorkflowJob.class);
        project.setDefinition(new CpsFlowDefinition(script, true));
        jenkins.buildAndAssertSuccess(project);
    }

    private static HttpRequest statusRequest() {
        return request().withMethod("POST").withPath("/gitlab/api/v4/projects/test%2Fproject/statuses/" + SHA);
    }

    private static HttpRequest status(String state, String name) {
        return statusRequest().withBody(subString("state=" + state + "&context=" + name + "&"));
    }
}
