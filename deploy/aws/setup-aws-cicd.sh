#!/usr/bin/env bash
# =============================================================================
# setup-aws-cicd.sh
#
# Creates the AWS delivery pipeline for the inventory service:
#
#   GitHub ──> CodePipeline ──> CodeBuild (buildspec.yml) ──> ECR ──> ECS Fargate
#
# Every step checks whether the resource already exists, so the script can be
# re-run safely.
#
# Usage:
#   ./deploy/aws/setup-aws-cicd.sh <CONNECTION_ARN> [nostart]
#
# Arguments:
#   CONNECTION_ARN  ARN of an AVAILABLE AWS CodeConnections (CodeStar) GitHub connection
#   nostart         Optional: create the pipeline without starting a first run
#
# Environment overrides (defaults in brackets):
#   AWS_REGION     [us-east-2]
#   GITHUB_REPO    [rogerrobertson-ops/Inventory_Demo]
#   GITHUB_BRANCH  [main]
#   ALLOWED_CIDR   [0.0.0.0/0]  who may reach port 8080 on the task
#
# Demo trade-off: the service runs in the default VPC with a public IP and no
# load balancer, which keeps cost near zero. For production put an ALB in front,
# move tasks to private subnets and restrict ALLOWED_CIDR.
# =============================================================================

set -euo pipefail

CONNECTION_ARN="${1:-}"
START_MODE="${2:-}"

if [[ -z "$CONNECTION_ARN" ]]; then
  echo "ERROR: missing connection ARN." >&2
  echo "Usage: $0 <CONNECTION_ARN> [nostart]" >&2
  exit 1
fi

# ── Config ───────────────────────────────────────────────────────────────────
REGION="${AWS_REGION:-us-east-2}"
GITHUB_REPO="${GITHUB_REPO:-rogerrobertson-ops/Inventory_Demo}"
GITHUB_BRANCH="${GITHUB_BRANCH:-main}"
ALLOWED_CIDR="${ALLOWED_CIDR:-0.0.0.0/0}"

ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)

APP_NAME="inventory"
CONTAINER_NAME="inventory-app"          # must match CONTAINER_NAME in buildspec.yml
ECR_REPO_NAME="inventory-app"           # must match IMAGE_REPO_NAME in buildspec.yml
PIPELINE_NAME="inventory-pipeline"
CLUSTER_NAME="inventory-cluster"
SERVICE_NAME="inventory-service"
TASK_FAMILY="inventory-task"
LOG_GROUP="/ecs/${APP_NAME}"
CODEBUILD_PROJECT="inventory-build"
ARTIFACT_BUCKET="${APP_NAME}-pipeline-artifacts-${ACCOUNT_ID}-${REGION}"

ECR_URI="${ACCOUNT_ID}.dkr.ecr.${REGION}.amazonaws.com/${ECR_REPO_NAME}"
ECR_ARN="arn:aws:ecr:${REGION}:${ACCOUNT_ID}:repository/${ECR_REPO_NAME}"
BUCKET_ARN="arn:aws:s3:::${ARTIFACT_BUCKET}"

echo
echo "============================================="
echo " AWS CI/CD setup for: ${APP_NAME}"
echo " Account : ${ACCOUNT_ID}"
echo " Region  : ${REGION}"
echo " Source  : ${GITHUB_REPO}@${GITHUB_BRANCH}"
echo "============================================="

ensure_role() {
  # ensure_role <name> <service principal>
  local name="$1" principal="$2"
  aws iam get-role --role-name "$name" >/dev/null 2>&1 || aws iam create-role \
    --role-name "$name" \
    --assume-role-policy-document "{
      \"Version\":\"2012-10-17\",
      \"Statement\":[{\"Effect\":\"Allow\",\"Principal\":{\"Service\":\"${principal}\"},\"Action\":\"sts:AssumeRole\"}]
    }" >/dev/null
}

