package com.dabsquared.gitlabjenkins.trigger.handler.note;

import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.CommitBuilder.commit;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.MergeRequestLabelBuilder.mergeRequestLabel;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.MergeRequestObjectAttributesBuilder.mergeRequestObjectAttributes;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.NoteHookBuilder.noteHook;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.NoteObjectAttributesBuilder.noteObjectAttributes;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.ProjectBuilder.project;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.UserBuilder.user;
import static com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterConfig.BranchFilterConfigBuilder.branchFilterConfig;
import static com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilterFactory.newMergeRequestLabelFilter;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.dabsquared.gitlabjenkins.GitLabPushTrigger;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.NoteHook;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.State;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.User;
import com.dabsquared.gitlabjenkins.testing.TestLogHandler;
import com.dabsquared.gitlabjenkins.testhelpers.LoopbackGitRepository;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterFactory;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterType;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.EnvVars;
import hudson.Launcher;
import hudson.model.AbstractBuild;
import hudson.model.BuildListener;
import hudson.model.FreeStyleProject;
import hudson.plugins.git.GitSCM;
import hudson.util.OneShotEvent;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Date;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.TestBuilder;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/**
 * @author Nikolay Ustinov
 */
@WithJenkins
class NoteHookTriggerHandlerImplTest {
    private record Pair(Object first, Object second) {}

    private static void assertPair(Pair pair) {
        switch (pair) {
            case Pair(var first, var second) when first == null -> assertNull(second);
            case Pair(var first, var second) when second == null -> assertNull(first);
            case Pair(var first, var second) -> assertEquals(first, second);
        }
    }

    private static JenkinsRule jenkins;

    @TempDir
    private File tmp;

    @RegisterExtension
    final LoopbackGitRepository repository = new LoopbackGitRepository();

    private NoteHookTriggerHandler noteHookTriggerHandler;

    @BeforeAll
    static void setUp(JenkinsRule rule) {
        jenkins = rule;
    }

    @BeforeEach
    void setUp() {
        noteHookTriggerHandler = new NoteHookTriggerHandlerImpl("ci-run");
    }

    @Test
    void note_emptyTriggerPattern_logsDiagnostic() throws IOException {
        assertDiagnosticLogged(
                "",
                "ci-run",
                "webhook rejected: no trigger phrase pattern configured");
    }

    @Test
    void note_nonMatchingTriggerPhrase_logsDiagnostic() throws IOException {
        assertDiagnosticLogged(
                "ci-run",
                "please ci-run",
                "webhook rejected: note does not match the configured trigger phrase pattern");
    }

    @Test
    void note_matchingTriggerPhrase_logsDiagnostic() throws IOException {
        assertDiagnosticLogged(
                "ci-run",
                "ci-run",
                "note matched the configured trigger phrase pattern");
    }

