package com.dabsquared.gitlabjenkins.testhelpers;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.transport.Daemon;
import org.eclipse.jgit.transport.DaemonClient;
import org.eclipse.jgit.transport.resolver.FileResolver;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

public final class LoopbackGitRepository implements AfterEachCallback {
    private static final String HOST = "127.0.0.1";
    private static final String REPOSITORY = "test.git";

    private Git git;
    private Daemon daemon;
    private String commit;

    public void start(File directory) throws IOException, GitAPIException {
        git = Git.init()
                .setDirectory(directory)
                .setInitialBranch(Constants.MASTER)
                .call();
        Files.createFile(directory.toPath().resolve("test"));
        git.add().addFilepattern("test").call();
        commit = git.commit().setSign(false).setMessage("test").call().getName();

        FileResolver<DaemonClient> resolver = new FileResolver<>();
        resolver.exportRepository(REPOSITORY, git.getRepository());
        daemon = new Daemon(new InetSocketAddress(HOST, 0));
        daemon.setRepositoryResolver(resolver);
        daemon.setTimeout(30);
        daemon.getService("receive-pack").setEnabled(false);
        daemon.start();
    }

    public String url() {
        return "git://" + HOST + ":" + daemon.getAddress().getPort() + "/" + REPOSITORY;
    }

    public String commit() {
        return commit;
    }

    public String branch() {
        return Constants.MASTER;
    }

    @Override
    public void afterEach(ExtensionContext context) throws InterruptedException {
        try {
            if (daemon != null) {
                daemon.stopAndWait();
            }
        } finally {
            if (git != null) {
                git.close();
            }
        }
    }
}
