package com.dabsquared.gitlabjenkins.gitlab.hook.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;

import com.dabsquared.gitlabjenkins.util.JsonUtil;
import org.junit.jupiter.api.Test;

class MergeRequestHookTest {

    @Test
    void readsAssigneesListFromWebhook() {
        // shape of the merge request webhook sent by current GitLab versions
        String json = """
                {
                  "object_kind": "merge_request",
                  "user": {"name": "Alice", "username": "alice"},
                  "object_attributes": {"id": 1, "iid": 1, "assignee_ids": [2, 3]},
                  "assignees": [
                    {"id": 2, "name": "Bob", "username": "bob"},
                    {"id": 3, "name": "Carol", "username": "carol"}
                  ]
                }
                """;

        MergeRequestHook hook = JsonUtil.read(json, MergeRequestHook.class);

        assertThat(hook.getAssignee(), nullValue());
        assertThat(hook.getAssignees().stream().map(User::getUsername).toList(), contains("bob", "carol"));
    }
}