    private void assertDiagnosticLogged(String noteRegex, String note, String expectedMessage)
            throws IOException {
        Logger logger = Logger.getLogger(NoteHookTriggerHandlerImpl.class.getName());
        Level previousLevel = logger.getLevel();
        TestLogHandler logHandler = new TestLogHandler();

        logger.setLevel(Level.FINEST);
        logger.addHandler(logHandler);

        try {
            NoteHookTriggerHandler handler = new NoteHookTriggerHandlerImpl(noteRegex);
            WebhookDiagnosticContext diagnosticContext = WebhookDiagnosticContext.create();
            Date currentDate = new Date();

            NoteHook hook = noteHook()
                    .withObjectAttributes(noteObjectAttributes()
                            .withId(1L)
                            .withNote(note)
                            .withAuthorId(1)
                            .withProjectId(1)
                            .withCreatedAt(currentDate)
                            .withUpdatedAt(currentDate)
                            .withUrl("https://gitlab.org/test/merge_requests/1#note_1")
                            .build())
                    .withMergeRequest(mergeRequestObjectAttributes()
                            .withState(State.opened)
                            .withIid(1)
                            .withTitle("test")
                            .withTargetProjectId(1)
                            .withSourceProjectId(1)
                            .withSourceBranch("feature")
                            .withTargetBranch("main")
                            .withLastCommit(
                                    commit()
                                            .withAuthor(user().withName("test").build())
                                            .withId("test-commit")
                                            .build())
                            .withSource(project()
                                    .withName("test")
                                    .withNamespace("test-namespace")
                                    .withHomepage("https://gitlab.org/test")
                                    .withUrl("git@gitlab.org:test.git")
                                    .withSshUrl("git@gitlab.org:test.git")
                                    .withHttpUrl("https://gitlab.org/test.git")
                                    .build())
                            .withTarget(project()
                                    .withName("test")
                                    .withNamespace("test-namespace")
                                    .withHomepage("https://gitlab.org/test")
                                    .withUrl("git@gitlab.org:test.git")
                                    .withSshUrl("git@gitlab.org:test.git")
                                    .withHttpUrl("https://gitlab.org/test.git")
                                    .withWebUrl("https://gitlab.org/test.git")
                                    .build())
                            .build())
                    .withUser(user()
                            .withName("test")
                            .withUsername("test")
                            .withEmail("test@example.com")
                            .build())
                    .build();

            handler.handle(
                    jenkins.createFreeStyleProject(),
                    hook,
                    false,
                    BranchFilterFactory.newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                    newMergeRequestLabelFilter(null),
                    diagnosticContext);

            assertEquals(1, logHandler.getRecords().size());

            LogRecord record = logHandler.getRecords().get(0);
            assertEquals(Level.FINEST, record.getLevel());
            assertEquals("Webhook [id={0}] {1}", record.getMessage());
            assertEquals(diagnosticContext.getCorrelationId(), record.getParameters()[0]);
            assertEquals(expectedMessage, record.getParameters()[1]);
        } finally {
            logger.removeHandler(logHandler);
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void note_ciSkip() throws Exception {
        final OneShotEvent buildTriggered = new OneShotEvent();
        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener)
                    throws InterruptedException, IOException {
                EnvVars env = build.getEnvironment(listener);
                assertNull(env.get("gitlabMergeRequestLabels"));
                buildTriggered.signal();
                return true;
            }
        });
        Date currentDate = new Date();
        project.setQuietPeriod(0);
        noteHookTriggerHandler.handle(
                project,
                noteHook()
                        .withObjectAttributes(noteObjectAttributes()
                                .withId(1L)
                                .withNote("ci-run")
                                .withAuthorId(1)
                                .withProjectId(1)
                                .withCreatedAt(currentDate)
                                .withUpdatedAt(currentDate)
                                .withUrl("https://gitlab.org/test/merge_requests/1#note_1")
                                .build())
                        .withMergeRequest(mergeRequestObjectAttributes()
                                .withDescription("[ci-skip]")
                                .build())
                        .build(),
                true,
                BranchFilterFactory.newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(false));
    }

    @Test
    void note_build() throws Exception {
        note_build(
                user().withName("Charlie")
                        .withUsername("charlie")
                        .withEmail("charlie@example.com")
                        .build(),
                "Charlie",
                "charlie",
                "charlie@example.com");
    }

    @Test
    void note_build_without_webhook_user() throws Exception {
        note_build(null, "test", null, null);
    }

    @Test
    void note_build_falls_back_when_webhook_user_name_is_missing() throws Exception {
        note_build(
                user().withName(null)
                        .withUsername("charlie")
                        .withEmail("charlie@example.com")
                        .build(),
                "test",
                "charlie",
                "charlie@example.com");
    }

    private void note_build(User webhookUser, String expectedName, String expectedUsername, String expectedEmail)
            throws Exception {
        repository.start(tmp);
        final String rawPayload = "{\"object_kind\":\"note\",\"extra\":\"test-value\"}";

        final OneShotEvent buildTriggered = new OneShotEvent();
        FreeStyleProject project = jenkins.createFreeStyleProject();

        GitLabPushTrigger trigger = new GitLabPushTrigger();
        trigger.setExposeRawWebhookPayload(true);
        project.addTrigger(trigger);

        project.setScm(new GitSCM(repository.url()));
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener)
                    throws InterruptedException, IOException {
                EnvVars env = build.getEnvironment(listener);
                assertEquals("bugfix,help needed", env.get("gitlabMergeRequestLabels"));
                assertEquals("opened", env.get("gitlabMergeRequestState"));
                assertPair(new Pair(expectedName, env.get("gitlabUserName")));
                assertPair(new Pair(expectedUsername, env.get("gitlabUserUsername")));
                assertPair(new Pair(expectedEmail, env.get("gitlabUserEmail")));
                assertEquals(rawPayload, env.get("gitlabWebhookPayload"));
                buildTriggered.signal();
                return true;
            }
        });
        Date currentDate = new Date();
        project.setQuietPeriod(0);

        NoteHook hook = noteHook()
                .withObjectAttributes(noteObjectAttributes()
                        .withId(1L)
                        .withNote("ci-run")
                        .withAuthorId(1)
                        .withProjectId(1)
                        .withCreatedAt(currentDate)
                        .withUpdatedAt(currentDate)
                        .withUrl("https://gitlab.org/test/merge_requests/1#note_1")
                        .build())
                .withMergeRequest(mergeRequestObjectAttributes()
                        .withTargetBranch("refs/heads/" + repository.branch())
                        .withState(State.opened)
                        .withIid(1)
                        .withTitle("test")
                        .withTargetProjectId(1)
                        .withSourceProjectId(1)
                        .withSourceBranch("feature")
                        .withTargetBranch("master")
                        .withLabels(Arrays.asList(
                                mergeRequestLabel()
                                        .withId(3)
                                        .withTitle("bugfix")
                                        .withColor("#009966")
                                        .withProjectId(1)
                                        .withCreatedAt(currentDate)
                                        .withUpdatedAt(currentDate)
                                        .withTemplate(false)
                                        .withDescription(null)
                                        .withType("ProjectLabel")
                                        .withGroupId(null)
                                        .build(),
                                mergeRequestLabel()
                                        .withId(4)
                                        .withTitle("help needed")
                                        .withColor("#FF0000")
                                        .withProjectId(1)
                                        .withCreatedAt(currentDate)
                                        .withUpdatedAt(currentDate)
                                        .withTemplate(false)
                                        .withDescription(null)
                                        .withType("ProjectLabel")
                                        .withGroupId(null)
                                        .build()))
                        .withLastCommit(
                                commit().withAuthor(user().withName("test").build())
                                        .withId(repository.commit())
                                        .build())
                        .withSource(project()
                                .withName("test")
                                .withNamespace("test-namespace")
                                .withHomepage("https://gitlab.org/test")
                                .withUrl("git@gitlab.org:test.git")
                                .withSshUrl("git@gitlab.org:test.git")
                                .withHttpUrl("https://gitlab.org/test.git")
                                .build())
                        .withTarget(project()
                                .withName("test")
                                .withNamespace("test-namespace")
                                .withHomepage("https://gitlab.org/test")
                                .withUrl("git@gitlab.org:test.git")
                                .withSshUrl("git@gitlab.org:test.git")
                                .withHttpUrl("https://gitlab.org/test.git")
                                .withWebUrl("https://gitlab.org/test.git")
                                .build())
                        .build())
                .withUser(webhookUser)
                .build();
        hook.setRawPayload(rawPayload);

        noteHookTriggerHandler.handle(
                project,
                hook,
                true,
                BranchFilterFactory.newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(true));
    }
}
