package com.dabsquared.gitlabjenkins.trigger.label;

import static com.dabsquared.gitlabjenkins.gitlab.api.model.builder.generated.LabelBuilder.label;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dabsquared.gitlabjenkins.Messages;
import com.dabsquared.gitlabjenkins.connection.GitLabConnectionProperty;
import com.dabsquared.gitlabjenkins.gitlab.api.GitLabClient;
import com.dabsquared.gitlabjenkins.util.ProjectIdUtil;
import hudson.model.FreeStyleProject;
import hudson.plugins.git.GitSCM;
import hudson.util.FormValidation;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

@WithJenkins
class ProjectLabelsProviderTest {

    @Test
    void doCheckLabelsReturnsOkWhenProjectIsNull() {
        FormValidation result = ProjectLabelsProvider.instance().doCheckLabels(null, "bug");

        assertThat(result.kind, is(FormValidation.Kind.OK));
    }

    @Test
    void doCheckLabelsReturnsOkWhenValueIsEmpty(JenkinsRule jenkins) throws Exception {
        FreeStyleProject project = jenkins.createFreeStyleProject();

        FormValidation result = ProjectLabelsProvider.instance().doCheckLabels(project, " , ");

        assertThat(result.kind, is(FormValidation.Kind.OK));
    }

    @Test
    void doCheckLabelsReturnsWarningWhenGitScmIsMissing(JenkinsRule jenkins) throws Exception {
        FreeStyleProject project = jenkins.createFreeStyleProject();

        FormValidation result = ProjectLabelsProvider.instance().doCheckLabels(project, "bug");

        assertThat(result.kind, is(FormValidation.Kind.WARNING));
    }

    @Test
    void doCheckLabelsReturnsWarningOnLabelLoadingException(JenkinsRule jenkins) throws Exception {
        GitLabClient client = mock(GitLabClient.class);

        GitLabConnectionProperty connection = mock(GitLabConnectionProperty.class);
        when(connection.getClient()).thenReturn(client);

        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.setScm(new GitSCM("https://gitlab.example.com/group/error-repo.git"));
        project.addProperty(connection);

        try (MockedStatic<ProjectIdUtil> projectIdUtil = Mockito.mockStatic(ProjectIdUtil.class)) {
            projectIdUtil
                    .when(() -> ProjectIdUtil.retrieveProjectId(
                            client, "https://gitlab.example.com/group/error-repo.git"))
                    .thenThrow(new ProjectIdUtil.ProjectIdResolutionException("Failed to resolve project ID"));

            FormValidation result = ProjectLabelsProvider.instance().doCheckLabels(project, "bug");

            assertThat(result.kind, is(FormValidation.Kind.WARNING));
            assertThat(result.getMessage(), containsString(Messages.GitLabPushTrigger_CannotCheckLabels()));
        }
    }

    @Test
    void doCheckLabelsMatchesExistingLabels(JenkinsRule jenkins) throws Exception {
        GitLabClient client = mock(GitLabClient.class);
        when(client.getHostUrl()).thenReturn("https://gitlab.example.com");
        when(client.getLabels("group/repo"))
                .thenReturn(Arrays.asList(
                        label().withName("bug").build(),
                        label().withName("enhancement").build()));

        GitLabConnectionProperty connection = mock(GitLabConnectionProperty.class);
        when(connection.getClient()).thenReturn(client);

        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.setScm(new GitSCM("https://gitlab.example.com/group/repo.git"));
        project.addProperty(connection);

        FormValidation matched = ProjectLabelsProvider.instance().doCheckLabels(project, "bug, enhancement");
        assertThat(matched.kind, is(FormValidation.Kind.OK));
        assertThat(matched.getMessage(), is(Messages.GitLabPushTrigger_LabelsMatched(2)));

        FormValidation unknown = ProjectLabelsProvider.instance().doCheckLabels(project, "bug, unknown-label");
        assertThat(unknown.kind, is(FormValidation.Kind.WARNING));
        assertThat(unknown.getMessage(), containsString("unknown-label"));
    }
}
