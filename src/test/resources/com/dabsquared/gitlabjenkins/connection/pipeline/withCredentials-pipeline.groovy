package com.dabsquared.gitlabjenkins.connection.pipeline

node {
    withCredentials([[
        $class: 'com.dabsquared.gitlabjenkins.connection.GitLabApiTokenBinding',
        credentialsId: "apiTokenId",
        variable: "API_TOKEN1"
    ]]) {
        if (env.API_TOKEN1 != 'secret') {
            error 'Token1 does not match'
        }
        echo 'Token1 matches'
    }

    withCredentials([gitlabApiToken(
        credentialsId: "apiTokenId",
        variable: "API_TOKEN2"
    )]) {
        if (env.API_TOKEN2 != 'secret') {
            error 'Token2 does not match'
        }
        echo 'Token2 matches'
    }
}
