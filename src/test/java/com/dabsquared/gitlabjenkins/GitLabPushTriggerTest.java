package com.dabsquared.gitlabjenkins;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Map;
import javaposse.jobdsl.dsl.DslScriptLoader;
import javaposse.jobdsl.plugin.JenkinsJobManagement;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.properties.PipelineTriggersJobProperty;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

@WithJenkins
class GitLabPushTriggerTest {

    @Test
    void supportsBothSymbolsInPipelineTriggersDsl(JenkinsRule jenkins) throws Exception {
        JenkinsJobManagement jobManagement =
                new JenkinsJobManagement(System.out, Map.of(), jenkins.jenkins.getRootDir());

        new DslScriptLoader(jobManagement).runScript("""
                        pipelineJob('gitlabPush-job') {
                            properties {
                                pipelineTriggers {
                                    triggers {
                                        gitlabPush {
                                            triggerOnPush(false)
                                            triggerOnMergeRequest(false)
                                            ciSkip(false)
                                        }
                                    }
                                }
                            }
                        }

                        pipelineJob('gitlab-job') {
                            properties {
                                pipelineTriggers {
                                    triggers {
                                        gitlab {
                                            triggerOnPush(false)
                                            triggerOnMergeRequest(false)
                                            ciSkip(false)
                                        }
                                    }
                                }
                            }
                        }
                        """);

        assertTriggerOptions(jenkins, "gitlabPush-job");
        assertTriggerOptions(jenkins, "gitlab-job");
    }

    private void assertTriggerOptions(JenkinsRule jenkins, String jobName) {
        WorkflowJob job = jenkins.jenkins.getItemByFullName(jobName, WorkflowJob.class);
        assertNotNull(job, "Job DSL should create " + jobName);

        PipelineTriggersJobProperty property = job.getProperty(PipelineTriggersJobProperty.class);
        assertNotNull(property, "Job should have pipeline trigger configuration");

        GitLabPushTrigger trigger = property.getTriggers().stream()
                .filter(GitLabPushTrigger.class::isInstance)
                .map(GitLabPushTrigger.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("GitLab trigger was not created"));

        assertFalse(trigger.getTriggerOnPush());
        assertFalse(trigger.getTriggerOnMergeRequest());
        assertFalse(trigger.getCiSkip());
    }
}
