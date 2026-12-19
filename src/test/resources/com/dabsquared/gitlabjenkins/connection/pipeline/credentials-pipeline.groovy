pipeline {
    agent any

    environment {
        API_TOKEN = credentials('apiTokenId')
    }

    stages {
        stage('Check token') {
            steps {
                script {
                    if (env.API_TOKEN != 'secret') {
                        error 'Token does not match'
                    }
                    echo 'Token matches'
                }
            }
        }
    }
}
