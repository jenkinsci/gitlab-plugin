package com.dabsquared.gitlabjenkins.workflow;

import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.model.BuildState;
import com.dabsquared.gitlabjenkins.util.CommitStatusUpdater;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.EnvVars;
import hudson.Extension;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import java.io.IOException;
import java.util.*;
import org.apache.commons.lang3.StringUtils;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.graph.BlockEndNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graphanalysis.DepthFirstScanner;
import org.jenkinsci.plugins.workflow.steps.BodyExecution;
import org.jenkinsci.plugins.workflow.steps.BodyExecutionCallback;
import org.jenkinsci.plugins.workflow.steps.FlowInterruptedException;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.export.ExportedBean;

/**
 * @author <a href="mailto:robin.mueller@1und1.de">Robin Müller</a>
 */
@ExportedBean
public class GitLabCommitStatusStep extends Step {

    private String name;
    private List<GitLabBranchBuild> builds = new ArrayList<GitLabBranchBuild>();
    private GitLabConnectionProperty connection;
    private Boolean attachStatusToMergeRequestPipeline;

    @DataBoundConstructor
    public GitLabCommitStatusStep(String name) {
        this.name = StringUtils.isEmpty(name) ? null : name;
    }

    @Override
    public StepExecution start(StepContext context) throws Exception {
        return new GitLabCommitStatusStepExecution(context, this);
    }

    public String getName() {
        return name;
    }

    public List<GitLabBranchBuild> getBuilds() {
        return builds;
    }

    @DataBoundSetter
    public void setBuilds(List<GitLabBranchBuild> builds) {
        this.builds = builds;
    }

    public GitLabConnectionProperty getConnection() {
        return connection;
    }

    @DataBoundSetter
    public void setConnection(GitLabConnectionProperty connection) {
        this.connection = connection;
    }

    public Boolean getAttachStatusToMergeRequestPipeline() {
        return attachStatusToMergeRequestPipeline;
    }

    /**
     * Explicitly opt this block in or out of attaching its status updates to the commit's
     * merge request pipeline, overriding the plugin's global default
     * (GitLabConnectionConfig). Leave unset to just use that global default.
     */
    @DataBoundSetter
    public void setAttachStatusToMergeRequestPipeline(Boolean attachStatusToMergeRequestPipeline) {
        this.attachStatusToMergeRequestPipeline = attachStatusToMergeRequestPipeline;
    }

    public static class GitLabCommitStatusStepExecution extends StepExecution {
        private static final long serialVersionUID = 1;

        private static final String DEFAULT_NAME = "jenkins";

        private final transient Run<?, ?> run;

        private final transient GitLabCommitStatusStep step;

        private BodyExecution body;

        private String name;

        GitLabCommitStatusStepExecution(StepContext context, GitLabCommitStatusStep step) throws Exception {
            super(context);
            this.step = step;
            run = context.get(Run.class);
        }

        @Override
        public boolean start() throws Exception {
            name = resolveName(getContext(), step.name);
            body = getContext()
                    .newBodyInvoker()
                    .withCallback(new BodyExecutionCallback() {
                        @Override
                        public void onStart(StepContext context) {
                            CommitStatusUpdater.updateCommitStatus(
                                    run,
                                    getTaskListener(context),
                                    BuildState.running,
                                    name,
                                    step.builds,
                                    step.connection,
                                    step.attachStatusToMergeRequestPipeline);
                            PendingBuildsAction action = run.getAction(PendingBuildsAction.class);
                            if (action != null) {
                                action.startBuild(name);
                            }
                        }

                        @Override
                        public void onSuccess(StepContext context, Object result) {
                            try {
                                CommitStatusUpdater.updateCommitStatus(
                                        run,
                                        getTaskListener(context),
                                        markedUnstable(context) ? BuildState.failed : BuildState.success,
                                        name,
                                        step.builds,
                                        step.connection,
                                        step.attachStatusToMergeRequestPipeline);
                                context.onSuccess(result);
                            } catch (NullPointerException e) {
                                e.getMessage();
                            }
                        }

                        @Override
                        public void onFailure(StepContext context, Throwable t) {
                            BuildState state = BuildState.failed;
                            if (t != null) {
                                if (t instanceof FlowInterruptedException ex) {
                                    if (ex.isActualInterruption()) {
                                        state = BuildState.canceled;
                                    }
                                }
                            }

                            CommitStatusUpdater.updateCommitStatus(
                                    run,
                                    getTaskListener(context),
                                    state,
                                    name,
                                    step.builds,
                                    step.connection,
                                    step.attachStatusToMergeRequestPipeline);
                            context.onFailure(Objects.requireNonNull(t));
                        }
                    })
                    .start();
            return false;
        }

