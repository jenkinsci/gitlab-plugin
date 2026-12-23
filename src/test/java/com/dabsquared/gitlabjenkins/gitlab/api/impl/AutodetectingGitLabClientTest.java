package com.dabsquared.gitlabjenkins.gitlab.api.impl;

import static com.dabsquared.gitlabjenkins.gitlab.api.impl.TestUtility.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.mockserver.matchers.Times.exactly;
import static org.mockserver.matchers.Times.once;

import com.dabsquared.gitlabjenkins.connection.GitlabCredentialResolver;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClientBuilder;
import com.dabsquared.gitlabjenkins.gitlab.api.model.User;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.client.Client;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jboss.resteasy.client.jaxrs.ResteasyClient;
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
class AutodetectingGitLabClientTest {

    private JenkinsRule jenkins;

    private static MockServerClient mockServerClient;
    private String gitLabUrl;
    private GitLabClientBuilder clientBuilder;
    private AutodetectingGitLabClient api;
    private HttpRequest v3Request;
    private HttpRequest v4Request;

    @BeforeAll
    static void setUp(MockServerClient client) {
        mockServerClient = client;
    }

    @BeforeEach
    void setUp(JenkinsRule rule) throws Exception {
        jenkins = rule;

        gitLabUrl = "http://localhost:" + mockServerClient.getPort() + "/gitlab";
        addGitLabApiToken();

        List<GitLabClientBuilder> builders = Arrays.asList(new V3GitLabClientBuilder(), new V4GitLabClientBuilder());
        api = new AutodetectingGitLabClient(
                builders, gitLabUrl, new GitlabCredentialResolver(null, API_TOKEN_ID), true, 10, 10);

        v3Request = versionRequest(V3GitLabApiProxy.ID);
        v4Request = versionRequest(V4GitLabApiProxy.ID);
    }

    @AfterEach
    void tearDown() {
        mockServerClient.reset();
    }

    @Test
    void buildClient_success_v3() throws Exception {
        mockServerClient.when(v3Request).respond(responseOk());
        api.getCurrentUser();
        assertApiImpl(api, V3GitLabApiProxy.class);
        mockServerClient.verify(v3Request, v3Request);
    }

    @Test
    void buildClient_success_v4() throws Exception {
        mockServerClient.when(v3Request).respond(responseNotFound());
        mockServerClient.when(v4Request).respond(responseOk());
        api.getCurrentUser();
        assertApiImpl(api, V4GitLabApiProxy.class);
        mockServerClient.verify(v3Request, v4Request, v4Request);
    }

    @Test
    void buildClient_success_switching_apis() throws Exception {
        mockServerClient.when(v3Request, once()).respond(responseNotFound());
        mockServerClient.when(v4Request, exactly(2)).respond(responseOk());
        api.getCurrentUser();
        assertApiImpl(api, V4GitLabApiProxy.class);

        mockServerClient.when(v4Request, once()).respond(responseNotFound());
        mockServerClient.when(v3Request, exactly(2)).respond(responseOk());
        api.getCurrentUser();
        assertApiImpl(api, V3GitLabApiProxy.class);

        mockServerClient.verify(v3Request, v4Request, v4Request, v3Request, v3Request);
    }

    @Test
    void buildClient_no_match() {
        mockServerClient.when(v3Request).respond(responseNotFound());
        mockServerClient.when(v4Request).respond(responseNotFound());

        assertThrows(NoSuchElementException.class, () -> api.getCurrentUser());
        mockServerClient.verify(v3Request, v4Request);
    }

    @Test
    void autodetect_closes_rejected_candidate_clients() throws Exception {
        GitLabClient rejectedClient = mockCloseableClient();
        when(rejectedClient.getCurrentUser()).thenThrow(new NotFoundException());

        User user = new User();
        GitLabClient acceptedClient = mockCloseableClient();
        when(acceptedClient.getCurrentUser()).thenReturn(user);

        GitLabClientBuilder rejectedBuilder = fixedBuilder("rejected", 1, rejectedClient);
        GitLabClientBuilder acceptedBuilder = fixedBuilder("accepted", 2, acceptedClient);

        AutodetectingGitLabClient client = new AutodetectingGitLabClient(
                Arrays.asList(rejectedBuilder, acceptedBuilder),
                gitLabUrl,
                new GitlabCredentialResolver(null, API_TOKEN_ID),
                true,
                10,
                10);

        assertEquals(user, client.getCurrentUser());
        verify((AutoCloseable) rejectedClient, times(1)).close();
        verify((AutoCloseable) acceptedClient, never()).close();

        client.close();
        verify((AutoCloseable) acceptedClient, times(1)).close();
    }