# ── 1. ECR repository ────────────────────────────────────────────────────────
echo
echo "[1/7] ECR repository"
aws ecr describe-repositories --repository-names "$ECR_REPO_NAME" --region "$REGION" >/dev/null 2>&1 || \
  aws ecr create-repository \
    --repository-name "$ECR_REPO_NAME" \
    --region "$REGION" \
    --image-scanning-configuration scanOnPush=true \
    --image-tag-mutability MUTABLE >/dev/null

# Keep the 20 most recent images so the repository does not grow forever
aws ecr put-lifecycle-policy --repository-name "$ECR_REPO_NAME" --region "$REGION" \
  --lifecycle-policy-text '{"rules":[{"rulePriority":1,"description":"keep last 20 images",
    "selection":{"tagStatus":"any","countType":"imageCountMoreThan","countNumber":20},
    "action":{"type":"expire"}}]}' >/dev/null
echo "    ${ECR_URI}"

# ── 2. Pipeline artifact bucket ──────────────────────────────────────────────
echo
echo "[2/7] S3 artifact bucket"
if ! aws s3api head-bucket --bucket "$ARTIFACT_BUCKET" 2>/dev/null; then
  if [[ "$REGION" == "us-east-1" ]]; then
    aws s3api create-bucket --bucket "$ARTIFACT_BUCKET" --region "$REGION" >/dev/null
  else
    aws s3api create-bucket --bucket "$ARTIFACT_BUCKET" --region "$REGION" \
      --create-bucket-configuration LocationConstraint="$REGION" >/dev/null
  fi
fi
aws s3api put-public-access-block --bucket "$ARTIFACT_BUCKET" \
  --public-access-block-configuration BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
aws s3api put-bucket-versioning --bucket "$ARTIFACT_BUCKET" --versioning-configuration Status=Enabled
echo "    s3://${ARTIFACT_BUCKET}"

# ── 3. IAM roles (least privilege, scoped to this app's resources) ───────────
echo
echo "[3/7] IAM roles"

EXEC_ROLE_NAME="${APP_NAME}-ecs-task-execution-role"
CB_ROLE_NAME="${APP_NAME}-codebuild-role"
CP_ROLE_NAME="${APP_NAME}-codepipeline-role"
EXEC_ROLE_ARN="arn:aws:iam::${ACCOUNT_ID}:role/${EXEC_ROLE_NAME}"
CB_ROLE_ARN="arn:aws:iam::${ACCOUNT_ID}:role/${CB_ROLE_NAME}"
CP_ROLE_ARN="arn:aws:iam::${ACCOUNT_ID}:role/${CP_ROLE_NAME}"

# ECS task execution role: pull from ECR, write container logs
ensure_role "$EXEC_ROLE_NAME" "ecs-tasks.amazonaws.com"
aws iam attach-role-policy --role-name "$EXEC_ROLE_NAME" \
  --policy-arn arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy

