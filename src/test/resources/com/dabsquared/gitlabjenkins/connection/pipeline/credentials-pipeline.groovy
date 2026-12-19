pipeline {
    agent any

    environment {
        API_TOKEN = credentials('apiTokenId')
    }

    stages {
        stage('Check token') {
            steps {
                echo "Token is ${env.API_TOKEN.substring(1)}"
            }
        }
    }
}
