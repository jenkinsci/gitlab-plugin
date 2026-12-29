package com.dabsquared.gitlabjenkins.webhook.build;

import static com.dabsquared.gitlabjenkins.util.JsonUtil.toPrettyPrint;

import com.dabsquared.gitlabjenkins.GitLabPushTrigger;
import com.dabsquared.gitlabjenkins.gitlab.hook.model.NoteHook;
import com.dabsquared.gitlabjenkins.util.JsonUtil;
import com.dabsquared.gitlabjenkins.webhook.WebHookAction;
import com.dabsquared.gitlabjenkins.webhook.WebhookDiagnosticContext;
import com.fasterxml.jackson.databind.JsonNode;
import hudson.model.Item;
import hudson.model.Job;
import hudson.security.ACL;
import hudson.util.HttpResponses;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.Jenkins;
import org.kohsuke.stapler.StaplerResponse2;

/**
 * @author Nikolay Ustinov
 */
public class NoteBuildAction implements WebHookAction {

    private static final Logger LOGGER = Logger.getLogger(NoteBuildAction.class.getName());
    private Item project;
    private NoteHook noteHook;
    private final String secretToken;
    private final WebhookDiagnosticContext diagnosticContext;

    public NoteBuildAction(Item project, String json, String secretToken) {
        this(project, json, secretToken, null);
    }

    public NoteBuildAction(
            Item project,
            String json,
            String secretToken,
            WebhookDiagnosticContext diagnosticContext) {
        LOGGER.log(Level.FINE, "Note: {0}", toPrettyPrint(json));
        this.project = project;
        this.noteHook = JsonUtil.read(json, NoteHook.class);
        this.noteHook.setRawPayload(json);
        this.secretToken = secretToken;
        this.diagnosticContext = diagnosticContext;
    }

    /**
     * Alternative Constructor which takes in an already deserialized Json Tree.
     *
     * @param project Jenkins Project Item
     * @param json Payload Json Tree
     * @param secretToken Secret Token
     */
    public NoteBuildAction(Item project, JsonNode json, String secretToken) {
        this(project, json, secretToken, null);
    }

    public NoteBuildAction(
            Item project,
            JsonNode json,
            String secretToken,
            WebhookDiagnosticContext diagnosticContext) {
        LOGGER.log(Level.FINE, "Note: {0}", toPrettyPrint(json));
        this.project = project;
        this.noteHook = JsonUtil.read(json, NoteHook.class);
        this.noteHook.setRawPayload(json.toString());
        this.secretToken = secretToken;
        this.diagnosticContext = diagnosticContext;
    }

    public void execute(StaplerResponse2 response) {
        if (!(project instanceof Job<?, ?>)) {
            throw HttpResponses.errorWithoutStack(409, "Note Hook is not supported for this project");
        }
        ACL.impersonate(
                ACL.SYSTEM,
                new BuildWebHookAction.TriggerNotifier(
                        project, secretToken, Jenkins.getAuthentication(), diagnosticContext) {
                    @Override
                    protected void performOnPost(GitLabPushTrigger trigger) {
                        trigger.onPost(noteHook, diagnosticContext);
                    }
                });
        throw HttpResponses.ok();
    }
}
