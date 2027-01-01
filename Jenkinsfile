// Serveur TCP de centralisation : compilation, tests Cucumber, jar.
// Java et Maven sont installés dans le dossier du job (ci/outils.py).
pipeline {
    agent any

    options {
        timeout(time: 30, unit: 'MINUTES')
        disableConcurrentBuilds()
    }

    environment {
        PROXY = 'http://proxy-web.univ-fcomte.fr:3128'
        JAVA_HOME = "${env.WORKSPACE}/.outils/jdk"
        MVN = "${env.WORKSPACE}/.outils/maven/bin/mvn"
        M2 = "${env.WORKSPACE}/.outils/m2"
        // valeur de test : le serveur refuse d'appeler l'API sans clé
        BIOWATCHER_API_KEY = 'cle-de-test'
    }

    stages {
        stage('Préparation') {
            steps {
                withEnv(["http_proxy=${env.PROXY}", "https_proxy=${env.PROXY}"]) {
                    sh 'python3 ci/outils.py jdk maven'
                }
            }
        }
        stage('Compilation') {
            steps {
                sh '"$MVN" -B -ntp -s .outils/settings.xml -Dmaven.repo.local="$M2" clean compile'
            }
        }
        stage('Tests') {
            steps {
                // les 3 scénarios @mongo sont ignorés : pas de MongoDB sur l'agent
                sh '"$MVN" -B -ntp -s .outils/settings.xml -Dmaven.repo.local="$M2" test'
            }
            post {
                always {
                    junit allowEmptyResults: true, testResults: 'server/target/surefire-reports/*.xml'
                }
            }
        }
        stage('Livrable') {
            steps {
                sh '"$MVN" -B -ntp -s .outils/settings.xml -Dmaven.repo.local="$M2" -DskipTests package'
                sh 'rm -rf livraison && mkdir livraison && cp server/target/biowatcher-tcp-server-*.jar livraison/tcp-server.jar'
                archiveArtifacts artifacts: 'livraison/*', fingerprint: true
            }
        }
    }

    post {
        // nettoyage : toujours exécuté en dernier, même si le build échoue
        cleanup {
            // garde .outils (outils téléchargés) pour ne pas tout retélécharger au prochain build
            sh 'git clean -ffdxq -e .outils'
        }
    }
}
