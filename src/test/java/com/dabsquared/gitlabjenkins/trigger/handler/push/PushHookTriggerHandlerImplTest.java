package com.dabsquared.gitlabjenkins.trigger.handler.push;

import static com.dabsquared.gitlabjenkins.cause.CauseDataBuilder.causeData;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.CommitBuilder.commit;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.ProjectBuilder.project;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.PushHookBuilder.pushHook;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.RepositoryBuilder.repository;
import static com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterConfig.BranchFilterConfigBuilder.branchFilterConfig;
import static com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterFactory.newBranchFilter;
import static com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilterFactory.newMergeRequestLabelFilter;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.dabsquared.gitlabjenkins.cause.CauseData;
import com.dabsquared.gitlabjenkins.cause.GitLabWebHookCause;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.PushHookBuilder;
import com.dabsquared.gitlabjenkins.testing.TestLogHandler;
import com.dabsquared.gitlabjenkins.testhelpers.LoopbackGitRepository;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterType;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.Launcher;
import hudson.model.AbstractBuild;
import hudson.model.BuildListener;
import hudson.model.CauseAction;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.plugins.git.GitSCM;
import hudson.util.OneShotEvent;
import java.io.File;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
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
 * @author Robin Müller
 */
@WithJenkins
class PushHookTriggerHandlerImplTest {

    private static JenkinsRule jenkins;

    @TempDir
    private File tmp;

    @RegisterExtension
    final LoopbackGitRepository repository = new LoopbackGitRepository();

    private PushHookTriggerHandler pushHookTriggerHandler;

    @BeforeAll
    static void setUp(JenkinsRule rule) {
        jenkins = rule;
    }

    @BeforeEach
    void setUp() {
        pushHookTriggerHandler = new PushHookTriggerHandlerImpl(false);
    }

    @Test
    void causeAction_keepsDifferentGitLabWebhookCauses() {
        CauseAction action = new CauseAction(
                new GitLabWebHookCause(createCauseData("commit-1")),
                new GitLabWebHookCause(createCauseData("commit-2")));

        assertEquals(2, action.getCauses().size());
        assertEquals(
                "commit-1",
                ((GitLabWebHookCause) action.getCauses().get(0)).getData().getAfter());
        assertEquals(
                "commit-2",
                ((GitLabWebHookCause) action.getCauses().get(1)).getData().getAfter());
    }

    @Test
    void causeAction_keepsDifferentCausesWhenTriggerPhraseDiffers() {
        CauseAction action = new CauseAction(
                new GitLabWebHookCause(createCauseData("same-commit", "first comment")),
                new GitLabWebHookCause(createCauseData("same-commit", "second comment")));

        assertEquals(2, action.getCauses().size());
        assertEquals(
                "first comment",
                ((GitLabWebHookCause) action.getCauses().get(0))
                        .getData()
                        .getBuildVariables()
                        .get("gitlabTriggerPhrase"));
        assertEquals(
                "second comment",
                ((GitLabWebHookCause) action.getCauses().get(1))
                        .getData()
                        .getBuildVariables()
                        .get("gitlabTriggerPhrase"));
    }

    private CauseData createCauseData(String after) {
        return createCauseData(after, null, CauseData.ActionType.PUSH);
    }

    private CauseData createCauseData(String after, String triggerPhrase) {
        return createCauseData(after, triggerPhrase, CauseData.ActionType.NOTE);
    }

    private CauseData createCauseData(String after, String triggerPhrase, CauseData.ActionType actionType) {
        return causeData()
                .withActionType(actionType)
                .withSourceProjectId(1)
                .withTargetProjectId(1)
                .withBranch("main")
                .withSourceBranch("main")
                .withUserName("user")
                .withSourceRepoName("repo")
                .withSourceNamespace("group")
                .withSourceRepoSshUrl("git@gitlab.org:group/repo.git")
                .withSourceRepoHttpUrl("https://gitlab.org/group/repo.git")
                .withMergeRequestTitle("")
                .withTargetBranch("main")
                .withTargetRepoName("")
                .withTargetNamespace("")
                .withTargetRepoSshUrl("")
                .withTargetRepoHttpUrl("")
                .withTriggeredByUser("user")
                .withAfter(after)
                .withLastCommit(after)
                .withTriggerPhrase(triggerPhrase)
                .build();
    }

