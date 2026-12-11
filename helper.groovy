def getAppUrl(String appVersion, String classifier = "") {
    def base = "https://tools.bbh.com/nexus"
    def groupId = "com.bbh.itss.makerchat"
    def artifactId = "maker-chat-service-kdb"
    def extension = "jar"

    boolean isSnapshot = appVersion?.endsWith("SNAPSHOT")

    if (isSnapshot) {
        def params = [
                "sort=version",
                "direction=desc",
                "repository=snapshots",
                "maven.groupId=${groupId}",
                "maven.artifactId=${artifactId}",
                "maven.baseVersion=${appVersion}",
                "maven.extension=${extension}"
        ]
        if (classifier?.trim()) {
            params << "maven.classifier=${classifier.trim()}"
        }
        return "${base}/service/rest/v1/search/assets/download?" + params.join("&")
    } else {
        def path = [
                groupId.replace('.', '/'),
                artifactId,
                appVersion,
                "${artifactId}-${appVersion}${classifier?.trim() ? "-${classifier.trim()}" : ""}.${extension}"
        ].join("/")

        return "${base}/repository/releases/${path}"
    }}

def inspectImage(String dockerUrl){
    def authfile='/etc/secrets/nexus-push-secret/.dockerconfigjson'

    def inspectText = sh (returnStdout: true, script: "set +x; skopeo inspect --authfile $authfile docker://$dockerUrl")
    return readJSON (text: inspectText)
}

def copyImageFromImageStream(String internalDockerUrl, String targetDockerUrl) {
    def authfile='/etc/secrets/nexus-push-secret/.dockerconfigjson'
    def openshiftCertDir='/var/run/secrets/kubernetes.io/serviceaccount/'

    echo "Image $internalDockerUrl -> $targetDockerUrl"
    echo "Internal Docker url: $internalDockerUrl"
    echo "Target Docker url: $targetDockerUrl"
    sh "set +x; skopeo copy -q --src-cert-dir $openshiftCertDir --src-creds openshift:\$(oc whoami -t) --authfile $authfile docker://$internalDockerUrl docker://$targetDockerUrl"
}

def copyImage(String sourceDockerUrl, String targetDockerUrl) {
    def authfile='/etc/secrets/nexus-push-secret/.dockerconfigjson'

    echo "Image $sourceDockerUrl -> $targetDockerUrl"
    sh "set +x; skopeo copy -q --authfile $authfile docker://$sourceDockerUrl docker://$targetDockerUrl"
}

def buildImage(String appName, String appVersion) {

    if ( ! openshift.selector("bc",appName).exists()) {
        echo "Creating BuildConfig $appName"
        def models = openshift.process( readFile('bc.yaml') , "-p" , "APP_NAME=$appName")
        echo "Created: ${openshift.apply( models ).names()}"
    }

    sh "echo >>Dockerfile"
    sh "echo LABEL com.bbh.app.name=$appName >>Dockerfile"
    sh "echo LABEL com.bbh.app.version=$appVersion >>Dockerfile"

    def buildConfig=openshift.selector("bc",appName)
    build = buildConfig.startBuild("--from-dir=.")
    build.logs("-f")
    sleep 60
    def status = build.object().status
    assert status.phase == "Complete"
    
    def imageStreamTagName = status.outputDockerImageReference
    def sha256Id = status.output.to.imageDigest
    def internalDockerUrl = imageStreamTagName.replaceAll(':[^:]*$',"@$sha256Id")
    echo "Build output ImageStream: $imageStreamTagName = $internalDockerUrl"

    return [internalDockerUrl]
}

def deployImage(String appName, String dockerRepo, String buildTag, boolean updateDeployment, Object... parameters) {

    def fullImage = "${dockerRepo}:${buildTag}"

    if (updateDeployment) {
        echo "Creating deployment ${appName}"
        def deployYaml = readFile('deploy.yaml')
        def models = openshift.process(deployYaml, parameters + ["IMAGE=${fullImage}"])
        def created = openshift.apply(models)
        echo "Created: ${created.names()}"
    }

    echo "Set image on image stream: ${dockerRepo}:${buildTag}"
    openshift.tag("${dockerRepo}:${buildTag}", "${appName}:latest", "--reference-policy=local")

    openshift.raw("label", "deployment", appName, "--overwrite=true", "tag=${buildTag}")

    echo "Rollout deployment and wait"
    openshift.raw("rollout", "restart", "deployment", appName)

    openshift.selector("deployment", appName).rollout().status()
}

return this