        @Override
        public void stop(@NonNull Throwable cause) throws Exception {
            // should be no need to do anything special (but verify in JENKINS-26148)
            if (body != null) {
                CommitStatusUpdater.updateCommitStatus(
                        run,
                        null,
                        BuildState.canceled,
                        name,
                        step.builds,
                        step.connection,
                        step.attachStatusToMergeRequestPipeline);
                body.cancel(cause);
            }
        }

        /**
         * Without an explicit name, a block inside a stage reports under the stage name, so the GitLab
         * status matches the Jenkins stage. Outside a stage it keeps the old default, {@code jenkins}.
         */
        static String resolveName(StepContext context, String name) {
            if (StringUtils.isNotEmpty(name)) {
                return name;
            }
            try {
                EnvVars env = context.get(EnvVars.class);
                String stageName = env == null ? null : env.get("STAGE_NAME");
                if (StringUtils.isNotEmpty(stageName)) {
                    return stageName;
                }
            } catch (IOException | InterruptedException e) {
                // fall back to the default name
            }
            return DEFAULT_NAME;
        }

        /**
         * Whether a step inside this block marked it unstable, for example {@code junit} with failed tests or
         * {@code unstable}. Such steps record a {@link WarningAction} on their own flow node, so a stage that was
         * already unstable before this block, or a parallel branch outside it, does not count.
         */
        private static boolean markedUnstable(StepContext context) {
            try {
                FlowNode current = context.get(FlowNode.class);
                if (current == null) {
                    return false;
                }
                // When the body finishes, the context points at the end of the body block,
                // so walking back from there to its start visits only the nodes inside the block.
                FlowNode start = current instanceof BlockEndNode<?> end ? end.getStartNode() : current;
                Collection<FlowNode> heads =
                        current == start ? start.getExecution().getCurrentHeads() : List.of(current);
                FlowNode warned = new DepthFirstScanner().findFirstMatch(heads, List.of(start), node -> {
                    WarningAction warning = node.getPersistentAction(WarningAction.class);
                    return warning != null
                            && warning.getResult().isWorseOrEqualTo(Result.UNSTABLE)
                            && node.getEnclosingBlocks().contains(start);
                });
                return warned != null;
            } catch (IOException | InterruptedException e) {
                return false;
            }
        }

        private TaskListener getTaskListener(StepContext context) {
            try {
                if (!context.isReady()) {
                    return null;
                }
                return context.get(TaskListener.class);
            } catch (Exception x) {
                return null;
            }
        }
    }

    @Extension
    public static final class DescriptorImpl extends StepDescriptor {

        @NonNull
        @Override
        public String getDisplayName() {
            return "Update the commit status in GitLab depending on the build status";
        }

        @Override
        public String getFunctionName() {
            return "gitlabCommitStatus";
        }

        @Override
        public boolean takesImplicitBlockArgument() {
            return true;
        }

        @Override
        public Set<Class<?>> getRequiredContext() {
            Set<Class<?>> context = new HashSet<>();
            Collections.addAll(context, TaskListener.class, Run.class);
            return Collections.unmodifiableSet(context);
        }
    }
}