    @Test
    void reset_closes_previous_delegate_client() throws Exception {
        User user = new User();
        GitLabClient initialClient = mockCloseableClient();
        when(initialClient.getCurrentUser())
                .thenReturn(user) // autodetect
                .thenReturn(user) // first call
                .thenThrow(new NotFoundException()); // triggers reset

        GitLabClient replacementClient = mockCloseableClient();
        when(replacementClient.getCurrentUser()).thenReturn(user);

        AtomicInteger builds = new AtomicInteger();
        GitLabClientBuilder builder = new GitLabClientBuilder("switching", 1) {
            @Override
            public GitLabClient buildClient(
                    String url,
                    GitlabCredentialResolver credentialResolver,
                    boolean ignoreCertificateErrors,
                    int connectionTimeout,
                    int readTimeout) {
                return builds.getAndIncrement() == 0 ? initialClient : replacementClient;
            }
        };

        AutodetectingGitLabClient client = new AutodetectingGitLabClient(
                Collections.singletonList(builder),
                gitLabUrl,
                new GitlabCredentialResolver(null, API_TOKEN_ID),
                true,
                10,
                10);

        assertEquals(user, client.getCurrentUser());
        verify((AutoCloseable) initialClient, never()).close();

        assertEquals(user, client.getCurrentUser());
        verify((AutoCloseable) initialClient, times(1)).close();
        verify((AutoCloseable) replacementClient, never()).close();
        assertEquals(2, builds.get());
    }

    @Test
    void concurrent_initialization_runs_autodetect_once() throws Exception {
        User user = new User();
        GitLabClient delegateClient = mockCloseableClient();
        when(delegateClient.getCurrentUser()).thenAnswer(invocation -> {
            Thread.sleep(50);
            return user;
        });

        AtomicInteger builds = new AtomicInteger();
        GitLabClientBuilder builder = new GitLabClientBuilder("concurrent-init", 1) {
            @Override
            public GitLabClient buildClient(
                    String url,
                    GitlabCredentialResolver credentialResolver,
                    boolean ignoreCertificateErrors,
                    int connectionTimeout,
                    int readTimeout) {
                builds.incrementAndGet();
                return delegateClient;
            }
        };

        AutodetectingGitLabClient client = new AutodetectingGitLabClient(
                Collections.singletonList(builder),
                gitLabUrl,
                new GitlabCredentialResolver(null, API_TOKEN_ID),
                true,
                10,
                10);

        int threads = 8;
        runConcurrently(threads, () -> assertEquals(user, client.getCurrentUser()));
        assertEquals(1, builds.get());
        verify((AutoCloseable) delegateClient, never()).close();
    }

    @Test
    void concurrent_reset_runs_autodetect_once_and_closes_stale_delegate() throws Exception {
        User user = new User();
        GitLabClient staleClient = mockCloseableClient();
        when(staleClient.getCurrentUser())
                .thenReturn(user) // initial autodetect
                .thenReturn(user) // initial call
                .thenThrow(new NotFoundException()); // concurrent callers all hit NotFoundException

        GitLabClient freshClient = mockCloseableClient();
        when(freshClient.getCurrentUser()).thenAnswer(invocation -> {
            Thread.sleep(50);
            return user;
        });

        AtomicInteger builds = new AtomicInteger();
        GitLabClientBuilder builder = new GitLabClientBuilder("concurrent-reset", 1) {
            @Override
            public GitLabClient buildClient(
                    String url,
                    GitlabCredentialResolver credentialResolver,
                    boolean ignoreCertificateErrors,
                    int connectionTimeout,
                    int readTimeout) {
                return builds.getAndIncrement() == 0 ? staleClient : freshClient;
            }
        };

        AutodetectingGitLabClient client = new AutodetectingGitLabClient(
                Collections.singletonList(builder),
                gitLabUrl,
                new GitlabCredentialResolver(null, API_TOKEN_ID),
                true,
                10,
                10);

        assertEquals(user, client.getCurrentUser());

        int threads = 8;
        runConcurrently(threads, () -> assertEquals(user, client.getCurrentUser()));
        assertEquals(2, builds.get());
        verify((AutoCloseable) staleClient, times(1)).close();
        verify((AutoCloseable) freshClient, never()).close();
    }

    @Test
    void resteasy_client_is_closed_on_close_and_when_rejected() throws Exception {
        Client jaxrsClient = mock(Client.class);
        ResteasyGitLabClient resteasyClient =
                new ResteasyGitLabClient(gitLabUrl, mock(GitLabApiProxy.class), mr -> 1, jaxrsClient);
        resteasyClient.close();
        verify(jaxrsClient, times(1)).close();

        mockServerClient.when(v3Request).respond(responseNotFound());
        mockServerClient.when(v4Request).respond(responseOk());
        api.getCurrentUser();

        Field delegateField = AutodetectingGitLabClient.class.getDeclaredField("delegate");
        delegateField.setAccessible(true);
        ResteasyGitLabClient activeDelegate = (ResteasyGitLabClient) delegateField.get(api);
        Field clientField = ResteasyGitLabClient.class.getDeclaredField("client");
        clientField.setAccessible(true);
        ResteasyClient underlyingClient = (ResteasyClient) clientField.get(activeDelegate);

        api.close();
        assertTrue(underlyingClient.isClosed());
    }

    private static GitLabClient mockCloseableClient() {
        return mock(GitLabClient.class, withSettings().extraInterfaces(AutoCloseable.class));
    }

    private static GitLabClientBuilder fixedBuilder(String id, int ordinal, GitLabClient client) {
        return new GitLabClientBuilder(id, ordinal) {
            @Override
            public GitLabClient buildClient(
                    String url,
                    GitlabCredentialResolver credentialResolver,
                    boolean ignoreCertificateErrors,
                    int connectionTimeout,
                    int readTimeout) {
                return client;
            }
        };
    }

    private static void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    task.run();
                    return null;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
