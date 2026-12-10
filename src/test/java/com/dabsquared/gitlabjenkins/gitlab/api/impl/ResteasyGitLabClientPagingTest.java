package com.dabsquared.gitlabjenkins.gitlab.api.impl;

import static com.dabsquared.gitlabjenkins.gitlab.api.impl.TestUtility.addGitLabApiToken;
import static com.dabsquared.gitlabjenkins.gitlab.api.impl.TestUtility.buildClientWithDefaults;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.gitlab.api.model.Branch;
import com.dabsquared.gitlabjenkins.gitlab.api.model.Label;
import java.util.List;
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

@WithJenkins
@ExtendWith(MockServerExtension.class)
class ResteasyGitLabClientPagingTest {

    private static final String BRANCHES = "/gitlab/api/v4/projects/1/repository/branches";
    private static final String LABELS = "/gitlab/api/v4/projects/1/labels";

    private static MockServerClient mockServerClient;
    private GitLabClient client;

    @BeforeAll
    static void setUp(MockServerClient mockServer) {
        mockServerClient = mockServer;
    }

    @BeforeEach
    void setUp(JenkinsRule rule) throws Exception {
        addGitLabApiToken();
        client = buildClientWithDefaults(
                new V4GitLabClientBuilder(), "http://localhost:" + mockServerClient.getPort() + "/gitlab");
    }

    @AfterEach
    void tearDown() {
        mockServerClient.reset();
    }

    @Test
    void readsAllPagesOfBranches() {
        respond(page(BRANCHES, 2), "[{\"name\":\"feature/b\"}]");
        respond(page(BRANCHES, 3), "[]");
        // like GitLab, answer with the first page when no page is asked for
        respond(request().withPath(BRANCHES), "[{\"name\":\"main\"},{\"name\":\"feature/a\"}]");

        List<String> names =
                client.getBranches("1").stream().map(Branch::getName).toList();

        assertEquals(List.of("main", "feature/a", "feature/b"), names);
    }

    @Test
    void readsAllPagesOfLabels() {
        respond(page(LABELS, 2), "[{\"name\":\"review\"}]");
        respond(page(LABELS, 3), "[]");
        respond(request().withPath(LABELS), "[{\"name\":\"bug\"},{\"name\":\"feature\"}]");

        List<String> names = client.getLabels("1").stream().map(Label::getName).toList();

        assertEquals(List.of("bug", "feature", "review"), names);
    }

    @Test
    void stopsWhenTheServerIgnoresThePageNumber() {
        respond(request().withPath(BRANCHES), "[{\"name\":\"main\"}]");

        List<String> names =
                client.getBranches("1").stream().map(Branch::getName).toList();

        assertEquals(List.of("main"), names);
    }

    private static HttpRequest page(String path, int number) {
        return request()
                .withPath(path)
                .withQueryStringParameter("page", String.valueOf(number))
                .withQueryStringParameter("per_page", "100");
    }

    private static void respond(HttpRequest expected, String json) {
        mockServerClient
                .when(expected)
                .respond(response()
                        .withHeader("Content-Type", "application/json")
                        .withBody(json));
    }
}