# CodeBuild: its own logs, pipeline artifacts, push to this one ECR repository
ensure_role "$CB_ROLE_NAME" "codebuild.amazonaws.com"
aws iam put-role-policy --role-name "$CB_ROLE_NAME" --policy-name "${APP_NAME}-codebuild" --policy-document "{
  \"Version\":\"2012-10-17\",
  \"Statement\":[
    {\"Effect\":\"Allow\",\"Action\":[\"logs:CreateLogGroup\",\"logs:CreateLogStream\",\"logs:PutLogEvents\"],
     \"Resource\":\"arn:aws:logs:${REGION}:${ACCOUNT_ID}:log-group:/aws/codebuild/${CODEBUILD_PROJECT}*\"},
    {\"Effect\":\"Allow\",\"Action\":[\"s3:GetObject\",\"s3:GetObjectVersion\",\"s3:PutObject\"],
     \"Resource\":\"${BUCKET_ARN}/*\"},
    {\"Effect\":\"Allow\",\"Action\":\"ecr:GetAuthorizationToken\",\"Resource\":\"*\"},
    {\"Effect\":\"Allow\",\"Action\":[\"ecr:BatchCheckLayerAvailability\",\"ecr:BatchGetImage\",
       \"ecr:GetDownloadUrlForLayer\",\"ecr:InitiateLayerUpload\",\"ecr:UploadLayerPart\",
       \"ecr:CompleteLayerUpload\",\"ecr:PutImage\"],
     \"Resource\":\"${ECR_ARN}\"}
  ]}"

# CodePipeline: artifacts, start the build, deploy to ECS, use the GitHub connection
ensure_role "$CP_ROLE_NAME" "codepipeline.amazonaws.com"
aws iam put-role-policy --role-name "$CP_ROLE_NAME" --policy-name "${APP_NAME}-codepipeline" --policy-document "{
  \"Version\":\"2012-10-17\",
  \"Statement\":[
    {\"Effect\":\"Allow\",\"Action\":[\"s3:GetObject\",\"s3:GetObjectVersion\",\"s3:GetBucketVersioning\",\"s3:PutObject\"],
     \"Resource\":[\"${BUCKET_ARN}\",\"${BUCKET_ARN}/*\"]},
    {\"Effect\":\"Allow\",\"Action\":[\"codebuild:StartBuild\",\"codebuild:BatchGetBuilds\"],
     \"Resource\":\"arn:aws:codebuild:${REGION}:${ACCOUNT_ID}:project/${CODEBUILD_PROJECT}\"},
    {\"Effect\":\"Allow\",\"Action\":[\"ecs:DescribeServices\",\"ecs:DescribeTaskDefinition\",\"ecs:DescribeTasks\",
       \"ecs:ListTasks\",\"ecs:RegisterTaskDefinition\",\"ecs:UpdateService\",\"ecs:TagResource\"],
     \"Resource\":\"*\"},
    {\"Effect\":\"Allow\",\"Action\":\"iam:PassRole\",\"Resource\":\"${EXEC_ROLE_ARN}\",
     \"Condition\":{\"StringEquals\":{\"iam:PassedToService\":\"ecs-tasks.amazonaws.com\"}}},
    {\"Effect\":\"Allow\",\"Action\":[\"codestar-connections:UseConnection\",\"codeconnections:UseConnection\"],
     \"Resource\":\"${CONNECTION_ARN}\"}
  ]}"
echo "    ${EXEC_ROLE_NAME}, ${CB_ROLE_NAME}, ${CP_ROLE_NAME}"

# New roles take a few seconds to become usable by other services
sleep 10

# ── 4. ECS cluster, task definition, service ─────────────────────────────────
echo
echo "[4/7] ECS cluster and task definition"
ACTIVE_CLUSTER=$(aws ecs describe-clusters --clusters "$CLUSTER_NAME" --region "$REGION" \
  --query "clusters[?status=='ACTIVE'].clusterName" --output text)
[[ "$ACTIVE_CLUSTER" == "$CLUSTER_NAME" ]] || \
  aws ecs create-cluster --cluster-name "$CLUSTER_NAME" --region "$REGION" >/dev/null

# The execution role may not create log groups, so create it here
aws logs create-log-group --log-group-name "$LOG_GROUP" --region "$REGION" 2>/dev/null || true
aws logs put-retention-policy --log-group-name "$LOG_GROUP" --retention-in-days 30 --region "$REGION"

TASK_DEF_ARN=$(aws ecs register-task-definition \
  --family "$TASK_FAMILY" \
  --network-mode awsvpc \
  --requires-compatibilities FARGATE \
  --runtime-platform cpuArchitecture=X86_64,operatingSystemFamily=LINUX \
  --cpu "512" \
  --memory "1024" \
  --execution-role-arn "$EXEC_ROLE_ARN" \
  --container-definitions "[{
    \"name\":\"${CONTAINER_NAME}\",
    \"image\":\"${ECR_URI}:latest\",
    \"essential\":true,
    \"portMappings\":[{\"containerPort\":8080,\"protocol\":\"tcp\"}],
    \"environment\":[{\"name\":\"INVENTORY_DEMO_DATA_ENABLED\",\"value\":\"true\"}],
    \"stopTimeout\":30,
    \"logConfiguration\":{
      \"logDriver\":\"awslogs\",
      \"options\":{
        \"awslogs-group\":\"${LOG_GROUP}\",
        \"awslogs-region\":\"${REGION}\",
        \"awslogs-stream-prefix\":\"ecs\"
      }
    }
  }]" \
  --region "$REGION" \
  --query "taskDefinition.taskDefinitionArn" --output text)
echo "    ${TASK_DEF_ARN}"

echo
echo "[5/7] Networking and ECS service"
DEFAULT_VPC=$(aws ec2 describe-vpcs --filters "Name=isDefault,Values=true" \
  --query "Vpcs[0].VpcId" --output text --region "$REGION")
if [[ -z "$DEFAULT_VPC" || "$DEFAULT_VPC" == "None" ]]; then
  echo "ERROR: no default VPC in ${REGION}. Create one with 'aws ec2 create-default-vpc'." >&2
  exit 1
fi
SUBNET_IDS=$(aws ec2 describe-subnets --filters "Name=vpc-id,Values=${DEFAULT_VPC}" \
  --query "Subnets[0:2].SubnetId" --output text --region "$REGION" | tr '\t' ',')

SG_NAME="${APP_NAME}-ecs-sg"
SG_ID=$(aws ec2 describe-security-groups \
  --filters "Name=group-name,Values=${SG_NAME}" "Name=vpc-id,Values=${DEFAULT_VPC}" \
  --query "SecurityGroups[0].GroupId" --output text --region "$REGION" 2>/dev/null || true)
if [[ -z "$SG_ID" || "$SG_ID" == "None" ]]; then
  SG_ID=$(aws ec2 create-security-group \
    --group-name "$SG_NAME" \
    --description "Inventory service tasks" \
    --vpc-id "$DEFAULT_VPC" \
    --region "$REGION" \
    --query "GroupId" --output text)
  aws ec2 authorize-security-group-ingress --group-id "$SG_ID" \
    --protocol tcp --port 8080 --cidr "$ALLOWED_CIDR" --region "$REGION" >/dev/null
fi

EXISTING_SERVICE=$(aws ecs describe-services --cluster "$CLUSTER_NAME" --services "$SERVICE_NAME" \
  --region "$REGION" --query "services[?status=='ACTIVE'].serviceName" --output text 2>/dev/null || true)
if [[ -z "$EXISTING_SERVICE" ]]; then
  # desired-count 0 until the pipeline has pushed the first image
  aws ecs create-service \
    --cluster "$CLUSTER_NAME" \
    --service-name "$SERVICE_NAME" \
    --task-definition "$TASK_FAMILY" \
    --desired-count 0 \
    --launch-type FARGATE \
    --deployment-configuration "deploymentCircuitBreaker={enable=true,rollback=true},maximumPercent=200,minimumHealthyPercent=100" \
    --network-configuration "awsvpcConfiguration={subnets=[${SUBNET_IDS}],securityGroups=[${SG_ID}],assignPublicIp=ENABLED}" \
    --region "$REGION" >/dev/null
  echo "    created ${SERVICE_NAME} (desired count 0 until the first image exists)"
else
  echo "    ${SERVICE_NAME} already exists"
fi

# ── 6. CodeBuild project ─────────────────────────────────────────────────────
echo
echo "[6/7] CodeBuild project"
EXISTING_PROJECT=$(aws codebuild batch-get-projects --names "$CODEBUILD_PROJECT" --region "$REGION" \
  --query "projects[0].name" --output text 2>/dev/null || true)
[[ "$EXISTING_PROJECT" == "$CODEBUILD_PROJECT" ]] || \
  aws codebuild create-project \
    --name "$CODEBUILD_PROJECT" \
    --source "type=CODEPIPELINE,buildspec=buildspec.yml" \
    --artifacts "type=CODEPIPELINE" \
    --environment "type=LINUX_CONTAINER,computeType=BUILD_GENERAL1_SMALL,image=aws/codebuild/standard:7.0,privilegedMode=true,environmentVariables=[{name=AWS_DEFAULT_REGION,value=${REGION}}]" \
    --service-role "$CB_ROLE_ARN" \
    --region "$REGION" >/dev/null
echo "    ${CODEBUILD_PROJECT}"

# ── 7. CodePipeline ──────────────────────────────────────────────────────────
echo
echo "[7/7] CodePipeline"
PIPELINE_JSON=$(cat <<EOF
{
  "pipeline": {
    "name": "${PIPELINE_NAME}",
    "roleArn": "${CP_ROLE_ARN}",
    "pipelineType": "V2",
    "executionMode": "QUEUED",
    "artifactStore": { "type": "S3", "location": "${ARTIFACT_BUCKET}" },
    "stages": [
      {
        "name": "Source",
        "actions": [{
          "name": "GitHub",
          "actionTypeId": { "category": "Source", "owner": "AWS", "provider": "CodeStarSourceConnection", "version": "1" },
          "outputArtifacts": [{ "name": "SourceOutput" }],
          "configuration": {
            "ConnectionArn": "${CONNECTION_ARN}",
            "FullRepositoryId": "${GITHUB_REPO}",
            "BranchName": "${GITHUB_BRANCH}",
            "OutputArtifactFormat": "CODE_ZIP"
          }
        }]
      },
      {
        "name": "Build",
        "actions": [{
          "name": "CodeBuild",
          "actionTypeId": { "category": "Build", "owner": "AWS", "provider": "CodeBuild", "version": "1" },
          "inputArtifacts": [{ "name": "SourceOutput" }],
          "outputArtifacts": [{ "name": "BuildOutput" }],
          "configuration": { "ProjectName": "${CODEBUILD_PROJECT}" }
        }]
      },
      {
        "name": "Deploy",
        "actions": [{
          "name": "ECS",
          "actionTypeId": { "category": "Deploy", "owner": "AWS", "provider": "ECS", "version": "1" },
          "inputArtifacts": [{ "name": "BuildOutput" }],
          "configuration": {
            "ClusterName": "${CLUSTER_NAME}",
            "ServiceName": "${SERVICE_NAME}",
            "FileName": "imagedefinitions.json"
          }
        }]
      }
    ]
  }
}
EOF
)

if aws codepipeline get-pipeline --name "$PIPELINE_NAME" --region "$REGION" >/dev/null 2>&1; then
  echo "    ${PIPELINE_NAME} already exists"
else
  aws codepipeline create-pipeline --cli-input-json "$PIPELINE_JSON" --region "$REGION" >/dev/null
  echo "    created ${PIPELINE_NAME}"
fi

echo
echo "============================================="
echo " Done"
echo "============================================="
echo " ECR      : ${ECR_URI}"
echo " Cluster  : ${CLUSTER_NAME}"
echo " Service  : ${SERVICE_NAME}"
echo " Pipeline : ${PIPELINE_NAME}"
echo
echo "Once the first pipeline run has pushed an image, start the service:"
echo "  aws ecs update-service --cluster ${CLUSTER_NAME} --service ${SERVICE_NAME} --desired-count 1 --region ${REGION}"
echo

if [[ "$START_MODE" != "nostart" ]]; then
  aws codepipeline start-pipeline-execution --name "$PIPELINE_NAME" --region "$REGION" >/dev/null
  echo "Pipeline run started."
else
  echo "Pipeline created but not started. Start it with:"
  echo "  aws codepipeline start-pipeline-execution --name ${PIPELINE_NAME} --region ${REGION}"
fi