    @Test
    void push_ciSkip() throws Exception {
        final OneShotEvent buildTriggered = new OneShotEvent();
        FreeStyleProject project = jenkins.createFreeStyleProject();
        final AtomicReference<FreeStyleBuild> buildHolder = new AtomicReference<>();
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener) {
                buildHolder.set((FreeStyleBuild) build);
                buildTriggered.signal();
                return true;
            }
        });
        project.setQuietPeriod(0);
        pushHookTriggerHandler.handle(
                project,
                pushHook()
                        .withCommits(Arrays.asList(
                                commit().withMessage("some message").build(),
                                commit().withMessage("[ci-skip]").build()))
                        .build(),
                true,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(false));
        assertNull(buildHolder.get());
    }

    @Test
    void push_acceptedEvent_logsCorrelatedDiagnostic() throws Exception {
        Logger logger = Logger.getLogger(PushHookTriggerHandlerImpl.class.getName());
        Level previousLevel = logger.getLevel();
        TestLogHandler logHandler = new TestLogHandler();

        logger.setLevel(Level.FINEST);
        logger.addHandler(logHandler);

        try {
            WebhookDiagnosticContext diagnosticContext = WebhookDiagnosticContext.create();

            pushHookTriggerHandler.handle(
                    jenkins.createFreeStyleProject(),
                    pushHook()
                            .withBefore("1111111111111111111111111111111111111111")
                            .withAfter("2222222222222222222222222222222222222222")
                            .withProjectId(1)
                            .withUserName("test")
                            .withObjectKind("push")
                            .withRepository(repository()
                                    .withName("test")
                                    .withHomepage("https://gitlab.org/test")
                                    .withUrl("git@gitlab.org:test.git")
                                    .withGitSshUrl("git@gitlab.org:test.git")
                                    .withGitHttpUrl("https://gitlab.org/test.git")
                                    .build())
                            .withProject(project()
                                    .withNamespace("test-namespace")
                                    .withWebUrl("https://gitlab.org/test")
                                    .build())
                            .withRef("refs/heads/main")
                            .build(),
                    false,
                    newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                    newMergeRequestLabelFilter(null),
                    diagnosticContext);

            boolean diagnosticFound = logHandler.getRecords().stream()
                    .anyMatch(record -> record.getLevel() == Level.FINEST
                            && "Webhook [id={0}] {1}".equals(record.getMessage())
                            && record.getParameters() != null
                            && record.getParameters().length == 2
                            && diagnosticContext.getCorrelationId().equals(record.getParameters()[0])
                            && "push event accepted for processing".equals(record.getParameters()[1]));

            assertThat(diagnosticFound, is(true));
        } finally {
            logger.removeHandler(logHandler);
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void push_build() throws Exception {
        repository.start(tmp);

        final OneShotEvent buildTriggered = new OneShotEvent();
        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.setScm(new GitSCM(repository.url()));
        final AtomicReference<FreeStyleBuild> buildHolder = new AtomicReference<>();
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener) {
                buildHolder.set((FreeStyleBuild) build);
                buildTriggered.signal();
                return true;
            }
        });
        project.setQuietPeriod(0);
        pushHookTriggerHandler.handle(
                project,
                pushHook()
                        .withBefore("0000000000000000000000000000000000000000")
                        .withProjectId(1)
                        .withUserName("test")
                        .withObjectKind("tag_push")
                        .withRepository(repository()
                                .withName("test")
                                .withHomepage("https://gitlab.org/test")
                                .withUrl("git@gitlab.org:test.git")
                                .withGitSshUrl("git@gitlab.org:test.git")
                                .withGitHttpUrl("https://gitlab.org/test.git")
                                .build())
                        .withProject(project()
                                .withNamespace("test-namespace")
                                .withWebUrl("https://gitlab.org/test")
                                .build())
                        .withAfter(repository.commit())
                        .withRef("refs/heads/" + repository.branch())
                        .build(),
                true,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(true));
        jenkins.assertBuildStatusSuccess(jenkins.waitForCompletion(buildHolder.get()));
    }

    @Test
    void push_build2DifferentBranchesButSameCommit() throws Exception {
        repository.start(tmp);

        final AtomicInteger buildCount = new AtomicInteger(0);

        final OneShotEvent buildTriggered = new OneShotEvent();
        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.setConcurrentBuild(false);
        project.setScm(new GitSCM(repository.url()));
        final AtomicReference<FreeStyleBuild> buildHolder = new AtomicReference<>();
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener) {
                buildHolder.set((FreeStyleBuild) build);
                int count = buildCount.incrementAndGet();
                if (count == 2) {
                    buildTriggered.signal();
                }
                return true;
            }
        });
        project.setQuietPeriod(0);
        PushHookBuilder pushHookBuilder = pushHook()
                .withBefore("0000000000000000000000000000000000000000")
                .withProjectId(1)
                .withUserName("test")
                .withObjectKind("push")
                .withRepository(repository()
                        .withName("test")
                        .withHomepage("https://gitlab.org/test")
                        .withUrl("git@gitlab.org:test.git")
                        .withGitSshUrl("git@gitlab.org:test.git")
                        .withGitHttpUrl("https://gitlab.org/test.git")
                        .build())
                .withProject(project()
                        .withNamespace("test-namespace")
                        .withWebUrl("https://gitlab.org/test")
                        .build())
                .withAfter(repository.commit())
                .withRef("refs/heads/" + repository.branch());
        pushHookTriggerHandler.handle(
                project,
                pushHookBuilder.build(),
                true,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));
        pushHookTriggerHandler.handle(
                project,
                pushHookBuilder
                        .but()
                        .withRef("refs/heads/" + repository.branch() + "-2")
                        .build(),
                true,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));
        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(true));
        assertThat(buildCount.intValue(), is(2));
        jenkins.assertBuildStatusSuccess(jenkins.waitForCompletion(buildHolder.get()));
    }
}
