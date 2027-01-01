package com.dabsquared.gitlabjenkins.trigger.handler.pipeline;

import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.PipelineEventObjectAttributesBuilder.pipelineEventObjectAttributes;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.PipelineHookBuilder.pipelineHook;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.ProjectBuilder.project;
import static com.dabsquared.gitlabjenkins.gitlab.hook.model.builder.generated.RepositoryBuilder.repository;
import static com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterConfig.BranchFilterConfigBuilder.branchFilterConfig;
import static com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterFactory.newBranchFilter;
import static com.dabsquared.gitlabjenkins.trigger.filter.MergeRequestLabelFilterFactory.newMergeRequestLabelFilter;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import com.dabsquared.gitlabjenkins.gitlab.hook.model.PipelineHook;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.User;
import com.dabsquared.gitlabjenkins.testing.TestLogHandler;
import com.dabsquared.gitlabjenkins.trigger.filter.BranchFilterType;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import hudson.Launcher;
import hudson.model.AbstractBuild;
import hudson.model.BuildListener;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.util.OneShotEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.TestBuilder;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/**
 * @author Robin Müller
 */
@WithJenkins
class PipelineHookTriggerHandlerImplTest {

    private static JenkinsRule jenkins;

    @TempDir
    private File tmp;

    private PipelineHookTriggerHandler pipelineHookTriggerHandler;
    private PipelineHook pipelineHook;

    @BeforeAll
    static void setUp(JenkinsRule rule) {
        jenkins = rule;
    }

    @BeforeEach
    void setUp() throws Exception {
        List<String> allowedStates = new ArrayList<>();
        allowedStates.add("success");

        User user = new User();
        user.setName("test");
        user.setId(1);

        Git.init().setDirectory(tmp).call();
        File.createTempFile("test", null, tmp);
        Git git = Git.open(tmp);
        git.add().addFilepattern("test");
        git.commit().setSign(false).setMessage("test").call();
        ObjectId head = git.getRepository().resolve(Constants.HEAD);

        pipelineHookTriggerHandler = new PipelineHookTriggerHandlerImpl(allowedStates);
        pipelineHook = pipelineHook()
                .withUser(user)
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
                        .withId(1)
                        .build())
                .withObjectAttributes(pipelineEventObjectAttributes()
                        .withId(1)
                        .withStatus("success")
                        .withSha("bcbb5ec396a2c0f828686f14fac9b80b780504f2")
                        .withStages(new ArrayList<String>())
                        .withRef("refs/heads/" + git.nameRev().add(head).call().get(head))
                        .build())
                .build();
        git.close();
    }

    @Test
    void pipeline_missingGitLabConnection_logsCorrelatedDiagnostic() throws Exception {
        Logger logger = Logger.getLogger(PipelineHookTriggerHandlerImpl.class.getName());
        Level previousLevel = logger.getLevel();
        TestLogHandler logHandler = new TestLogHandler();
        WebhookDiagnosticContext diagnosticContext = WebhookDiagnosticContext.create();

        logger.setLevel(Level.FINEST);
        logger.addHandler(logHandler);

        try {
            FreeStyleProject project = jenkins.createFreeStyleProject();

            // Use an empty allowed-state list so the test does not schedule a build.
            PipelineHookTriggerHandler handler = new PipelineHookTriggerHandlerImpl(new ArrayList<>());

            handler.handle(
                    project,
                    pipelineHook,
                    false,
                    newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                    newMergeRequestLabelFilter(null),
                    diagnosticContext);

            assertThat(
                    logHandler.getRecords().stream()
                            .anyMatch(record -> record.getMessage().equals("Webhook [id={0}] {1}")
                                    && diagnosticContext.getCorrelationId().equals(record.getParameters()[0])
                                    && "GitLab API lookups skipped: connection or client unavailable"
                                            .equals(record.getParameters()[1])),
                    is(true));
        } finally {
            logger.removeHandler(logHandler);
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void pipeline_ciSkip() throws Exception {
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
        pipelineHookTriggerHandler.handle(
                project,
                pipelineHook,
                true,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(true));
        jenkins.assertBuildStatusSuccess(jenkins.waitForCompletion(buildHolder.get()));
    }

    @Test
    void pipeline_build() throws Exception {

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

        pipelineHookTriggerHandler.handle(
                project,
                pipelineHook,
                false,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(true));
        jenkins.assertBuildStatusSuccess(jenkins.waitForCompletion(buildHolder.get()));
    }

    @Test
    void pipeline_build_on_failed_event() throws Exception {
        List<String> failedStates = new ArrayList<>();
        failedStates.add("failed");
        PipelineHookTriggerHandler failedHandler = new PipelineHookTriggerHandlerImpl(failedStates);

        Git git = Git.open(tmp);
        ObjectId head = git.getRepository().resolve(Constants.HEAD);

        User user = new User();
        user.setName("test");
        user.setId(1);

        PipelineHook failedPipelineHook = pipelineHook()
                .withUser(user)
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
                        .withId(1)
                        .build())
                .withObjectAttributes(pipelineEventObjectAttributes()
                        .withId(2)
                        .withStatus("failed")
                        .withSha("bcbb5ec396a2c0f828686f14fac9b80b780504f2")
                        .withStages(new ArrayList<String>())
                        .withRef("refs/heads/" + git.nameRev().add(head).call().get(head))
                        .build())
                .build();
        git.close();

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

        failedHandler.handle(
                project,
                failedPipelineHook,
                false,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(10000);
        assertThat(buildTriggered.isSignaled(), is(true));
        jenkins.assertBuildStatusSuccess(jenkins.waitForCompletion(buildHolder.get()));
    }

    @Test
    void pipeline_build_ignores_failed_when_not_configured() throws Exception {
        // Default handler only allows "success" — a "failed" event should NOT trigger a build
        Git git = Git.open(tmp);
        ObjectId head = git.getRepository().resolve(Constants.HEAD);

        User user = new User();
        user.setName("test");
        user.setId(1);

        PipelineHook failedPipelineHook = pipelineHook()
                .withUser(user)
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
                        .withId(1)
                        .build())
                .withObjectAttributes(pipelineEventObjectAttributes()
                        .withId(2)
                        .withStatus("failed")
                        .withSha("bcbb5ec396a2c0f828686f14fac9b80b780504f2")
                        .withStages(new ArrayList<String>())
                        .withRef("refs/heads/" + git.nameRev().add(head).call().get(head))
                        .build())
                .build();
        git.close();

        final OneShotEvent buildTriggered = new OneShotEvent();
        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener) {
                buildTriggered.signal();
                return true;
            }
        });
        project.setQuietPeriod(0);

        pipelineHookTriggerHandler.handle(
                project,
                failedPipelineHook,
                false,
                newBranchFilter(branchFilterConfig().build(BranchFilterType.All)),
                newMergeRequestLabelFilter(null));

        buildTriggered.block(5000);
        assertThat(buildTriggered.isSignaled(), is(false));
    }
}
