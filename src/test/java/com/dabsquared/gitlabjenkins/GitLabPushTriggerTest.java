package com.dabsquared.gitlabjenkins;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.jenkinsci.Symbol;
import org.junit.jupiter.api.Test;

class GitLabPushTriggerTest {

    @Test
    void keepsOldSymbolAndAddsNewSymbol() {
        Symbol symbol = GitLabPushTrigger.DescriptorImpl.class.getAnnotation(Symbol.class);

        assertArrayEquals(new String[] {"gitlab", "gitlabPush"}, symbol.value());
    }
}
